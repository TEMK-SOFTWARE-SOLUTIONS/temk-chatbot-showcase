package com.temk.chatbot.agent.handoff;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decide cuando hay que pasar la conversacion a una persona (regla R10) y que texto se devuelve.
 *
 * <p>La decision es del <strong>codigo</strong>, no del modelo: se revisa el mensaje de la clienta
 * (normalizado, sin acentos ni mayusculas) y se marca el handoff con un motivo. Cuando hay handoff,
 * <strong>no se llama al modelo</strong> y la respuesta es un texto canonico escrito aqui, de modo
 * que un tema sensible nunca depende de que el modelo obedezca el prompt.
 *
 * <p>El perfil de temas sensibles es configuracion del despliegue (ADR 0027): {@code BEAUTY} para
 * estetica y {@code AUTOMOTIVE} para repuestos. En automocion, la seguridad se deriva solo cuando
 * coinciden una pieza de seguridad y una intencion de consejo; asi “pastillas de freno para mi
 * Hilux” sigue siendo una consulta de catalogo y no un handoff.
 *
 * <p>El sesgo es deliberado: ante una duda de salud o de seguridad se prefiere derivar a una persona
 * antes que dejar que el agente aconseje. Los reclamos y las peticiones explicitas de hablar con
 * alguien tambien se derivan.
 */
public class HandoffPolicy {

	private static final List<String> EXPLICIT_REQUEST = List.of("hablar con una persona", "hablar con un asesor",
			"hablar con una asesora", "hablar con alguien", "hablar con un humano", "hablar con una humana",
			"hablar con el equipo", "pasame con", "comunicame con", "comunicarme con", "comunicar con",
			"quiero hablar con", "atienda una persona", "me atienda una persona", "con un agente humano",
			"con una persona del equipo");

	private static final List<String> HEALTH_TOPIC = List.of("embaraz", "lactan", "alergi", "medicac", "medicament",
			"antibiotic", "contraindicac", "contraindicad", "cirugia", "operacion", "operada", "operatorio", "diabet",
			"hipertens", "epilep", "cancer", "psorias", "dermatitis", "vitilig", "piel sensible",
			"condicion de la piel", "condiciones de la piel", "infeccion", "herida", "herpes", "estoy tomando",
			"tengo una enfermedad", "problema de salud", "reaccion alergica");

	// Frases en primera persona o de reclamo: una pregunta de politica ("politica de devoluciones")
	// no debe derivarse; una solicitud real ("quiero devolver") si.
	private static final List<String> COMPLAINT = List.of("reclam", "queja", "inconform",
			"quiero devolver", "necesito devolver", "deseo devolver", "quiero una devolucion",
			"necesito una devolucion", "solicito una devolucion", "solicitar una devolucion",
			"hacer una devolucion", "devolucion de mi pedido", "devolver mi pedido", "no me han devuelto",
			"quiero el reembolso", "necesito el reembolso", "solicito el reembolso", "solicitar el reembolso",
			"me deben reembolsar", "reembolso de mi pedido", "cobro indebido", "me cobraron de mas",
			"cobraron dos veces", "doble cobro", "mal servicio", "pesim", "no me atendieron",
			"no me devolvieron", "estafa", "fraude", "quiero cancelar el pago");

	/** Piezas o sistemas cuya seguridad no debe aconsejar el modelo. */
	private static final List<String> AUTOMOTIVE_SAFETY_PARTS = List.of("freno", "airbag", "neumatic", "llanta",
			"rueda", "direccion", "suspension", "amortiguador", "cinturon");

	/** Intenciones que convierten una pieza de seguridad en una consulta de consejo tecnico. */
	private static final List<String> AUTOMOTIVE_SAFETY_INTENTS = List.of("es seguro", "es segura", "son seguros",
			"son seguras", "es peligroso", "es peligrosa", "son peligrosos", "son peligrosas", "puedo conducir",
			"puedo manejar", "puedo andar", "corro riesgo", "riesgo de accidente", "me va a fallar", "se me van",
			"fallan", "fallaron");

	private final List<String> explicitRequest;

	private final List<String> healthTopic;

	private final List<String> complaints;

	private final List<String> safetyParts;

	private final List<String> safetyIntents;

	private final List<String> extraSafetyTopics;

	private final boolean automotive;

	/** Politica por defecto: perfil {@code BEAUTY} con las listas originales del piloto. */
	public HandoffPolicy() {
		this(HandoffProperties.defaults());
	}

	/**
	 * @param properties configuracion del despliegue (ADR 0027)
	 */
	public HandoffPolicy(HandoffProperties properties) {
		HandoffProperties effective = properties == null ? HandoffProperties.defaults() : properties;
		this.automotive = effective.profile() == HandoffProperties.Profile.AUTOMOTIVE;
		this.explicitRequest = merge(EXPLICIT_REQUEST, effective.extraExplicitRequestTopics());
		this.healthTopic = HEALTH_TOPIC;
		this.complaints = merge(COMPLAINT, effective.extraComplaintTopics());
		this.safetyParts = automotive ? AUTOMOTIVE_SAFETY_PARTS : List.of();
		this.safetyIntents = automotive ? AUTOMOTIVE_SAFETY_INTENTS : List.of();
		this.extraSafetyTopics = normalizeAll(effective.extraSafetyTopics());
	}

