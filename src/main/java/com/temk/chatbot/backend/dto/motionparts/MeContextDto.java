package com.temk.chatbot.backend.dto.motionparts;

import java.util.List;

/**
 * Contexto del cliente en la API interna de MotionParts ({@code GET /me/context}).
 *
 * <p>El backend es el dueno de la identidad y del garaje (ADR 0025): el chatbot no consulta Mongo. El
 * `displayName` puede ser nulo y nunca contiene email, telefono ni documento. En fase 1
 * `consent.sensitiveData` es siempre {@code false}.
 *
 * @param identity identidad resuelta por el backend
 * @param consent consentimiento (solo el indicador de datos sensibles)
 * @param vehicles garaje del usuario, con un unico `active=true` si hay vehiculos
 */
public record MeContextDto(Identity identity, Consent consent, List<GarageVehicle> vehicles) {

	/** Identidad minimizada. */
	public record Identity(String userId, String displayName, String role) {
	}

	/** Consentimiento del contrato comun con Kamerinos. */
	public record Consent(boolean sensitiveData) {
	}

	/** Vehiculo del garaje. */
	public record GarageVehicle(
			String id,
			String brand,
			String model,
			Integer year,
			String engine,
			String fuel,
			String transmission,
			String version,
			Boolean active) {
	}

}
