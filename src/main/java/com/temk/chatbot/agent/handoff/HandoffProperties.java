package com.temk.chatbot.agent.handoff;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuracion de la politica de handoff (ADR 0027).
 *
 * <p>El perfil selecciona los temas sensibles del despliegue. Los perfiles viven en codigo porque son
 * parte de la seguridad del agente y se prueban con el resto de la politica; las listas
 * {@code extra-*} permiten anadir frases propias del negocio sin tocar codigo.
 *
 * @param profile perfil de temas sensibles ({@code BEAUTY} por defecto, {@code AUTOMOTIVE} para
 * MotionParts)
 * @param extraSafetyTopics frases adicionales que siempre derivan por seguridad
 * @param extraComplaintTopics frases adicionales que siempre derivan por reclamo
 * @param extraExplicitRequestTopics frases adicionales que siempre derivan por peticion explicita
 */
@ConfigurationProperties("chatbot.handoff")
public record HandoffProperties(
		@DefaultValue("BEAUTY") Profile profile,
		@DefaultValue List<String> extraSafetyTopics,
		@DefaultValue List<String> extraComplaintTopics,
		@DefaultValue List<String> extraExplicitRequestTopics) {

	/** Perfiles de temas sensibles soportados. */
	public enum Profile {

		/** Estetica: salud (embarazo, piel, medicacion, alergias), reclamos y peticion explicita. */
		BEAUTY,

		/** Automocion: seguridad vial (guardrail estrecho) + salud, reclamos y peticion explicita. */
		AUTOMOTIVE

	}

	/**
	 * Normaliza la configuracion: perfil nulo → {@code BEAUTY}; listas nulas o con entradas en blanco
	 * se limpian para que una variable de entorno vacia no active frases vacias.
	 */
	public HandoffProperties {
		profile = profile == null ? Profile.BEAUTY : profile;
		extraSafetyTopics = clean(extraSafetyTopics);
		extraComplaintTopics = clean(extraComplaintTopics);
		extraExplicitRequestTopics = clean(extraExplicitRequestTopics);
	}

	/** @return configuracion por defecto: perfil {@code BEAUTY}, sin frases extra */
	public static HandoffProperties defaults() {
		return new HandoffProperties(Profile.BEAUTY, List.of(), List.of(), List.of());
	}

	private static List<String> clean(List<String> values) {
		if (values == null) {
			return List.of();
		}
		return values.stream()
				.filter(value -> value != null && !value.isBlank())
				.map(String::trim)
				.toList();
	}

}
