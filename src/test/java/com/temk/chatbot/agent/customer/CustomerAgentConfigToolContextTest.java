package com.temk.chatbot.agent.customer;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.temk.chatbot.backend.BackendClientConfig;
import java.util.Map;

import org.springframework.ai.tool.ToolCallback;

import com.temk.chatbot.tools.AgentToolset;
import com.temk.chatbot.tools.ToolsConfig;
import com.temk.chatbot.usage.ToolCallLogger;

import tools.jackson.databind.json.JsonMapper;

/**
 * Cableado del {@code ToolContext}: solo las herramientas cuyo metodo lo declara lo reciben.
 *
 * <p>Regresion del issue #50: Spring AI 2.0 rechaza un contexto no vacio en herramientas que no lo
 * declaran, asi que el agente debe marcar el soporte por herramienta y no para todas.
 */
class CustomerAgentConfigToolContextTest {

	private static final ApplicationContextRunner RUNNER = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
			.withUserConfiguration(BackendClientConfig.class, ToolsConfig.class)
			.withPropertyValues("chatbot.backend.base-url=http://localhost:9", "chatbot.backend.internal-api-key=k",
					"chatbot.tenant.timezone=America/Bogota", "chatbot.tenant.currency=COP",
					"chatbot.tenant.locale=es-CO");

	@Test
	@DisplayName("solo los enlaces de Kamerinos declaran ToolContext; el catalogo y la agenda no")
	void customerToolsOnlyExposeLinkToolsAsContextAware() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=customer").run(context -> {
			Object tools = context.getBean("customerTools");

			assertThat(CustomerAgentConfig.contextAwareToolNames(tools))
					.containsExactlyInAnyOrder("enlaceAgendar", "enlaceTienda")
					.doesNotContain("listarServicios", "consultarDisponibilidad", "misCitas");
		});
	}

	@Test
	@DisplayName("las herramientas de enlace de MotionParts si lo declaran")
	void motionPartsLinkToolsAreContextAware() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=motionparts").run(context -> {
			Object tools = context.getBean("motionPartsTools");

			assertThat(CustomerAgentConfig.contextAwareToolNames(tools))
					.containsExactlyInAnyOrder("enlaceProducto", "enlaceCarrito", "enlaceCheckout");
		});
	}

	@Test
	@DisplayName("una herramienta sin ToolContext no falla cuando el turno trae contexto")
	void nonContextToolIgnoresTurnContext() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=customer").run(context -> {
			Object tools = context.getBean("customerTools");
			ToolCallback[] callbacks = CustomerAgentConfig.wrapToolsets(java.util.List.of((AgentToolset) tools),
					org.mockito.Mockito.mock(ToolCallLogger.class), JsonMapper.builder().build());
			ToolCallback catalogue = java.util.Arrays.stream(callbacks)
					.filter(callback -> callback.getToolDefinition().name().equals("listarServicios"))
					.findFirst()
					.orElseThrow();

			// El backend no responde (localhost:9), pero la llamada no revienta por el contexto.
			String result = catalogue.call("{}", new ToolContext(Map.of("suggestedLinkCollector", new Object())));

			assertThat(result).contains("\"ok\":false");
		});
	}

	@Test
	@DisplayName("una herramienta con parametro ToolContext se detecta por el nombre de su anotacion")
	void detectsToolsByAnnotationName() {
		assertThat(CustomerAgentConfig.contextAwareToolNames(new ContextAwareToolset()))
				.containsExactly("consultaConContexto");
	}

	/** Doble minimo: un tool con contexto y otro sin el. */
	private static final class ContextAwareToolset implements AgentToolset {

		@Override
		public Object tools() {
			return this;
		}

		@Tool(name = "consultaConContexto", description = "prueba")
		public String withContext(ToolContext toolContext) {
			return "ok";
		}

		@Tool(name = "consultaSinContexto", description = "prueba")
		public String withoutContext() {
			return "ok";
		}

	}

}
