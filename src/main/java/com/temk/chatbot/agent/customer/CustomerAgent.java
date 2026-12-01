package com.temk.chatbot.agent.customer;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;

import com.temk.chatbot.agent.context.NoopPromptContextProvider;
import com.temk.chatbot.agent.context.PromptContextProvider;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.config.WriteToolsProperties;
import com.temk.chatbot.security.TurnToken;

/**
 * Agente CLIENTAS: catalogo, precios y disponibilidad.
 *
 * <p>Responsabilidades y limites:
 * <ul>
 *   <li>usa el prompt versionado del perfil de negocio y le inyecta la identidad del tenant, la fecha de
 *       hoy y la zona horaria del negocio (R13), de modo que el modelo pueda resolver fechas relativas;
 *   <li>la identidad sale siempre del turn token; el id de memoria va namespaced
 *       {@code {tenantId}:{channel}:{conversationId}} (D-MEM, regla R5);
 *   <li>las herramientas registradas por defecto son las de solo lectura de {@code CustomerTools};
 *   <li>devuelve tambien el modelo y los tokens usados para que el registro del turno (T1.6) no
 *       dependa del modelo.
 * </ul>
 *
 * <p>Ningun test de esta clase llama a un LLM real (R14): se usa un {@code ChatModel} doble.
 */
public class CustomerAgent {

	private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

	private final ChatClient chatClient;

	private final CustomerPrompt prompt;

	private final TenantProperties tenantProperties;

	private final PromptContextProvider promptContextProvider;

	private final WriteToolsProperties writeToolsProperties;

	private final Clock clock;

	public CustomerAgent(ChatClient chatClient, CustomerPrompt prompt, TenantProperties tenantProperties) {
		this(chatClient, prompt, tenantProperties, new NoopPromptContextProvider(), new WriteToolsProperties(false,
				java.time.Duration.ofMinutes(10)), Clock.systemDefaultZone());
	}

	CustomerAgent(ChatClient chatClient, CustomerPrompt prompt, TenantProperties tenantProperties, Clock clock) {
		this(chatClient, prompt, tenantProperties, new NoopPromptContextProvider(), new WriteToolsProperties(false,
				java.time.Duration.ofMinutes(10)), clock);
	}

	public CustomerAgent(ChatClient chatClient, CustomerPrompt prompt, TenantProperties tenantProperties,
			PromptContextProvider promptContextProvider, Clock clock) {
		this(chatClient, prompt, tenantProperties, promptContextProvider, new WriteToolsProperties(false,
				java.time.Duration.ofMinutes(10)), clock);
	}

	public CustomerAgent(ChatClient chatClient, CustomerPrompt prompt, TenantProperties tenantProperties,
			PromptContextProvider promptContextProvider, WriteToolsProperties writeToolsProperties, Clock clock) {
		this.chatClient = chatClient;
		this.prompt = prompt;
		this.tenantProperties = tenantProperties;
		this.promptContextProvider = promptContextProvider;
		this.writeToolsProperties = writeToolsProperties;
		this.clock = clock;
	}

	/**
	 * Responde un turno de la clienta.
	 *
	 * @param turnToken identidad del turno ya verificada
	 * @param userMessage mensaje de la clienta
	 * @return texto de la respuesta y datos de uso del modelo
	 */
	public CustomerReply reply(TurnToken turnToken, String userMessage) {
		return reply(turnToken, userMessage, Map.of());
	}

	/**
	 * Responde un turno con variables adicionales para el prompt.
	 *
	 * <p>Se usa para inyectar contexto minimizado del backend (por ejemplo el vehiculo activo del
	 * garaje en MotionParts o la ficha estetica consentida en Kamerinos, ADR 0025). Las variables extra
	 * nunca sustituyen la identidad del turno ni la fecha del negocio: solo anaden datos de contexto al
	 * prompt.
	 *
	 * @param turnToken identidad del turno ya verificada
	 * @param userMessage mensaje de la clienta
	 * @param extraParams variables adicionales del prompt (puede ser {@code null})
	 * @return texto de la respuesta y datos de uso del modelo
	 */
	public CustomerReply reply(TurnToken turnToken, String userMessage, Map<String, Object> extraParams) {
		return reply(turnToken, userMessage, extraParams, Map.of());
	}

