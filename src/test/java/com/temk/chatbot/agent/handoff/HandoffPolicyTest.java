package com.temk.chatbot.agent.handoff;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Politica de handoff (T1.7): temas de salud, reclamos y peticiones explicitas se derivan; las
 * preguntas normales de catalogo y agenda no.
 */
class HandoffPolicyTest {

	private final HandoffPolicy policy = new HandoffPolicy();

	@ParameterizedTest(name = "tema de salud: {0}")
	@ValueSource(strings = { "Estoy embarazada, puedo hacerme el masaje?", "Soy alérgica a la penicilina y quiero un facial",
			"Estoy tomando medicamentos para la presión", "Tengo psoriasis, me pueden atender?",
			"Me operaron hace poco, hay contraindicaciones?", "Tengo la piel sensible, que me recomiendan?",
			"Me gustaría saber si hay problema con mi piel ya que es sensible",
			"Tengo sensibilidad en la piel, puedo hacerme el facial?",
			"Mi piel es reactiva y me preocupa el tratamiento" })
	@DisplayName("deriva los temas de salud a una profesional")
	void handsOffHealthTopics(String message) {
		HandoffPolicy.Decision decision = this.policy.evaluate(message);

		assertThat(decision.requested()).isTrue();
		assertThat(decision.reason()).isEqualTo(HandoffPolicy.Reason.HEALTH_TOPIC);
	}

	@ParameterizedTest(name = "reclamo: {0}")
	@ValueSource(strings = { "Quiero poner un reclamo por el servicio de ayer", "Me cobraron dos veces la cita",
			"Necesito una devolución del abono", "Quiero devolver un producto", "La atención fue pésima" })
	@DisplayName("deriva los reclamos y cobros disputados")
	void handsOffComplaints(String message) {
		HandoffPolicy.Decision decision = this.policy.evaluate(message);

		assertThat(decision.requested()).isTrue();
		assertThat(decision.reason()).isEqualTo(HandoffPolicy.Reason.COMPLAINT);
	}

	@ParameterizedTest(name = "politica: {0}")
	@ValueSource(strings = { "¿Cuál es la política de devoluciones y garantía?",
			"¿Qué condiciones tiene el retracto?", "¿Cómo funciona una devolución?",
			"¿Cuál es el plazo de garantía?" })
	@DisplayName("no deriva preguntas de politica; esas las responde el conocimiento")
	void doesNotHandOffPolicyQuestions(String message) {
		HandoffPolicy.Decision decision = this.policy.evaluate(message);

		assertThat(decision.requested()).isFalse();
	}

	@ParameterizedTest(name = "peticion explicita: {0}")
	@ValueSource(strings = { "Quiero hablar con una asesora", "Me pueden comunicar con una persona?",
			"Prefiero hablar con alguien del equipo" })
	@DisplayName("deriva cuando la persona pide hablar con alguien")
	void handsOffExplicitRequests(String message) {
		HandoffPolicy.Decision decision = this.policy.evaluate(message);

		assertThat(decision.requested()).isTrue();
		assertThat(decision.reason()).isEqualTo(HandoffPolicy.Reason.EXPLICIT_REQUEST);
	}

	@Test
	@DisplayName("la peticion explicita tiene prioridad sobre el tema de salud")
	void explicitRequestWins() {
		HandoffPolicy.Decision decision = this.policy
				.evaluate("Soy alérgica y además quiero hablar con una persona del centro");

		assertThat(decision.reason()).isEqualTo(HandoffPolicy.Reason.EXPLICIT_REQUEST);
	}

	@ParameterizedTest(name = "sin handoff: {0}")
	@MethodSource("normalMessages")
	@DisplayName("no deriva las preguntas normales de catalogo y agenda")
	void doesNotHandOffNormalMessages(String message) {
		HandoffPolicy.Decision decision = this.policy.evaluate(message);

		assertThat(decision.requested()).isFalse();
		assertThat(decision.reason()).isNull();
	}

	@Test
	@DisplayName("sin mensaje no deriva")
	void doesNotHandOffEmptyMessages() {
		assertThat(this.policy.evaluate(null).requested()).isFalse();
		assertThat(this.policy.evaluate("   ").requested()).isFalse();
	}

