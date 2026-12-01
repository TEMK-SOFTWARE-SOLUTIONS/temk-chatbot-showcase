package com.temk.chatbot.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Clave de origen del turno (ADR 0020, hallazgo H-04 y B7 de la Fase 4): el usuario manda cuando lo hay,
 * despues la clave propia del canal (WhatsApp no tiene IP) y por ultimo la IP resuelta por el backend. Es
 * la clave del tope que impide que un solo origen agote el presupuesto del tenant, asi que no puede ser
 * rotable (a diferencia del conversationId).
 */
class TurnTokenTest {

	@Test
	@DisplayName("un turno logueado se cuenta por usuario, aunque el token traiga originKey e IP")
	void loggedTurnOriginatesFromTheUser() {
		assertThat(token("user-7", "wa:abc123", "203.0.113.7").origin()).isEqualTo("user:user-7");
	}

	@Test
	@DisplayName("un turno anonimo de WhatsApp se cuenta por originKey, no por la IP")
	void anonymousWhatsAppTurnOriginatesFromOriginKey() {
		assertThat(token(null, "wa:abc123", "203.0.113.7").origin()).isEqualTo("wa:abc123");
	}

	@Test
	@DisplayName("originKey es el origen cuando el token no trae IP")
	void originKeyWithoutIp() {
		assertThat(token(null, "wa:abc123", null).origin()).isEqualTo("wa:abc123");
	}

	@Test
	@DisplayName("un turno anonimo web se cuenta por la IP que resolvio el backend")
	void anonymousTurnOriginatesFromTheIp() {
		assertThat(token(null, null, "203.0.113.7").origin()).isEqualTo("ip:203.0.113.7");
	}

	@Test
	@DisplayName("sin usuario, originKey ni claim de IP el turno no tiene origen (tolerancia de ADR 0020)")
	void turnWithoutOrigin() {
		assertThat(token(null, null, null).origin()).isNull();
	}

	private static TurnToken token(String userId, String originKey, String clientIp) {
		return new TurnToken("turn-1", "kamerinos", "conv-1", TurnToken.Channel.WEB_WIDGET,
				TurnToken.Agent.CLIENTAS, userId, null, clientIp, originKey, Instant.now().plusSeconds(300),
				"raw-token");
	}

}
