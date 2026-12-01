package com.temk.chatbot.agent.context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.backend.BackendException;
import com.temk.chatbot.backend.dto.kamerinos.MeContextDto;
import com.temk.chatbot.security.TurnToken;

/**
 * Contexto de Kamerinos: pide a {@code GET /api/internal/v1/me/context} la identidad, el
 * consentimiento y (solo con consentimiento) el resumen de la ficha estetica (ADR 0025).
 *
 * <p>Reglas:
 * <ul>
 *   <li>solo se llama cuando el turno tiene {@code userId}: un turno anonimo no tiene contexto;
 *   <li>el backend decide que se puede leer; aqui no se guarda nada ni se completa con suposiciones;
 *   <li>sin consentimiento el backend omite {@code aesthetic} y el prompt recibe el contexto vacio, de
 *       modo que el modelo no inventa historial ni condiciones de piel;
 *   <li>si el backend falla, el turno sigue sin contexto (fallo abierto) y solo se registra el estado,
 *       nunca el nombre ni la ficha (R8).
 * </ul>
 */
public class CustomerPromptContextProvider implements PromptContextProvider {

	private static final Logger log = LoggerFactory.getLogger(CustomerPromptContextProvider.class);

	static final String ME_CONTEXT_PATH = "/api/internal/v1/me/context";

	private static final String NO_AESTHETIC_CONTEXT = "sin ficha estetica autorizada";

	private final BackendClient backendClient;

	public CustomerPromptContextProvider(BackendClient backendClient) {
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
			log.warn("contexto de Kamerinos no disponible: status={}", ex.status().orElse(0));
			return empty();
		}
		catch (RuntimeException ex) {
			log.warn("contexto de Kamerinos fallo: {}", ex.getClass().getSimpleName());
			return empty();
		}
	}

	Map<String, Object> toPromptParams(MeContextDto context) {
		if (context == null) {
			return empty();
		}
		String displayName = context.identity() == null ? null : context.identity().displayName();
		boolean consented = context.consent() != null && context.consent().sensitiveData();
		Map<String, Object> params = new LinkedHashMap<>();
		params.put("nombreCliente", displayName == null ? "" : displayName);
		params.put("consentimientoDatosSensibles", consented ? "otorgado" : "no otorgado");
		params.put("contextoEstetico", consented ? describe(context.aesthetic()) : NO_AESTHETIC_CONTEXT);
		return params;
	}

	/**
	 * Resume en una linea lo que la clienta ya conto al salon. Omite las partes vacias para que el
	 * prompt no reciba frases sin contenido.
	 */
	private String describe(MeContextDto.Aesthetic aesthetic) {
		if (aesthetic == null) {
			return NO_AESTHETIC_CONTEXT;
		}
		List<String> parts = new ArrayList<>();
		List<String> services = recentServiceLabels(aesthetic.recentServices());
		if (!services.isEmpty()) {
			parts.add("ultimos servicios: " + String.join(", ", services));
		}
		List<String> skinFlags = cleanLabels(aesthetic.skinFlags());
		if (!skinFlags.isEmpty()) {
			parts.add("piel: " + String.join(", ", skinFlags));
		}
		if (StringUtils.hasText(aesthetic.notesSummary())) {
			parts.add("resumen aprobado: " + aesthetic.notesSummary().trim());
		}
		return parts.isEmpty() ? NO_AESTHETIC_CONTEXT : String.join("; ", parts);
	}

	private List<String> recentServiceLabels(List<MeContextDto.RecentService> recentServices) {
		if (recentServices == null) {
			return List.of();
		}
		return recentServices.stream()
				.filter(service -> service != null && StringUtils.hasText(service.service()))
				.map(service -> StringUtils.hasText(service.date())
						? service.service().trim() + " (" + service.date().trim() + ")"
						: service.service().trim())
				.toList();
	}

	private List<String> cleanLabels(List<String> labels) {
		if (labels == null) {
			return List.of();
		}
		return labels.stream().filter(StringUtils::hasText).map(String::trim).toList();
	}

	private static Map<String, Object> empty() {
		return Map.of("nombreCliente", "", "consentimientoDatosSensibles", "no otorgado", "contextoEstetico",
				NO_AESTHETIC_CONTEXT);
	}

}
