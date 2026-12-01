package com.temk.chatbot.tools;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.config.AgentProperties;
import com.temk.chatbot.config.FrontendProperties;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.config.WriteToolsProperties;

import tools.jackson.databind.ObjectMapper;

/**
 * Registra las herramientas del agente CLIENTAS para poder pasarlas al {@code ChatClient}.
 *
 * <p>El perfil del despliegue ({@code chatbot.agent.tools-profile}) selecciona un unico
 * {@link AgentToolset}: {@code customer} (Kamerinos: catalogo y agenda) o {@code motionparts} (Toby:
 * catalogo, stock, compatibilidad y garaje). Un despliegue no mezcla herramientas de dos verticales.
 *
 * <p>Las escrituras de agenda ({@link BookingWriteTools}) son un toolset adicional que solo se registra
 * con {@code chatbot.tools.write.enabled=true} y el perfil {@code customer} (R9): apagadas por defecto.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ TenantProperties.class, AgentProperties.class, FrontendProperties.class,
		WriteToolsProperties.class })
public class ToolsConfig {

	@Bean
	@ConditionalOnProperty(name = "chatbot.agent.tools-profile", havingValue = "customer", matchIfMissing = true)
	public CustomerTools customerTools(BackendClient backendClient, TenantProperties tenantProperties,
			FrontendProperties frontendProperties) {
		return new CustomerTools(backendClient, tenantProperties, frontendProperties);
	}

	@Bean
	@ConditionalOnProperty(name = "chatbot.agent.tools-profile", havingValue = "motionparts")
	public MotionPartsTools motionPartsTools(BackendClient backendClient, TenantProperties tenantProperties,
			FrontendProperties frontendProperties) {
		return new MotionPartsTools(backendClient, tenantProperties, frontendProperties);
	}

	/**
	 * Escrituras de agenda: solo existen con el perfil {@code customer}; cada bean exige ademas el flag
	 * {@code chatbot.tools.write.enabled=true}.
	 */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnProperty(name = "chatbot.agent.tools-profile", havingValue = "customer", matchIfMissing = true)
	static class BookingWritesConfig {

		@Bean
		@ConditionalOnProperty(name = "chatbot.tools.write.enabled", havingValue = "true")
		public PendingActionStore pendingActionStore(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
			return new PendingActionStore(jdbcTemplate, objectMapper);
		}

		@Bean
		@ConditionalOnProperty(name = "chatbot.tools.write.enabled", havingValue = "true")
		public BookingWriteTools bookingWriteTools(BackendClient backendClient, TenantProperties tenantProperties,
				PendingActionStore pendingActionStore, WriteToolsProperties writeToolsProperties) {
			return new BookingWriteTools(backendClient, tenantProperties, pendingActionStore, writeToolsProperties);
		}

	}

}