	@Test
	@DisplayName("el texto canonico existe y es distinto por motivo")
	void canonicalRepliesArePresentAndDistinct() {
		assertThat(this.policy.canonicalReply(HandoffPolicy.Reason.HEALTH_TOPIC)).isNotBlank();
		assertThat(this.policy.canonicalReply(HandoffPolicy.Reason.SAFETY_TOPIC)).isNotBlank();
		assertThat(this.policy.canonicalReply(HandoffPolicy.Reason.COMPLAINT)).isNotBlank();
		assertThat(this.policy.canonicalReply(HandoffPolicy.Reason.EXPLICIT_REQUEST)).isNotBlank();
		assertThat(this.policy.canonicalReply(HandoffPolicy.Reason.HEALTH_TOPIC))
				.isNotEqualTo(this.policy.canonicalReply(HandoffPolicy.Reason.COMPLAINT));
		assertThat(this.policy.canonicalReply(HandoffPolicy.Reason.SAFETY_TOPIC))
				.isNotEqualTo(this.policy.canonicalReply(HandoffPolicy.Reason.HEALTH_TOPIC));
	}

	@ParameterizedTest(name = "seguridad automotriz: {0}")
	@ValueSource(strings = { "Son seguros los frenos de esta marca?",
			"Puedo conducir con el amortiguador dañado?",
			"Es peligroso andar con la llanta asi?",
			"Me va a fallar la dirección si sigo manejando?",
			"Corro riesgo de accidente con ese airbag?" })
	@DisplayName("en el perfil AUTOMOTIVE deriva el consejo tecnico de seguridad")
	void handsOffAutomotiveSafetyAdvice(String message) {
		HandoffPolicy automotive = automotive();

		HandoffPolicy.Decision decision = automotive.evaluate(message);

		assertThat(decision.requested()).isTrue();
		assertThat(decision.reason()).isEqualTo(HandoffPolicy.Reason.SAFETY_TOPIC);
		assertThat(automotive.canonicalReply(decision.reason())).doesNotContain("pastilla", "comprar");
	}

	@ParameterizedTest(name = "consulta de producto: {0}")
	@ValueSource(strings = { "Tienen pastillas de freno para un Corolla 2020?",
			"Cuanto cuestan las pastillas de freno?",
			"Me recomiendas pastillas de freno para mi Hilux?",
			"Que llantas tienen para una Hilux 2021?",
			"Como instalo el amortiguador?" })
	@DisplayName("en el perfil AUTOMOTIVE las consultas de producto NO se derivan")
	void doesNotHandOffAutomotiveProductQueries(String message) {
		HandoffPolicy.Decision decision = automotive().evaluate(message);

		assertThat(decision.requested()).isFalse();
		assertThat(decision.reason()).isNull();
	}

	@Test
	@DisplayName("el perfil BEAUTY no deriva por seguridad automotriz")
	void beautyProfileDoesNotHandOffAutomotiveSafety() {
		HandoffPolicy.Decision decision = this.policy.evaluate("Son seguros los frenos de esta marca?");

		assertThat(decision.requested()).isFalse();
	}

	@Test
	@DisplayName("las frases extra de seguridad derivan aunque no coincidan con el guardrail")
	void extraSafetyTopicsHandOff() {
		HandoffPolicy automotive = new HandoffPolicy(new HandoffProperties(
				HandoffProperties.Profile.AUTOMOTIVE, List.of("se calienta el motor"), List.of(), List.of()));

		assertThat(automotive.evaluate("Se calienta el motor y no se si seguir").reason())
				.isEqualTo(HandoffPolicy.Reason.SAFETY_TOPIC);
	}

	private static HandoffPolicy automotive() {
		return new HandoffPolicy(new HandoffProperties(
				HandoffProperties.Profile.AUTOMOTIVE, List.of(), List.of(), List.of()));
	}

	static Stream<String> normalMessages() {
		return Stream.of("Cuánto cuesta el masaje relajante?", "Qué servicios tienen para el cabello?",
				"Tienen disponibilidad el jueves en la tarde?", "Dónde quedan y hasta qué hora atienden?",
				"Me gustaría agendar una cita", "Quiero un facial para piel grasa",
				"Tienen tratamientos para piel mixta?");
	}
}
