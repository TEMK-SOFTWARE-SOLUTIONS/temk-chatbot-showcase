package com.temk.chatbot.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.temk.chatbot.agent.customer.CustomerAgent;
import com.temk.chatbot.agent.handoff.HandoffConfig;
import com.temk.chatbot.backend.BackendUnavailableException;
import com.temk.chatbot.backend.TestBackendExceptions;
import com.temk.chatbot.config.LlmClientConfig;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.knowledge.KnowledgeSourceCollector;
import com.temk.chatbot.security.SecurityConfig;
import com.temk.chatbot.security.ServiceKeyVerifier;
import com.temk.chatbot.security.TestTurnTokens;
import com.temk.chatbot.security.TurnToken;
import com.temk.chatbot.tenant.TenantCouplingCheck;
import com.temk.chatbot.usage.CostLimitExceededException;
import com.temk.chatbot.usage.CostLimitExceededException.Measure;
import com.temk.chatbot.usage.CostLimitExceededException.Scope;
import com.temk.chatbot.usage.OriginHasher;
import com.temk.chatbot.usage.TurnCostGuard;
import com.temk.chatbot.usage.TurnLogService;

/**
 * Contrato de {@code POST /api/v1/chat} (T1.4): validacion del cuerpo, contraste con el turn token,
 * enrutado al agente, mapeo de la respuesta y errores con {@code ProblemDetail}.
 *
 * <p>El agente se sustituye por un doble (R14): no hay llamada a un LLM real ni al backend.
 */
@WebMvcTest(ChatController.class)
@Import({ SecurityConfig.class, HandoffConfig.class, LlmClientConfig.class, TenantPropertiesConfig.class,
		SliceBeansConfig.class })
@ExtendWith(OutputCaptureExtension.class)
class ChatControllerTest {

	private static final String SERVICE_KEY = "test-service-key";

	private static final String KID = "kid-current";

	/** Sal del hash de origen en el test: el valor esperado se calcula con ella. */
	static final String ORIGIN_SALT = "test-origin-salt";

	private static final String CLIENT_IP = "203.0.113.7";

	private static final UUID TURN_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");

	private static final KeyPair SIGNING_KEY = TestTurnTokens.generateKeyPair();

	@DynamicPropertySource
	static void securityProperties(DynamicPropertyRegistry registry) {
		registry.add("chatbot.chat-api.service-key", () -> SERVICE_KEY);
		registry.add("chatbot.turn-token.keys[0].kid", () -> KID);
		registry.add("chatbot.turn-token.keys[0].public-key", () -> TestTurnTokens.base64Pem(SIGNING_KEY.getPublic()));
		registry.add("chatbot.llm.turn-deadline", () -> "200ms");
	}

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private CustomerAgent customerAgent;

	@MockitoBean
	private TurnLogService turnLogService;

	@MockitoBean
	private TurnCostGuard turnCostGuard;

