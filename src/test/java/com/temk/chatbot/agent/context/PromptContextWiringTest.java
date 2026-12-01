package com.temk.chatbot.agent.context;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.temk.chatbot.backend.BackendClientConfig;

/** Cableado del proveedor de contexto: uno por perfil, y ninguno que llame al backend por error. */
class PromptContextWiringTest {

	private static final ApplicationContextRunner RUNNER = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
			.withUserConfiguration(BackendClientConfig.class, PromptContextConfig.class)
			.withPropertyValues("chatbot.backend.base-url=http://localhost:9",
					"chatbot.backend.internal-api-key=k");

	@Test
	@DisplayName("el perfil customer registra el proveedor de Kamerinos")
	void customerProfileGetsKamerinosProvider() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=customer")
				.run(context -> assertThat(context).hasSingleBean(PromptContextProvider.class)
						.getBean(PromptContextProvider.class)
						.isInstanceOf(CustomerPromptContextProvider.class));
	}

	@Test
	@DisplayName("el perfil motionparts conserva su proveedor de garaje")
	void motionPartsProfileGetsGarageProvider() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=motionparts")
				.run(context -> assertThat(context).hasSingleBean(PromptContextProvider.class)
						.getBean(PromptContextProvider.class)
						.isInstanceOf(MotionPartsPromptContextProvider.class));
	}

	@Test
	@DisplayName("sin perfil conocido no se registra proveedor y el agente usa el neutro")
	void unknownProfileHasNoProvider() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=other")
				.run(context -> assertThat(context).doesNotHaveBean(PromptContextProvider.class));
	}

}
