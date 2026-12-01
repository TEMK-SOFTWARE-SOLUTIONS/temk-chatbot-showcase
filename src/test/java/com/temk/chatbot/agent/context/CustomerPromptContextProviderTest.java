package com.temk.chatbot.agent.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.backend.BackendUnavailableException;
import com.temk.chatbot.backend.dto.kamerinos.MeContextDto;
import com.temk.chatbot.security.TurnToken;

/**
 * Contexto de Kamerinos para el prompt (ADR 0025): identidad, consentimiento y ficha estetica.
 *
 * <p>El caso importante es el de privacidad: sin consentimiento no se inyecta ningun dato de la ficha
 * y el prompt lo recibe explicitamente como "sin ficha estetica autorizada".
 */
class CustomerPromptContextProviderTest {

	private static final String TURN_TOKEN = "turn-token-kamerinos";

	private final BackendClient backendClient = mock(BackendClient.class);

	private final CustomerPromptContextProvider provider = new CustomerPromptContextProvider(this.backendClient);

	@Test
	@DisplayName("con consentimiento inyecta el nombre y el resumen de la ficha estetica")
	void injectsAestheticWhenConsented() {
		given(this.backendClient.get(eq(CustomerPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class))).willReturn(context(true));

		var params = this.provider.context(token("user-1"));

		assertThat(params).containsEntry("nombreCliente", "Juan Perez")
				.containsEntry("consentimientoDatosSensibles", "otorgado")
				.containsEntry("contextoEstetico",
						"ultimos servicios: masaje relajante (2026-10-12), limpieza facial (2026-09-30); "
								+ "piel: acne, piel sensible; resumen aprobado: prefiere presion suave");
	}

	@Test
	@DisplayName("sin consentimiento no inyecta ficha estetica aunque el backend la mande")
	void hidesAestheticWithoutConsent() {
		MeContextDto context = new MeContextDto(new MeContextDto.Identity("user-1", "Juan Perez", "CLIENTE"),
				new MeContextDto.Consent(false, "2026-11-02", null, "2026-11-02"),
				new MeContextDto.Aesthetic(List.of(new MeContextDto.RecentService("2026-10-12", "masaje")),
						List.of("acne"), "prefiere presion suave"));
		given(this.backendClient.get(eq(CustomerPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class))).willReturn(context);

		var params = this.provider.context(token("user-1"));

		assertThat(params).containsEntry("consentimientoDatosSensibles", "no otorgado")
				.containsEntry("contextoEstetico", "sin ficha estetica autorizada");
	}

	@Test
	@DisplayName("con consentimiento pero ficha vacia el contexto queda neutro")
	void consentedWithoutData() {
		MeContextDto context = new MeContextDto(new MeContextDto.Identity("user-1", "Juan Perez", "CLIENTE"),
				new MeContextDto.Consent(true, "2026-11-02", "2026-11-02T10:00:00.000Z", null),
				new MeContextDto.Aesthetic(List.of(), List.of(), null));

		var params = this.provider.toPromptParams(context);

		assertThat(params).containsEntry("contextoEstetico", "sin ficha estetica autorizada")
				.containsEntry("consentimientoDatosSensibles", "otorgado");
	}

	@Test
	@DisplayName("un turno anonimo no llama al backend")
	void anonymousDoesNotCallBackend() {
		var params = this.provider.context(token(null));

		assertThat(params).containsEntry("nombreCliente", "")
				.containsEntry("consentimientoDatosSensibles", "no otorgado")
				.containsEntry("contextoEstetico", "sin ficha estetica autorizada");
		verifyNoInteractions(this.backendClient);
	}

	@Test
	@DisplayName("si el backend falla, el turno sigue sin contexto (fallo abierto)")
	void backendFailureFailsOpen() {
		given(this.backendClient.get(eq(CustomerPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class)))
				.willThrow(new BackendUnavailableException("me/context", new IllegalStateException("timeout")));

		var params = this.provider.context(token("user-1"));

		assertThat(params).containsEntry("contextoEstetico", "sin ficha estetica autorizada")
				.containsEntry("nombreCliente", "");
		then(this.backendClient).should().get(eq(CustomerPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class));
	}

	private static MeContextDto context(boolean consented) {
		return new MeContextDto(new MeContextDto.Identity("user-1", "Juan Perez", "CLIENTE"),
				new MeContextDto.Consent(consented, "2026-11-02", "2026-11-02T10:00:00.000Z", null),
				new MeContextDto.Aesthetic(
						List.of(new MeContextDto.RecentService("2026-10-12", "masaje relajante"),
								new MeContextDto.RecentService("2026-09-30", "limpieza facial")),
						List.of("acne", "piel sensible"), "prefiere presion suave"));
	}

	private static TurnToken token(String userId) {
		return new TurnToken("turn-1", "kamerinos", "conv-1", TurnToken.Channel.WEB_LOGGED,
				TurnToken.Agent.CLIENTAS, userId, userId == null ? null : TurnToken.Role.CLIENTE, null,
				Instant.now().plusSeconds(300), TURN_TOKEN);
	}

}