	@Test
	@DisplayName("responde el turno del agente con reply, handoff y uso de tokens")
	void returnsAgentReply() throws Exception {
		given(this.customerAgent.reply(any(TurnToken.class), any(String.class), any(), any()))
				.willReturn(new CustomerAgent.CustomerReply("El masaje relajante cuesta $ 120.000.",
						"customer-agent.v2", "deepseek-flash", 1200, 80));

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Cuanto cuesta un masaje?")))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.turnId").value(TURN_ID.toString()))
				.andExpect(jsonPath("$.reply.text").value("El masaje relajante cuesta $ 120.000."))
				.andExpect(jsonPath("$.reply.links").isEmpty())
				.andExpect(jsonPath("$.handoff.requested").value(false))
				.andExpect(jsonPath("$.usage.model").value("deepseek-flash"))
				.andExpect(jsonPath("$.usage.tokensIn").value(1200))
				.andExpect(jsonPath("$.usage.tokensOut").value(80))
				.andExpect(jsonPath("$.sources").isEmpty());

		then(this.customerAgent).should().reply(any(TurnToken.class), eq("Cuanto cuesta un masaje?"), any(),
				argThat(context -> context.containsKey(KnowledgeSourceCollector.TOOL_CONTEXT_KEY)));

		ArgumentCaptor<TurnLogService.TurnLog> turnLog = ArgumentCaptor.forClass(TurnLogService.TurnLog.class);
		then(this.turnLogService).should().record(turnLog.capture());
		assertThat(turnLog.getValue().turnId()).isEqualTo(TURN_ID);
		assertThat(turnLog.getValue().tenantId()).isEqualTo("kamerinos");
		assertThat(turnLog.getValue().conversationId()).isEqualTo("conv-1");
		assertThat(turnLog.getValue().channel()).isEqualTo("WEB_WIDGET");
		assertThat(turnLog.getValue().agent()).isEqualTo("CLIENTAS");
		assertThat(turnLog.getValue().promptVersion()).isEqualTo("customer-agent.v2");
		assertThat(turnLog.getValue().model()).isEqualTo("deepseek-flash");
		assertThat(turnLog.getValue().tokensIn()).isEqualTo(1200);
		assertThat(turnLog.getValue().tokensOut()).isEqualTo(80);
		assertThat(turnLog.getValue().latencyMs()).isGreaterThanOrEqualTo(0);
		assertThat(turnLog.getValue().status()).isEqualTo(TurnLogService.Status.OK);

		// ADR 0010: el tope de coste se consulta antes de llamar al modelo.
		then(this.turnCostGuard).should().check("kamerinos", "conv-1", null);
		// ADR 0020: sin usuario ni IP (claim pendiente del backend) el turno se registra sin origen.
		assertThat(turnLog.getValue().originHash()).isNull();
	}

	@Test
	@DisplayName("el origen del turno se hashea y es la clave del tope por origen, nunca la IP en claro (ADR 0020)")
	void hashesTheTurnOrigin() throws Exception {
		given(this.customerAgent.reply(any(TurnToken.class), any(String.class), any(), any()))
				.willReturn(new CustomerAgent.CustomerReply("Hola", "customer-agent.v2", "deepseek-flash", 10, 5));
		Map<String, Object> claims = claims("CLIENTAS", "kamerinos");
		claims.put("clientIp", CLIENT_IP);

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Hola")))
				.andExpect(status().isOk());

		// El tope por origen y la fila del turno reciben el HMAC, no la IP.
		String expected = new OriginHasher(ORIGIN_SALT).hash("ip:" + CLIENT_IP);
		then(this.turnCostGuard).should().check("kamerinos", "conv-1", expected);
		assertThat(capturedTurnLog().originHash()).isEqualTo(expected).doesNotContain(CLIENT_IP);
	}

	@Test
	@DisplayName("rechaza un cuerpo que no coincide con el turn token")
	void rejectsContextMismatch(CapturedOutput output) throws Exception {
		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("otro-tenant", "CLIENTAS", "Hola")))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.status").value(400))
				// El texto que ve la clienta es publico; el motivo tecnico (que campo no cuadro) queda en el log.
				.andExpect(jsonPath("$.detail")
						.value("No pudimos identificar tu conversacion; recarga la pagina e intenta de nuevo"))
				.andExpect(jsonPath("$.code").value("TURN_CONTEXT_MISMATCH"))
				.andExpect(jsonPath("$.detail").value(not(containsString("tenantId"))));

		// El diagnostico no se pierde: el motivo tecnico (que campo no cuadro) queda en el log.
		assertThat(output.toString()).contains("Turno con contexto invalido").contains("tenantId");

		then(this.customerAgent).shouldHaveNoInteractions();
		then(this.turnLogService).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("rechaza un tenant del turn token que no esta en la lista permitida")
	void rejectsUnknownTenant() throws Exception {
		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "otro-tenant")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("otro-tenant", "CLIENTAS", "Que servicios tienen?")))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.title").value("Peticion no permitida"))
				.andExpect(jsonPath("$.code").value("TENANT_NOT_ALLOWED"));

		then(this.customerAgent).shouldHaveNoInteractions();
		then(this.turnLogService).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("rechaza un agente del cuerpo distinto al del turn token")
	void rejectsAgentMismatch() throws Exception {
		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "ADMIN", "Hola")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("TURN_CONTEXT_MISMATCH"))
				.andExpect(jsonPath("$.detail")
						.value("No pudimos identificar tu conversacion; recarga la pagina e intenta de nuevo"));

		then(this.customerAgent).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("el agente ADMIN responde 501 en la Fase 1")
	void rejectsAgentNotImplemented() throws Exception {
		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("ADMIN", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "ADMIN", "Cuanto vendimos hoy?")))
				.andExpect(status().isNotImplemented())
				.andExpect(jsonPath("$.title").value("No implementado"))
				.andExpect(jsonPath("$.code").value("AGENT_NOT_IMPLEMENTED"));

		then(this.customerAgent).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("rechaza un mensaje vacio con el detalle del campo")
	void rejectsBlankMessage() throws Exception {
		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_BODY"))
				.andExpect(jsonPath("$.errors[0]", containsString("message.text")));

		then(this.customerAgent).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("rechaza una identidad del cuerpo que el token no respalda")
	void rejectsIdentityMismatch() throws Exception {
		String body = """
				{"turnId": "%s", "tenantId": "kamerinos", "conversationId": "conv-1", "channel": "WEB_WIDGET",
				 "agent": "CLIENTAS", "identity": {"kind": "USER", "userId": "user-7", "role": "CLIENTE"},
				 "message": {"text": "Muestrame mis citas"}, "locale": "es-CO",
				 "timezone": "America/Bogota", "now": "2026-10-01T10:00:00-05:00"}
				""".formatted(TURN_ID);

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("TURN_CONTEXT_MISMATCH"))
				.andExpect(jsonPath("$.detail").value(not(containsString("identidad"))));

		then(this.customerAgent).shouldHaveNoInteractions();
	}

	@ParameterizedTest(name = "handoff en codigo sin llamar al modelo: {1}")
	@MethodSource("sensitiveTopics")
	@DisplayName("los temas sensibles se responden en codigo, sin llamar al modelo")
	void handsOffSensitiveTopicsWithoutCallingModel(String message, String reason, String expectedText) throws Exception {
		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", message)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.reply.text").value(containsString(expectedText)))
				.andExpect(jsonPath("$.handoff.requested").value(true))
				.andExpect(jsonPath("$.handoff.reason").value(reason));

		then(this.customerAgent).shouldHaveNoInteractions();
	}

	static Stream<Arguments> sensitiveTopics() {
		return Stream.of(
				Arguments.of("Estoy embarazada, puedo hacerme el masaje?", "HEALTH_TOPIC", "persona especializada del equipo"),
				Arguments.of("Quiero poner un reclamo por el servicio de ayer", "COMPLAINT", "Lamento lo sucedido"),
				Arguments.of("Quiero hablar con una asesora", "EXPLICIT_REQUEST", "persona del equipo"));
	}

	@Test
	@DisplayName("un turno por encima del tope de coste responde 429 y no llama al modelo (ADR 0010)")
	void rejectsTurnsOverTheCostLimit() throws Exception {
		willThrow(new CostLimitExceededException(Scope.CONVERSATION, Measure.TURNS, 30, 30, Duration.ofHours(1)))
				.given(this.turnCostGuard)
				.check("kamerinos", "conv-1", null);

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Que servicios tienen?")))
				.andExpect(status().isTooManyRequests())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.title").value("Limite de uso alcanzado"))
				.andExpect(jsonPath("$.code").value("COST_LIMIT"))
				.andExpect(jsonPath("$.scope").value("conversation"))
				.andExpect(jsonPath("$.measure").value("turns"))
				.andExpect(jsonPath("$.measured").value(30))
				.andExpect(jsonPath("$.limit").value(30))
				.andExpect(jsonPath("$.window").value("PT1H"));

		then(this.customerAgent).shouldHaveNoInteractions();
		// El turno rechazado no se registra: si se registrara, cada rechazo alimentaria su propio tope y
		// un abuso llenaria la tabla.
		then(this.turnLogService).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("un backend caido se traduce a 502 con ProblemDetail y deja fila ERROR (ADR 0015)")
	void mapsBackendFailureToBadGateway() throws Exception {
		willThrow(new BackendUnavailableException("/api/internal/v1/services", new IOException("sin conexion")))
				.given(this.customerAgent)
				.reply(any(TurnToken.class), any(String.class), any(), any());

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Que servicios tienen?")))
				.andExpect(status().isBadGateway())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.title").value("Sistema de agenda no disponible"))
				.andExpect(jsonPath("$.code").value("BACKEND_UNAVAILABLE"));

		// H-05/ADR 0015: el modelo ya se llamo, asi que el turno gasto presupuesto y tiene que dejar
		// fila con su codigo de error; si no, el tope de coste mediria menos de lo que cree.
		TurnLogService.TurnLog row = capturedTurnLog();
		assertThat(row.status()).isEqualTo(TurnLogService.Status.ERROR);
		assertThat(row.errorCode()).isEqualTo("BACKEND_UNAVAILABLE");
		assertThat(row.handoffReason()).isNull();
		assertThat(row.tokensIn()).isZero();
		assertThat(row.tokensOut()).isZero();
		assertThat(row.model()).isNull();
	}

	@Test
	@DisplayName("un backend que responde con error deja fila ERROR con el codigo BACKEND_ERROR (ADR 0015)")
	void recordsBackendErrorCode() throws Exception {
		willThrow(TestBackendExceptions.errorResponse()).given(this.customerAgent)
				.reply(any(TurnToken.class), any(String.class), any(), any());

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Que servicios tienen?")))
				.andExpect(status().isBadGateway());

		assertThat(capturedTurnLog().errorCode()).isEqualTo("BACKEND_ERROR");
	}

	@Test
	@DisplayName("un fallo del camino del modelo deja fila ERROR con el codigo MODEL_ERROR (ADR 0015)")
	void recordsModelErrorCode() throws Exception {
		willThrow(new IllegalStateException("el proveedor fallo tras los reintentos")).given(this.customerAgent)
				.reply(any(TurnToken.class), any(String.class), any(), any());

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Que servicios tienen?")))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.code").value("UNEXPECTED"));

		TurnLogService.TurnLog row = capturedTurnLog();
		assertThat(row.status()).isEqualTo(TurnLogService.Status.ERROR);
		assertThat(row.errorCode()).isEqualTo("MODEL_ERROR");
	}

	@Test
	@DisplayName("un modelo que no responde a tiempo se traduce a 504 con ProblemDetail y turnId (ADR 0014)")
	void mapsModelTimeoutToGatewayTimeout() throws Exception {
		given(this.customerAgent.reply(any(TurnToken.class), any(String.class), any(), any()))
				.willAnswer(invocation -> {
					Thread.sleep(1000);
					return new CustomerAgent.CustomerReply("tarde", "customer-agent.v1", "deepseek-flash", 1, 1);
				});

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Que servicios tienen?")))
				.andExpect(status().isGatewayTimeout())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.title").value("Modelo no disponible"))
				.andExpect(jsonPath("$.code").value("MODEL_TIMEOUT"))
				.andExpect(jsonPath("$.turnId").value(TURN_ID.toString()));

		// A-08/ADR 0014: el turno cortado por el deadline deja fila, con estado DEADLINE.
		TurnLogService.TurnLog row = capturedTurnLog();
		assertThat(row.turnId()).isEqualTo(TURN_ID);
		assertThat(row.status()).isEqualTo(TurnLogService.Status.DEADLINE);
		assertThat(row.tokensIn()).isZero();
		assertThat(row.tokensOut()).isZero();
		assertThat(row.model()).isNull();
	}

	@Test
	@DisplayName("al expirar el deadline se cancela la llamada en vuelo al modelo")
	void cancelsTheInFlightCallOnTimeout() throws Exception {
		AtomicBoolean interrupted = new AtomicBoolean(false);
		given(this.customerAgent.reply(any(TurnToken.class), any(String.class), any(), any())).willAnswer(invocation -> {
			try {
				Thread.sleep(2000);
			}
			catch (InterruptedException ex) {
				interrupted.set(true);
				Thread.currentThread().interrupt();
			}
			return new CustomerAgent.CustomerReply("tarde", "customer-agent.v1", "deepseek-flash", 1, 1);
		});

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Que servicios tienen?")))
				.andExpect(status().isGatewayTimeout());

		for (int i = 0; i < 50 && !interrupted.get(); i++) {
			Thread.sleep(20);
		}
		assertThat(interrupted).isTrue();
	}

	/**
	 * @return la unica fila que el turno registro en {@code ia.turn_log}
	 */
	@Test
	@DisplayName("una zona horaria del cuerpo distinta a la del tenant avisa pero no corta el turno (J-06 / ADR 0016)")
	void mismatchedTimeZoneWarnsWithoutBreakingTheTurn(CapturedOutput output) throws Exception {
		given(this.customerAgent.reply(any(TurnToken.class), any(String.class), any(), any()))
				.willReturn(new CustomerAgent.CustomerReply("Hola", "customer-agent.v2", "deepseek-flash", 10, 5));

		this.mockMvc.perform(post("/api/v1/chat").header(ServiceKeyVerifier.HEADER, SERVICE_KEY)
				.header("Authorization", bearer(claims("CLIENTAS", "kamerinos")))
				.contentType(MediaType.APPLICATION_JSON)
				.content(requestJson("kamerinos", "CLIENTAS", "Hola", "America/Lima")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.reply.text").value("Hola"));

		// El campo es informativo (C-02), asi que el desacople se advierte y el turno sigue respondiendo 200.
		assertThat(output.toString()).contains("Acople desalineado de zona horaria")
				.contains("America/Lima")
				.contains("IA_TENANT_TIMEZONE");
	}

	private TurnLogService.TurnLog capturedTurnLog() {
		ArgumentCaptor<TurnLogService.TurnLog> turnLog = ArgumentCaptor.forClass(TurnLogService.TurnLog.class);
		then(this.turnLogService).should().record(turnLog.capture());
		return turnLog.getValue();
	}

	private static String bearer(Map<String, Object> claims) {
		return "Bearer " + TestTurnTokens.signValid(SIGNING_KEY, KID, claims);
	}

	private static Map<String, Object> claims(String agent, String tenantId) {
		Map<String, Object> claims = new LinkedHashMap<>(TestTurnTokens.defaultClaims());
		claims.put("jti", TURN_ID.toString());
		claims.put("agent", agent);
		claims.put("tenantId", tenantId);
		return claims;
	}

	private static String requestJson(String tenantId, String agent, String text) {
		return requestJson(tenantId, agent, text, "America/Bogota");
	}

	private static String requestJson(String tenantId, String agent, String text, String timezone) {
		return """
				{"turnId": "%s", "tenantId": "%s", "conversationId": "conv-1", "channel": "WEB_WIDGET",
				 "agent": "%s", "identity": {"kind": "ANONYMOUS"}, "message": {"text": "%s"},
				 "locale": "es-CO", "timezone": "%s", "now": "2026-10-01T10:00:00-05:00"}
				""".formatted(TURN_ID, tenantId, agent, text, timezone);
	}
}

/**
 * Registra {@code TenantProperties} en el slice {@code @WebMvcTest}, donde la autoconfig de
 * propiedades no esta activa.
 */
@TestConfiguration(proxyBeanMethods = false)
@EnableConfigurationProperties(TenantProperties.class)
class TenantPropertiesConfig {
}

/**
 * Beans que el slice {@code @WebMvcTest} no autoconfigura y que el controlador necesita: el hasheador del
 * origen del turno (ADR 0020) y la comprobacion del acople de zona horaria (J-06 / ADR 0016). Se usan los
 * reales, con una sal fija, para poder comprobar el hash y el aviso.
 */
@TestConfiguration(proxyBeanMethods = false)
class SliceBeansConfig {

	@Bean
	OriginHasher originHasher() {
		return new OriginHasher(ChatControllerTest.ORIGIN_SALT);
	}

	@Bean
	TenantCouplingCheck tenantCouplingCheck(TenantProperties tenantProperties) {
		return new TenantCouplingCheck(tenantProperties);
	}
}
