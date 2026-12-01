package com.temk.chatbot.backend.dto.kamerinos;

import java.util.List;

/**
 * Contexto minimo de la clienta en la API interna de Kamerinos ({@code GET /me/context}, ADR 0025).
 *
 * <p>El backend es el dueno de la identidad, del consentimiento y de la ficha estetica. Esta clase
 * solo deserializa el contrato: {@code aesthetic} llega unicamente cuando
 * {@code consent.sensitiveData=true}, y nunca incluye email, telefono, direccion, documentos ni pagos.
 *
 * @param identity identidad resuelta por el backend
 * @param consent consentimiento versionado de datos sensibles
 * @param aesthetic resumen aprobado por el salon; {@code null} sin consentimiento
 */
public record MeContextDto(Identity identity, Consent consent, Aesthetic aesthetic) {

	/** Identidad minimizada. */
	public record Identity(String userId, String displayName, String role) {
	}

	/** Consentimiento versionado y revocable. */
	public record Consent(boolean sensitiveData, String version, String grantedAt, String revokedAt) {
	}

	/** Resumen aprobado de la ficha estetica (no la nota clinica cruda). */
	public record Aesthetic(List<RecentService> recentServices, List<String> skinFlags, String notesSummary) {
	}

	/** Ultima cita completada que el backend autoriza a resumir. */
	public record RecentService(String date, String service) {
	}

}
