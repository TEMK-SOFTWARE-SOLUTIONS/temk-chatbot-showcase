package com.temk.chatbot.agent.context;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.backend.BackendException;
import com.temk.chatbot.backend.dto.motionparts.MeContextDto;
import com.temk.chatbot.security.TurnToken;

/**
 * Contexto de MotionParts: pide el garaje a {@code GET /api/internal/v1/me/context} y lo resume para
 * el prompt (ADR 0025).
 *
 * <p>Reglas:
 * <ul>
 *   <li>solo se llama cuando el turno tiene {@code userId}; un turno anonimo no tiene garaje;
 *   <li>el backend es el dueno de la identidad y del garaje: aqui no se guarda nada;
 *   <li>si el backend falla, el turno sigue sin contexto (fallo abierto) y se registra solo el
 *       estado, nunca el nombre ni los datos del vehiculo (R8).
 * </ul>
 */
public class MotionPartsPromptContextProvider implements PromptContextProvider {

	private static final Logger log = LoggerFactory.getLogger(MotionPartsPromptContextProvider.class);

	static final String ME_CONTEXT_PATH = "/api/internal/v1/me/context";

	private final BackendClient backendClient;

	public MotionPartsPromptContextProvider(BackendClient backendClient) {
		this.backendClient = backendClient;
	}

	@Override
	public Map<String, Object> context(TurnToken turnToken) {
		if (turnToken == null || turnToken.isAnonymous()) {
			return empty();
		}
		try {
			MeContextDto context = this.backendClient.get(ME_CONTEXT_PATH, turnToken.rawToken(), MeContextDto.class);
			return toPromptParams(context);
		}
		catch (BackendException ex) {
			log.warn("contexto de MotionParts no disponible: status={}", ex.status().orElse(0));
			return empty();
		}
		catch (RuntimeException ex) {
			log.warn("contexto de MotionParts fallo: {}", ex.getClass().getSimpleName());
			return empty();
		}
	}

	Map<String, Object> toPromptParams(MeContextDto context) {
		Map<String, Object> params = new LinkedHashMap<>();
		if (context == null) {
			return empty();
		}
		List<MeContextDto.GarageVehicle> vehicles = context.vehicles() == null ? List.of() : context.vehicles();
		MeContextDto.GarageVehicle active = vehicles.stream()
				.filter(vehicle -> Boolean.TRUE.equals(vehicle.active()))
				.findFirst()
				.orElse(vehicles.isEmpty() ? null : vehicles.get(0));

		String displayName = context.identity() == null ? null : context.identity().displayName();
		params.put("nombreCliente", displayName == null ? "" : displayName);
		params.put("vehiculoActivo", active == null ? "no registrado" : describe(active));
		params.put("vehiculoActivoId", active == null ? "" : active.id());
		params.put("garajeResumen", vehicles.isEmpty() ? "sin vehiculos registrados"
				: vehicles.stream().map(this::describe).collect(Collectors.joining("; ")));
		return params;
	}

	private String describe(MeContextDto.GarageVehicle vehicle) {
		StringBuilder text = new StringBuilder();
		text.append(vehicle.brand() == null ? "" : vehicle.brand()).append(' ')
				.append(vehicle.model() == null ? "" : vehicle.model());
		if (vehicle.year() != null) {
			text.append(' ').append(vehicle.year());
		}
		List<String> details = new java.util.ArrayList<>();
		if (StringUtils.hasText(vehicle.engine())) {
			details.add(vehicle.engine());
		}
		if (StringUtils.hasText(vehicle.version())) {
			details.add(vehicle.version());
		}
		if (!details.isEmpty()) {
			text.append(" (").append(String.join(", ", details)).append(')');
		}
		return text.toString().trim();
	}

	private static Map<String, Object> empty() {
		return Map.of("nombreCliente", "", "vehiculoActivo", "no registrado", "vehiculoActivoId", "",
				"garajeResumen", "sin vehiculos registrados");
	}

}
