package com.temk.chatbot.agent.customer;

import java.lang.reflect.Method;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.temk.chatbot.agent.context.NoopPromptContextProvider;
import com.temk.chatbot.agent.context.PromptContextProvider;
import com.temk.chatbot.config.AgentProperties;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.config.WriteToolsProperties;
import com.temk.chatbot.tools.AgentToolset;
import com.temk.chatbot.usage.LoggingToolCallback;
import com.temk.chatbot.usage.ToolCallLogger;

import tools.jackson.databind.ObjectMapper;

/**
 * Cableado del agente CLIENTAS.
 *
 * <p>La memoria usa el {@code ChatMemoryRepository} de Spring AI (JDBC sobre el esquema {@code ia},
 * cuya tabla crea Flyway V1; D-MEM) con la ventana configurada en {@code chatbot.agent.memory-window}.
 * Se declara aqui un {@code ChatMemory} propio a proposito: asi la ventana es explicita y no depende
 * de los valores por defecto de la autoconfiguracion.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ AgentProperties.class, WriteToolsProperties.class })
public class CustomerAgentConfig {

	@Bean
	public ChatMemory chatMemory(ChatMemoryRepository chatMemoryRepository, AgentProperties agentProperties) {
		return MessageWindowChatMemory.builder()
				.chatMemoryRepository(chatMemoryRepository)
				.maxMessages(agentProperties.memoryWindow())
				.build();
	}

	@Bean
	public MessageChatMemoryAdvisor chatMemoryAdvisor(ChatMemory chatMemory) {
		return MessageChatMemoryAdvisor.builder(chatMemory).build();
	}

	@Bean
	public CustomerPrompt customerSystemPrompt(AgentProperties agentProperties) {
		String filename = agentProperties.customerPrompt().getFilename();
		String version = filename == null ? "unknown" : filename.replaceFirst("\\.md$", "");
		return new CustomerPrompt(new PromptTemplate(agentProperties.customerPrompt()), version);
	}

	@Bean
	public ChatClient customerChatClient(ChatClient.Builder chatClientBuilder, List<AgentToolset> agentToolsets,
			MessageChatMemoryAdvisor chatMemoryAdvisor, ToolCallLogger toolCallLogger, ObjectMapper objectMapper) {
		// defaultTools acepta tanto POJOs con @Tool como instancias de ToolCallback (asi se registran
		// las envueltas para auditar); defaultToolCallbacks esta deprecado en Spring AI 2.0.
		return chatClientBuilder.defaultTools(wrapToolsets(agentToolsets, toolCallLogger, objectMapper))
				.defaultAdvisors(chatMemoryAdvisor)
				.build();
	}

	/**
	 * Envuelve cada herramienta en {@link LoggingToolCallback} para auditar sus llamadas.
	 *
	 * <p>Spring AI 2.0 rechaza un {@code ToolContext} no vacio cuando el metodo de la herramienta no
	 * declara ese parametro, asi que el contexto del turno (colectores de fuentes y enlaces) solo se
	 * marca como soportado en las herramientas que lo declaran. Sin este filtro, cualquier turno que
	 * llame a una herramienta de catalogo falla (issue #50).
	 *
	 * @param toolsets herramientas del perfil y, si aplica, del RAG
	 * @param toolCallLogger auditor de tool calls
	 * @param objectMapper serializador para el registro acotado
	 * @return callbacks envueltos, listos para {@code defaultTools}
	 */
	static ToolCallback[] wrapToolsets(List<AgentToolset> toolsets, ToolCallLogger toolCallLogger,
			ObjectMapper objectMapper) {
		return toolsets.stream().flatMap(toolset -> {
			Set<String> contextAware = contextAwareToolNames(toolset.tools());
			return Arrays.stream(ToolCallbacks.from(toolset.tools()))
					.map(callback -> new LoggingToolCallback(callback, toolCallLogger, objectMapper,
							contextAware.contains(callback.getToolDefinition().name())));
		}).toArray(ToolCallback[]::new);
	}

	/**
	 * Nombres de las herramientas cuyo metodo declara un {@link ToolContext}; solo a esas se les
	 * reenvia el contexto del turno (colectores de fuentes y enlaces).
	 */
	static Set<String> contextAwareToolNames(Object tools) {
		return Arrays.stream(tools.getClass().getMethods())
				.filter(method -> method.isAnnotationPresent(Tool.class))
				.filter(CustomerAgentConfig::hasToolContextParameter)
				.map(CustomerAgentConfig::toolName)
				.collect(Collectors.toSet());
	}

	private static boolean hasToolContextParameter(Method method) {
		return Arrays.stream(method.getParameterTypes()).anyMatch(ToolContext.class::isAssignableFrom);
	}

	private static String toolName(Method method) {
		String name = method.getAnnotation(Tool.class).name();
		return name == null || name.isBlank() ? method.getName() : name;
	}

	@Bean
	public CustomerAgent customerAgent(ChatClient customerChatClient, CustomerPrompt customerSystemPrompt,
			TenantProperties tenantProperties, ObjectProvider<PromptContextProvider> promptContextProvider,
			WriteToolsProperties writeToolsProperties) {
		return new CustomerAgent(customerChatClient, customerSystemPrompt, tenantProperties,
				promptContextProvider.getIfAvailable(NoopPromptContextProvider::new), writeToolsProperties,
				Clock.systemDefaultZone());
	}
}
