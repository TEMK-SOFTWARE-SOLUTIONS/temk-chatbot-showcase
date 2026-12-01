package com.temk.chatbot.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Convierte un turn token ya verificado (firma, caducidad, audiencia e issuer) en un
 * {@link TurnTokenAuthentication}.
 *
 * <p>Valida la <strong>forma</strong> de los claims de negocio (obligatorios y valores soportados).
 * Si algo no cuadra lanza {@link BadCredentialsException}, que Spring Security traduce a 401.
 */
public class TurnTokenAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

	@Override
	public AbstractAuthenticationToken convert(Jwt jwt) {
		try {
			TurnToken turnToken = new TurnToken(
					require(jwt, "jti"),
					require(jwt, "tenantId"),
					require(jwt, "conversationId"),
					parseEnum(TurnToken.Channel.class, "channel", require(jwt, "channel")),
					parseEnum(TurnToken.Agent.class, "agent", require(jwt, "agent")),
					optional(jwt, "userId"),
					optionalEnum(TurnToken.Role.class, "role", optional(jwt, "role")),
					// Claim opcional de H-04 (ADR 0020), ya emitido por saaspa-backend (su PR #84): da la
					// clave del tope por origen. Si un despliegue no lo mandara, el turno va sin origen y no
					// se le aplica ese tope (lo delata el WARN de TurnCostGuard y origin_hash IS NULL).
					optional(jwt, "clientIp"),
					// Claim opcional de B7 (Fase 4): clave de origen propia del canal cuando no hay usuario
					// ni IP (WhatsApp: wa:<hash(waId)>). Misma semantica tolerante que clientIp.
					optional(jwt, "originKey"),
					jwt.getExpiresAt(),
					jwt.getTokenValue());
			return new TurnTokenAuthentication(turnToken);
		}
		catch (RuntimeException ex) {
			throw new BadCredentialsException("Turn token rechazado: " + ex.getMessage(), ex);
		}
	}

	private static String require(Jwt jwt, String claim) {
		String value = optional(jwt, claim);
		if (value == null) {
			throw new IllegalStateException("falta el claim " + claim);
		}
		return value;
	}

	private static String optional(Jwt jwt, String claim) {
		String value = jwt.getClaimAsString(claim);
		return (value == null || value.isBlank()) ? null : value;
	}

	private static <E extends Enum<E>> E parseEnum(Class<E> type, String claim, String value) {
		try {
			return Enum.valueOf(type, value);
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("el claim " + claim + " tiene un valor no soportado: " + value);
		}
	}

	private static <E extends Enum<E>> E optionalEnum(Class<E> type, String claim, String value) {
		return value == null ? null : parseEnum(type, claim, value);
	}
}
