package com.temk.chatbot.agent.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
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
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.temk.chatbot.agent.context.MotionPartsPromptContextProvider;
import com.temk.chatbot.agent.context.PromptContextConfig;
import com.temk.chatbot.agent.context.PromptContextProvider;
import com.temk.chatbot.backend.BackendClientConfig;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.security.TurnToken;
import com.temk.chatbot.tools.AgentToolset;
import com.temk.chatbot.tools.CustomerTools;
import com.temk.chatbot.tools.MotionPartsTools;
import com.temk.chatbot.tools.ToolsConfig;
import com.temk.chatbot.usage.ToolCallLogger;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Perfil de MotionParts/Toby: el mismo agente CLIENTAS usa el prompt, las herramientas y el contexto
 * del garaje del perfil {@code motionparts}, sin tocar Kamerinos (ADR 0022/0025/0027).
 */
class MotionPartsAgentTest {

	private final TestChatModel chatModel = new TestChatModel();

	private ApplicationContextRunner runner() {
		return new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
				.withUserConfiguration(BackendClientConfig.class, ToolsConfig.class, PromptContextConfig.class,
						CustomerAgentConfig.class)
				.withBean(ChatModel.class, () -> this.chatModel)
				.withBean(ChatClient.Builder.class, () -> ChatClient.builder(this.chatModel))
				.withBean(ChatMemoryRepository.class, InMemoryChatMemoryRepository::new)
				.withBean(ToolCallLogger.class, () -> mock(ToolCallLogger.class))
				.withBean(ObjectMapper.class, () -> JsonMapper.builder().build())
				.withPropertyValues("chatbot.backend.base-url=http://localhost:3001",
						"chatbot.backend.internal-api-key=test-key",
						"chatbot.tenant.default-tenant=motionparts",
						"chatbot.tenant.display-name=MotionParts",
						"chatbot.tenant.agent-name=Toby",
						"chatbot.tenant.vertical=automotriz",
						"chatbot.tenant.description=repuestos y accesorios para vehiculos",
						"chatbot.tenant.city=Bogota",
						"chatbot.tenant.currency=COP",
						"chatbot.tenant.locale=es-CO",
						"chatbot.tenant.timezone=America/Bogota",
						"chatbot.agent.tools-profile=motionparts",
						"chatbot.agent.customer-prompt=classpath:prompts/motionparts.v1.md",
						"chatbot.agent.memory-window=10",
						"chatbot.frontend.base-url=https://shop.test");
	}

	@Test
	@DisplayName("el perfil motionparts registra las tools, el prompt y el contexto de Toby")
	void usesMotionPartsProfile() {
		runner().run(context -> {
			assertThat(context).hasSingleBean(MotionPartsTools.class);
			assertThat(context).doesNotHaveBean(CustomerTools.class);
			assertThat(context.getBean(AgentToolset.class)).isInstanceOf(MotionPartsTools.class);
			assertThat(context.getBean(PromptContextProvider.class)).isInstanceOf(MotionPartsPromptContextProvider.class);
			assertThat(context.getBean(CustomerPrompt.class).version()).isEqualTo("motionparts.v1");
			// La clave es `default-tenant`, no `default`: con la clave vieja el binding no enlazaba y
			// @DefaultValue("kamerinos") ganaba aunque el perfil fuera MotionParts.
			assertThat(context.getBean(TenantProperties.class).defaultTenant()).isEqualTo("motionparts");
		});
	}

	@Test
	@DisplayName("el prompt de Toby incluye el negocio y el contexto del garaje")
	void promptCarriesTobyAndGarage() {
		runner().run(context -> {
			TurnToken token = new TurnToken("turn-1", "motionparts", "conv-1", TurnToken.Channel.WEB_WIDGET,
					TurnToken.Agent.CLIENTAS, null, null, null, Instant.now().plusSeconds(300), "turn-token-123");

			context.getBean(CustomerAgent.class).reply(token, "Tienen pastillas de freno para un Corolla 2020?");

			String system = systemText(this.chatModel.lastPrompt());
			assertThat(system).contains("Toby", "MotionParts", "repuestos y accesorios")
					.contains("El vehículo activo del garaje es: no registrado")
					.doesNotContain("Kamerinos", "centro de estetica");
		});
	}

	@Test
	@DisplayName("las herramientas registradas son las de MotionParts, no las de la agenda")
	void registersMotionPartsTools() {
		runner().run(context -> {
			ToolCallback[] callbacks = ToolCallbacks.from(context.getBean(MotionPartsTools.class));

			assertThat(Arrays.stream(callbacks).map(callback -> callback.getToolDefinition().name()))
					.contains("buscarProductos", "consultarProducto", "consultarStock", "consultarCompatibilidad",
							"buscarVehiculo", "miGaraje", "enlaceProducto", "enlaceCarrito", "enlaceCheckout")
					.doesNotContain("listarServicios", "consultarDisponibilidad");
		});
	}

	@Test
	@DisplayName("el ToolContext del colector no se expone en el esquema de las herramientas de enlace")
	void hidesToolContextFromLinkToolSchemas() {
		runner().run(context -> {
			ToolCallback[] callbacks = ToolCallbacks.from(context.getBean(MotionPartsTools.class));

			assertThat(Arrays.stream(callbacks)
					.filter(callback -> callback.getToolDefinition().name().startsWith("enlace"))
					.map(callback -> callback.getToolDefinition().inputSchema()))
					.isNotEmpty()
					.allSatisfy(schema -> assertThat(schema).doesNotContain("toolContext"));
		});
	}

	private static String systemText(Prompt prompt) {
		return prompt.getInstructions().stream()
				.filter(message -> message.getMessageType() == MessageType.SYSTEM)
				.map(Message::getText)
				.findFirst()
				.orElseThrow();
	}

}
