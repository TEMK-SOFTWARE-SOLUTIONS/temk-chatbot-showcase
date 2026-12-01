package com.temk.chatbot.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * Binding de {@code chatbot.tenant.default-tenant} (el campo {@code defaultTenant} del record).
 *
 * <p>El bug del tenant n.º 2 no fue de logica: la clave de {@code application.yml} decia
 * {@code chatbot.tenant.default}, que no enlaza con {@code defaultTenant}, asi que
 * {@code @DefaultValue("kamerinos")} ganaba para cualquier despliegue. Este test fija el nombre de la
 * clave y documenta por que la vieja no sirve.
 */
class TenantPropertiesBindingTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(TestConfig.class);

	@Test
	@DisplayName("chatbot.tenant.default-tenant enlaza con el tenant del perfil")
	void bindsTheKebabCaseKey() {
		this.runner.withPropertyValues("chatbot.tenant.default-tenant=motionparts").run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(TenantProperties.class).defaultTenant()).isEqualTo("motionparts");
		});
	}

	@Test
	@DisplayName("la clave vieja chatbot.tenant.default no enlaza y gana el valor por defecto")
	void doesNotBindTheLegacyKey() {
		this.runner.withPropertyValues("chatbot.tenant.default=motionparts").run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(TenantProperties.class).defaultTenant()).isEqualTo("kamerinos");
		});
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(TenantProperties.class)
	static class TestConfig {
	}

}
