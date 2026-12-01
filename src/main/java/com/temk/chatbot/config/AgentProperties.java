package com.temk.chatbot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * Configuracion del agente conversacional.
 *
 * @param memoryWindow ventana de memoria: cuantos mensajes (usuario y asistente) se envian al modelo
 * @param customerPrompt prompt de sistema del agente CLIENTAS, versionado y propio del perfil de negocio
 * @param toolsProfile perfil de herramientas del agente (ADR 0022/0027): {@code CUSTOMER} para el
 * catalogo y la agenda de Kamerinos, {@code MOTIONPARTS} para el catalogo, stock, compatibilidad y
 * garaje de MotionParts
 */
@ConfigurationProperties("chatbot.agent")
public record AgentProperties(
		@DefaultValue("10") int memoryWindow,
		@DefaultValue("classpath:prompts/customer-agent.v7.md") Resource customerPrompt,
		@DefaultValue("CUSTOMER") ToolsProfile toolsProfile) {

	/** Perfil de herramientas registradas en el {@code ChatClient} del agente CLIENTAS. */
	public enum ToolsProfile {

		/** Kamerinos: catalogo de servicios y disponibilidad. */
		CUSTOMER,

		/** MotionParts: catalogo de repuestos, stock, compatibilidad, vehiculos y garaje. */
		MOTIONPARTS

	}

}