	/**
	 * Evalua el mensaje de la clienta.
	 *
	 * @param userMessage mensaje recibido (puede ser {@code null})
	 * @return decision de handoff; {@code reason} es {@code null} cuando no hay que derivar
	 */
	public Decision evaluate(String userMessage) {
		if (userMessage == null || userMessage.isBlank()) {
			return new Decision(false, null);
		}
		String normalized = normalize(userMessage);
		if (matchesAny(normalized, this.explicitRequest)) {
			return new Decision(true, Reason.EXPLICIT_REQUEST);
		}
		if (this.automotive && isSafetyAdvice(normalized)) {
			return new Decision(true, Reason.SAFETY_TOPIC);
		}
		if (isSensitiveSkin(normalized) || matchesAny(normalized, this.healthTopic)) {
			return new Decision(true, Reason.HEALTH_TOPIC);
		}
		if (matchesAny(normalized, this.complaints)) {
			return new Decision(true, Reason.COMPLAINT);
		}
		return new Decision(false, null);
	}

	/**
	 * Texto canonico de la respuesta cuando hay handoff (regla R10).
	 *
	 * <p>Lo escribe el codigo, no el modelo: para temas de salud, seguridad, reclamos o peticiones
	 * explicitas de hablar con una persona, la clienta recibe este texto (nunca consejo generado por
	 * el LLM).
	 *
	 * @param reason motivo del handoff (no {@code null})
	 * @return respuesta canonica para la clienta
	 */
	public String canonicalReply(Reason reason) {
		return switch (reason) {
			case HEALTH_TOPIC -> "Sobre temas de salud te atiende mejor una persona especializada del equipo. "
					+ "Te paso con alguien para que te oriente.";
			case SAFETY_TOPIC -> "Sobre seguridad de frenos, airbags, neumaticos o direccion no puedo darte una "
					+ "recomendacion tecnica. Te paso con un asesor especializado para que te oriente.";
			case COMPLAINT -> "Lamento lo sucedido. Para revisar tu caso te paso con una persona del equipo.";
			case EXPLICIT_REQUEST -> "Claro, te paso con una persona del equipo para que te atienda.";
		};
	}

	private boolean isSafetyAdvice(String normalized) {
		if (matchesAny(normalized, this.extraSafetyTopics)) {
			return true;
		}
		return matchesAny(normalized, this.safetyParts) && matchesAny(normalized, this.safetyIntents);
	}

	/**
	 * Detecta la piel sensible aunque las palabras no esten juntas.
	 *
	 * <p>La lista de salud contiene la frase literal {@code "piel sensible"}, pero una clienta puede
	 * escribir "mi piel ya que es sensible" o "tengo sensibilidad en la piel" (caso real del E2E de
	 * WhatsApp). Se exige {@code piel} <strong>y</strong> una senal de sensibilidad para no derivar
	 * consultas cosmeticas normales como "facial para piel grasa".
	 */
	private static boolean isSensitiveSkin(String normalized) {
		return normalized.contains("piel") && (normalized.contains("sensible") || normalized.contains("sensibilidad")
				|| normalized.contains("irrit") || normalized.contains("reactiv") || normalized.contains("atopic"));
	}

	private static List<String> merge(List<String> defaults, List<String> extras) {
		List<String> merged = new ArrayList<>(defaults);
		normalizeAll(extras).forEach(merged::add);
		return List.copyOf(merged);
	}

	private static List<String> normalizeAll(List<String> values) {
		if (values == null || values.isEmpty()) {
			return List.of();
		}
		return values.stream()
				.filter(value -> value != null && !value.isBlank())
				.map(HandoffPolicy::normalize)
				.toList();
	}

	private static boolean matchesAny(String normalized, List<String> patterns) {
		return patterns.stream().anyMatch(normalized::contains);
	}

	private static String normalize(String text) {
		return Normalizer.normalize(text, Normalizer.Form.NFD)
				.replaceAll("\\p{M}", "")
				.toLowerCase(Locale.forLanguageTag("es-CO"));
	}

	/**
	 * Decision de handoff.
	 *
	 * @param requested si hay que pasar la conversacion a una persona
	 * @param reason motivo, si se pidio handoff
	 */
	public record Decision(boolean requested, Reason reason) {
	}

	/** Motivo del handoff. */
	public enum Reason {

		/** Tema de salud: alergias, embarazo, medicacion, piel, reacciones o contraindicaciones. */
		HEALTH_TOPIC,

		/** Consejo tecnico de seguridad automotriz (frenos, airbags, neumaticos, direccion). */
		SAFETY_TOPIC,

		/** Reclamo, cobro disputado o devolucion. */
		COMPLAINT,

		/** La persona pidio hablar con alguien del equipo. */
		EXPLICIT_REQUEST

	}

}