	/**
	 * Responde un turno con contexto adicional para el prompt y para las herramientas.
	 *
	 * <p>El {@code toolContext} no viaja al modelo: lo reciben las herramientas que declaran un parametro
	 * {@link org.springframework.ai.chat.model.ToolContext} (por ejemplo el colector de fuentes del RAG).
	 *
	 * @param turnToken identidad del turno ya verificada
	 * @param userMessage mensaje de la clienta
	 * @param extraParams variables adicionales del prompt (puede ser {@code null})
	 * @param toolContext datos para las herramientas (puede ser {@code null})
	 * @return texto de la respuesta y datos de uso del modelo
	 */
	public CustomerReply reply(TurnToken turnToken, String userMessage, Map<String, Object> extraParams,
			Map<String, Object> toolContext) {
		// El contexto del backend (ADR 0025) se inyecta en todos los caminos, incluido el HTTP del
		// ChatController; las variables explicitas del llamador tienen prioridad.
		Map<String, Object> promptParams = new java.util.LinkedHashMap<>(this.promptContextProvider.context(turnToken));
		if (extraParams != null) {
			promptParams.putAll(extraParams);
		}
		ChatResponse response = this.chatClient.prompt()
				.system(this.prompt.template().render(systemParams(turnToken, promptParams)))
				.user(userMessage)
				.advisors(advisors -> advisors.param(ChatMemory.CONVERSATION_ID, conversationId(turnToken)))
				.toolContext(toolContext == null ? Map.of() : toolContext)
				.call()
				.chatResponse();
		return toReply(response);
	}

	/**
	 * Id de memoria namespaced por tenant y canal (D-MEM).
	 *
	 * @param turnToken identidad del turno
	 * @return identificador de conversacion para la memoria
	 */
	static String conversationId(TurnToken turnToken) {
		return "%s:%s:%s".formatted(turnToken.tenantId(), turnToken.channel().name(), turnToken.conversationId());
	}

	private Map<String, Object> systemParams(TurnToken turnToken, Map<String, Object> extraParams) {
		LocalDate today = LocalDate.now(this.clock.withZone(this.tenantProperties.zoneId()));
		DateTimeFormatter textDate = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy",
				this.tenantProperties.localeId());
		Map<String, Object> params = new LinkedHashMap<>();
		if (extraParams != null) {
			params.putAll(extraParams);
		}
		params.put("tenant", this.tenantProperties.displayName());
		params.put("nombreAgente", this.tenantProperties.agentName());
		params.put("vertical", this.tenantProperties.vertical());
		params.put("descripcionNegocio", this.tenantProperties.description());
		params.put("ciudad", this.tenantProperties.city());
		params.put("idioma", this.tenantProperties.languageName());
		params.put("moneda", this.tenantProperties.currency());
		params.put("fechaActual", today.format(ISO_DATE));
		params.put("fechaActualTexto", today.format(textDate));
		params.put("zonaHoraria", this.tenantProperties.timeZone());
		// B6 (Fase 4): el mismo agente responde por WhatsApp y por el chat web, pero cada canal
		// interpreta un formato distinto. La instruccion la decide el codigo a partir del canal firmado
		// en el turn token; el modelo no elige el canal (R1).
		params.put(ChannelResponseFormat.CHANNEL_PARAM, turnToken.channel().name());
		params.put(ChannelResponseFormat.FORMAT_PARAM, ChannelResponseFormat.instructions(turnToken.channel()));
		// Las escrituras (agendar/mover/cancelar) son un flag: el prompt debe saberlo para no prometer
		// una cita que no se va a crear (R9).
		params.put("protocoloEscritura",
				this.writeToolsProperties != null && this.writeToolsProperties.enabled()
						? WriteProtocol.enabled()
						: WriteProtocol.disabled());
		return params;
	}

	private CustomerReply toReply(ChatResponse response) {
		String text = response.getResult() == null ? null : response.getResult().getOutput().getText();
		ChatResponseMetadata metadata = response.getMetadata();
		Usage usage = metadata == null ? null : metadata.getUsage();
		return new CustomerReply(text, this.prompt.version(), metadata == null ? null : metadata.getModel(),
				usage == null ? null : usage.getPromptTokens(), usage == null ? null : usage.getCompletionTokens());
	}

	/**
	 * Respuesta del agente con datos de uso.
	 *
	 * @param text texto para la clienta (puede ser {@code null} si el modelo no devolvio texto)
	 * @param promptVersion version del prompt usada
	 * @param model modelo que respondio
	 * @param promptTokens tokens de entrada informados por el proveedor
	 * @param completionTokens tokens de salida informados por el proveedor
	 */
	public record CustomerReply(String text, String promptVersion, String model, Integer promptTokens,
			Integer completionTokens) {
	}

}
