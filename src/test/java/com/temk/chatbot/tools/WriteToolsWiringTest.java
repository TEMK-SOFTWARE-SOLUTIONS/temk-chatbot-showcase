package com.temk.chatbot.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import com.temk.chatbot.backend.BackendClientConfig;

/** Cableado del feature flag de escrituras (R9): apagado por defecto y solo para el perfil customer. */
class WriteToolsWiringTest {

	private static final ApplicationContextRunner RUNNER = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
			.withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
			.withBean(tools.jackson.databind.ObjectMapper.class,
					() -> tools.jackson.databind.json.JsonMapper.builder().build())
			.withUserConfiguration(BackendClientConfig.class, ToolsConfig.class)
			.withPropertyValues("chatbot.backend.base-url=http://localhost:9", "chatbot.backend.internal-api-key=k",
					"chatbot.tenant.timezone=America/Bogota");

	@Test
	@DisplayName("con el flag apagado no se registran las escrituras")
	void writeToolsAreOffByDefault() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=customer").run(context -> {
			assertThat(context).doesNotHaveBean(BookingWriteTools.class);
			assertThat(context).doesNotHaveBean(PendingActionStore.class);
		});
	}

	@Test
	@DisplayName("con el flag encendido y perfil customer se registran las escrituras")
	void writeToolsAreWiredWhenEnabled() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=customer", "chatbot.tools.write.enabled=true")
				.run(context -> {
					assertThat(context).hasSingleBean(BookingWriteTools.class);
					assertThat(context).hasSingleBean(PendingActionStore.class);
				});
	}

	@Test
	@DisplayName("el perfil motionparts no recibe las escrituras de agenda")
	void motionPartsDoesNotGetBookingWrites() {
		RUNNER.withPropertyValues("chatbot.agent.tools-profile=motionparts", "chatbot.tools.write.enabled=true")
				.run(context -> assertThat(context).doesNotHaveBean(BookingWriteTools.class));
	}

}
