package com.temk.chatbot.agent.handoff;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registra la politica de handoff, que decide en codigo cuando hay que pasar la conversacion a una
 * persona (regla R10). El perfil de temas sensibles es configuracion del despliegue (ADR 0027).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HandoffProperties.class)
public class HandoffConfig {

	@Bean
	public HandoffPolicy handoffPolicy(HandoffProperties properties) {
		return new HandoffPolicy(properties);
	}

}
