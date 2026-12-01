package com.temk.chatbot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Base del frontend del negocio para construir enlaces profundos (regla R12).
 *
 * <p>El agente no inventa URLs: las herramientas de enlace las construyen con este valor y responden
 * {@code ok=false} si esta vacio.
 *
 * @param baseUrl URL base del frontend (por ejemplo {@code https://motionparts.example})
 */
@ConfigurationProperties("chatbot.frontend")
public record FrontendProperties(@DefaultValue("") String baseUrl) {

	/** @return {@code true} si hay una base configurada para construir enlaces */
	public boolean isConfigured() {
		return this.baseUrl != null && !this.baseUrl.isBlank();
	}

}
