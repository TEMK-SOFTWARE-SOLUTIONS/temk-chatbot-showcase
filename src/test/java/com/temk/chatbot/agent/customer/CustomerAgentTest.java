package com.temk.chatbot.agent.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.temk.chatbot.backend.BackendClientConfig;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.security.TurnToken;
import com.temk.chatbot.tools.CustomerTools;
import com.temk.chatbot.tools.ToolsConfig;
import com.temk.chatbot.usage.ToolCallLogger;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Comportamiento del agente CLIENTAS (T1.5) con un {@code ChatModel} doble: prompt, herramientas,
 * memoria con ventana y nombre de conversacion. Ningun test llama a un LLM real (R14).
 */
class CustomerAgentTest {

	/** Reloj fijo: en Bogota es el jueves 1 de octubre de 2026. */
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-01T12:00:00Z"),
			ZoneId.of("America/Bogota"));

	private final TestChatModel chatModel = new TestChatModel();

	private ApplicationContextRunner runner(int memoryWindow) {
		return new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
				.withUserConfiguration(BackendClientConfig.class, ToolsConfig.class, CustomerAgentConfig.class)
				.withBean(ChatModel.class, () -> this.chatModel)
				.withBean(ChatClient.Builder.class, () -> ChatClient.builder(this.chatModel))
				.withBean(ChatMemoryRepository.class, InMemoryChatMemoryRepository::new)
				.withBean(ToolCallLogger.class, () -> mock(ToolCallLogger.class))
				.withBean(org.springframework.jdbc.core.JdbcTemplate.class,
						() -> mock(org.springframework.jdbc.core.JdbcTemplate.class))
				.withBean(ObjectMapper.class, () -> JsonMapper.builder().build())
				.withPropertyValues("chatbot.backend.base-url=http://localhost:3001",
						"chatbot.backend.internal-api-key=test-key", "chatbot.tenant.display-name=Kamerinos SPA Bogota", "chatbot.tenant.agent-name=Toby",
						"chatbot.tenant.timezone=America/Bogota",
						"chatbot.tenant.description=centro de estética y bienestar",
						"chatbot.agent.memory-window=" + memoryWindow);
	}

	@Test
	@DisplayName("el prompt inyecta el negocio, la fecha de hoy y la zona horaria")
	void promptCarriesTenantDateAndTimeZone() {
		runner(10).run(context -> {
			agent(context).reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Cuanto cuesta un masaje?");

			Prompt prompt = this.chatModel.lastPrompt();
			assertThat(systemText(prompt)).contains("Toby")
					.contains("Kamerinos SPA Bogota")
					.contains("centro de estética y bienestar")
					.contains("2026-10-01")
					.contains("jueves 1 de octubre de 2026")
					.contains("America/Bogota");
			assertThat(userTexts(prompt)).containsExactly("Cuanto cuesta un masaje?");
		});
	}

	@Test
	@DisplayName("devuelve el texto y el uso de tokens del modelo con la version del prompt")
	void replyCarriesTextUsageAndPromptVersion() {
		runner(10).run(context -> {
			this.chatModel.replyWith("El masaje relajante cuesta $ 120.000.");

			CustomerAgent.CustomerReply reply = agent(context)
					.reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Cuanto cuesta?");

			assertThat(reply.text()).isEqualTo("El masaje relajante cuesta $ 120.000.");
			assertThat(reply.promptVersion()).isEqualTo("customer-agent.v7");
			assertThat(reply.model()).isEqualTo("test-model");
			assertThat(reply.promptTokens()).isEqualTo(11);
			assertThat(reply.completionTokens()).isEqualTo(7);
		});
	}

	@Test
	@DisplayName("las herramientas del agente exponen listar, consultar y disponibilidad con su descripcion")
	void toolsExposeReadOnlyActions() {
		runner(10).run(context -> {
			ToolCallback[] callbacks = ToolCallbacks.from(context.getBean(CustomerTools.class));

			assertThat(callbacks).hasSize(6);
			assertThat(callbacks).extracting(callback -> callback.getToolDefinition().name())
					.containsExactlyInAnyOrder("listarServicios", "consultarServicio", "consultarDisponibilidad",
							"misCitas", "enlaceAgendar", "enlaceTienda");
			assertThat(callbacks).allSatisfy(
					callback -> assertThat(callback.getToolDefinition().description()).isNotBlank());
		});
	}

	@Test
	@DisplayName("guarda el turno en memoria con el id namespaced por tenant y canal")
	void storesTurnInNamespacedMemory() {
		runner(10).run(context -> {
			agent(context).reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Hola, cuanto cuesta un masaje?");

			List<Message> messages = context.getBean(ChatMemory.class).get("kamerinos:WEB_WIDGET:conv-1");

			assertThat(messages).hasSize(2);
			assertThat(messages.get(0).getMessageType()).isEqualTo(MessageType.USER);
			assertThat(messages.get(0).getText()).isEqualTo("Hola, cuanto cuesta un masaje?");
			assertThat(messages.get(1).getMessageType()).isEqualTo(MessageType.ASSISTANT);
			assertThat(messages.get(1).getText()).isEqualTo("Claro, con gusto te ayudo.");
		});
	}

	@Test
	@DisplayName("la ventana de memoria descarta los mensajes mas antiguos")
	void memoryWindowDropsOldMessages() {
		runner(2).run(context -> {
			CustomerAgent agent = agent(context);
			agent.reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Primer mensaje");
			agent.reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Segundo mensaje");

			List<Message> messages = context.getBean(ChatMemory.class).get("kamerinos:WEB_WIDGET:conv-1");

			assertThat(messages).hasSize(2);
			assertThat(messages).extracting(Message::getText)
					.containsExactly("Segundo mensaje", "Claro, con gusto te ayudo.");
		});
	}

	@Test
	@DisplayName("aisla la memoria por canal y conversacion")
	void isolatesConversations() {
		runner(10).run(context -> {
			CustomerAgent agent = agent(context);
			agent.reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Mensaje del widget");
			agent.reply(turnToken(TurnToken.Channel.DASHBOARD, "conv-9"), "Mensaje del panel");

			ChatMemory memory = context.getBean(ChatMemory.class);
			assertThat(memory.get("kamerinos:WEB_WIDGET:conv-1")).extracting(Message::getText)
					.containsExactly("Mensaje del widget", "Claro, con gusto te ayudo.");
			assertThat(memory.get("kamerinos:DASHBOARD:conv-9")).extracting(Message::getText)
					.containsExactly("Mensaje del panel", "Claro, con gusto te ayudo.");
		});
	}

	@Test
	@DisplayName("sin escrituras el prompt no promete agendar y ofrece el enlace")
	void promptSaysWritesAreOff() {
		runner(10).run(context -> {
			agent(context).reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Agendame un masaje");

			assertThat(systemText(this.chatModel.lastPrompt()))
					.contains("no puedes crear, mover ni cancelar citas")
					.doesNotContain("dos pasos");
		});
	}

	@Test
	@DisplayName("con escrituras el prompt explica la confirmacion en dos pasos")
	void promptExplainsTwoStepConfirmation() {
		runner(10).withPropertyValues("chatbot.tools.write.enabled=true").run(context -> {
			CustomerAgent agent = new CustomerAgent(context.getBean(ChatClient.class),
					context.getBean(CustomerPrompt.class), context.getBean(TenantProperties.class),
					new com.temk.chatbot.agent.context.NoopPromptContextProvider(),
					new com.temk.chatbot.config.WriteToolsProperties(true, java.time.Duration.ofMinutes(10)), CLOCK);
			agent.reply(turnToken(TurnToken.Channel.WEB_LOGGED, "conv-1"), "Agendame un masaje");

			assertThat(systemText(this.chatModel.lastPrompt())).contains("dos pasos", "confirmar=true");
		});
	}

	@Test
	@DisplayName("en WhatsApp el prompt pide texto plano, sin Markdown y con *asteriscos simples* (B6)")
	void whatsappPromptRequestsPlainText() {
		runner(10).run(context -> {
			agent(context).reply(turnToken(TurnToken.Channel.WHATSAPP, "wa-1"), "Cuanto cuesta un masaje?");

			assertThat(systemText(this.chatModel.lastPrompt()))
					.contains("Canal actual: WHATSAPP")
					.contains("WhatsApp")
					.contains("texto plano")
					.contains("No uses **negrita**")
					.contains("*asteriscos simples*")
					.doesNotContain("{formatoRespuesta}")
					.doesNotContain("{canal}");
		});
	}

	@Test
	@DisplayName("en el chat web el prompt mantiene Markdown (B6)")
	void webPromptKeepsMarkdown() {
		runner(10).run(context -> {
			agent(context).reply(turnToken(TurnToken.Channel.WEB_WIDGET, "conv-1"), "Cuanto cuesta un masaje?");

			assertThat(systemText(this.chatModel.lastPrompt()))
					.contains("Canal actual: WEB_WIDGET")
					.contains("chat web")
					.contains("interpreta Markdown")
					.doesNotContain("{formatoRespuesta}");
		});
	}

	@Test
	@DisplayName("el prompt v7 obliga a copiar la URL real y no inventar preferencias ni handoff (bug E2E)")
	void promptExplainsLinksAndMemoryLimits() {
		runner(10).run(context -> {
			agent(context).reply(turnToken(TurnToken.Channel.WHATSAPP, "wa-1"), "Donde agendo?");

			assertThat(systemText(this.chatModel.lastPrompt()))
					.contains("copia **literalmente** la URL")
					.contains("Nunca escribas `[enlaceAgendar]`")
					.contains("No tienes ninguna herramienta para guardar preferencias")
					.contains("No digas \"dejo anotado\"");
		});
	}

	@Test
	@DisplayName("el id de memoria sigue el formato tenant:canal:conversacion")
	void conversationIdIsNamespaced() {
		assertThat(CustomerAgent.conversationId(turnToken(TurnToken.Channel.WHATSAPP, "abc-123")))
				.isEqualTo("kamerinos:WHATSAPP:abc-123");
	}

	private CustomerAgent agent(AssertableApplicationContext context) {
		return new CustomerAgent(context.getBean(ChatClient.class), context.getBean(CustomerPrompt.class),
				context.getBean(TenantProperties.class), CLOCK);
	}

	private static String systemText(Prompt prompt) {
		return prompt.getInstructions().stream()
				.filter(message -> message.getMessageType() == MessageType.SYSTEM)
				.map(Message::getText)
				.findFirst()
				.orElseThrow();
	}

	private static List<String> userTexts(Prompt prompt) {
		return prompt.getInstructions().stream()
				.filter(message -> message.getMessageType() == MessageType.USER)
				.map(Message::getText)
				.toList();
	}

	private static TurnToken turnToken(TurnToken.Channel channel, String conversationId) {
		return new TurnToken("turn-1", "kamerinos", conversationId, channel, TurnToken.Agent.CLIENTAS, null, null, null,
				Instant.now().plusSeconds(300), "turn-token-123");
	}
}
