package com.temk.chatbot.agent.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.backend.BackendUnavailableException;
import com.temk.chatbot.backend.dto.motionparts.MeContextDto;
import com.temk.chatbot.security.TurnToken;

/**
 * Contexto de MotionParts para el prompt (ADR 0025): garaje, vehiculo activo y fallo abierto.
 */
class MotionPartsPromptContextProviderTest {

	private static final String TURN_TOKEN = "turn-token-motionparts";

	private final BackendClient backendClient = mock(BackendClient.class);

	private final MotionPartsPromptContextProvider provider = new MotionPartsPromptContextProvider(
			this.backendClient);

	@Test
	@DisplayName("inyecta el nombre, el vehiculo activo y el resumen del garaje")
	void injectsGarage() {
		given(this.backendClient.get(eq(MotionPartsPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class))).willReturn(context(true));

		Map<String, Object> params = this.provider.context(token("user-1"));

		assertThat(params).containsEntry("nombreCliente", "Juan Perez")
				.containsEntry("vehiculoActivo", "Toyota Hilux 2021 (2.8L, SRX)")
				.containsEntry("vehiculoActivoId", "v-2")
				.containsEntry("garajeResumen", "Toyota Corolla 2020 (1.8L, SE); Toyota Hilux 2021 (2.8L, SRX)");
	}

	@Test
	@DisplayName("sin vehiculo marcado como activo usa el primero del garaje")
	void fallsBackToFirstVehicle() {
		given(this.backendClient.get(eq(MotionPartsPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class))).willReturn(context(false));

		Map<String, Object> params = this.provider.context(token("user-1"));

		assertThat(params).containsEntry("vehiculoActivo", "Toyota Corolla 2020 (1.8L, SE)")
				.containsEntry("vehiculoActivoId", "v-1");
	}

	@Test
	@DisplayName("un turno anonimo no llama al backend y no tiene garaje")
	void anonymousDoesNotCallBackend() {
		Map<String, Object> params = this.provider.context(token(null));

		assertThat(params).containsEntry("vehiculoActivo", "no registrado")
				.containsEntry("vehiculoActivoId", "")
				.containsEntry("garajeResumen", "sin vehiculos registrados");
		verifyNoInteractions(this.backendClient);
	}

	@Test
	@DisplayName("si el backend falla, el turno sigue sin contexto (fallo abierto)")
	void backendFailureFailsOpen() {
		given(this.backendClient.get(eq(MotionPartsPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class))).willThrow(new BackendUnavailableException("me/context",
						new IllegalStateException("timeout")));

		Map<String, Object> params = this.provider.context(token("user-1"));

		assertThat(params).containsEntry("vehiculoActivo", "no registrado")
				.containsEntry("garajeResumen", "sin vehiculos registrados");
		then(this.backendClient).should().get(eq(MotionPartsPromptContextProvider.ME_CONTEXT_PATH), eq(TURN_TOKEN),
				eq(MeContextDto.class));
	}

	@Test
	@DisplayName("sin nombre en el perfil el hueco del prompt queda vacio")
	void emptyDisplayName() {
		MeContextDto context = new MeContextDto(new MeContextDto.Identity("user-1", null, "CLIENTE"),
				new MeContextDto.Consent(false), List.of());

		Map<String, Object> params = this.provider.toPromptParams(context);

		assertThat(params).containsEntry("nombreCliente", "")
				.containsEntry("vehiculoActivo", "no registrado");
	}

	private static MeContextDto context(boolean withActive) {
		MeContextDto.GarageVehicle corolla = new MeContextDto.GarageVehicle("v-1", "Toyota", "Corolla", 2020,
				"1.8L", "Hibrido", "Automatico", "SE", !withActive);
		MeContextDto.GarageVehicle hilux = new MeContextDto.GarageVehicle("v-2", "Toyota", "Hilux", 2021,
				"2.8L", "Diesel", "Manual", "SRX", withActive);
		return new MeContextDto(new MeContextDto.Identity("user-1", "Juan Perez", "CLIENTE"),
				new MeContextDto.Consent(false), List.of(corolla, hilux));
	}

	private static TurnToken token(String userId) {
		return new TurnToken("turn-1", "motionparts", "conv-1", TurnToken.Channel.WEB_LOGGED,
				TurnToken.Agent.CLIENTAS, userId, userId == null ? null : TurnToken.Role.CLIENTE, null,
				Instant.now().plusSeconds(300), TURN_TOKEN);
	}

}
