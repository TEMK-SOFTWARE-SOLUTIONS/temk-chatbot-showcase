package com.temk.chatbot.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Herramientas de escritura de la Fase 2 (ADR 0008/0012/0021).
 *
 * <p>Apagadas por defecto: un despliegue las enciende solo cuando su backend expone las escrituras y
 * el negocio lo autoriza. Con {@code enabled=false} no se registra ninguna herramienta que modifique
 * datos (R9).
 *
 * @param enabled si las herramientas de escritura estan activas
 * @param pendingTtl vigencia de una accion pendiente de confirmacion; pasado ese plazo hay que
 *     proponerla de nuevo
 */
@ConfigurationProperties("chatbot.tools.write")
public record WriteToolsProperties(
		@DefaultValue("false") boolean enabled,
		@DefaultValue("10m") Duration pendingTtl) {

	public WriteToolsProperties {
		if (pendingTtl == null || pendingTtl.isNegative() || pendingTtl.isZero()) {
			throw new IllegalArgumentException("chatbot.tools.write.pending-ttl debe ser mayor que cero");
		}
	}

}
