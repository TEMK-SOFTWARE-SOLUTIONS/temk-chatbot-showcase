package com.temk.chatbot.tools;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.core.context.SecurityContextHolder;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.backend.BackendClientConfig;
import com.temk.chatbot.config.FrontendProperties;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.config.WriteToolsProperties;
import com.temk.chatbot.security.TurnToken;
import com.temk.chatbot.security.TurnTokenAuthentication;
import com.temk.chatbot.tools.PendingActionStore.Operation;
import com.temk.chatbot.tools.PendingActionStore.PendingAction;

/**
 * Escrituras de agenda (Fase 2) con WireMock y un almacen de acciones simulado: identidad desde el turn
 * token, propuesta/confirmacion en turnos distintos, idempotencia, enlaces de pago y traduccion de errores.
 */
class BookingWriteToolsTest {

	private static final String SERVICE_KEY = "test-internal-key";

	private static final String TURN_TOKEN = "turn-token";

	private static final String BOOKINGS_URL = "/api/internal/v1/bookings";

	private static final String BOOKING_URL = "/api/internal/v1/bookings/b-1";

	private static final String PAYMENT_LINK_URL = "/api/internal/v1/bookings/b-1/payment-link";

	private static final String TURN_ID = "turn-2";

	private WireMockServer backend;

	private PendingActionStore store;

	@BeforeEach
	void setUp() {
		this.backend = new WireMockServer(WireMockConfiguration.options().dynamicPort());
		this.backend.start();
		this.store = org.mockito.Mockito.mock(PendingActionStore.class);
	}

	@AfterEach
	void tearDown() {
		this.backend.stop();
		SecurityContextHolder.clearContext();
	}

	@Test
	@DisplayName("sin confirmacionId solo propone y no llama al backend")
	void proposesWithoutConfirming() {
		UUID pendingId = UUID.randomUUID();
		given(this.store.propose(eq("kamerinos"), eq("conv-1"), eq(TURN_ID), eq(Operation.CREATE), any(), any()))
				.willReturn(pendingId);
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T10:00:00-05:00", null, null, null);

		assertThat(result.ok()).isTrue();
		assertThat(result.estado()).isEqualTo("PENDIENTE_CONFIRMACION");
		assertThat(result.confirmacionId()).isEqualTo(pendingId.toString());
		this.backend.verify(0, postRequestedFor(urlPathEqualTo(BOOKINGS_URL)));
	}

	@Test
	@DisplayName("al confirmar crea la cita con la Idempotency-Key del turno y expone el pago")
	void confirmsAndCollectsPaymentLink() {
		given(this.store.consume(any(), eq("kamerinos"), eq("conv-1"), eq(TURN_ID)))
				.willReturn(Optional.of(new PendingAction(Operation.CREATE,
						Map.of("serviceId", "srv-1", "startTime", "2026-11-05T10:00:00-05:00"))));
		this.backend.stubFor(post(urlPathEqualTo(BOOKINGS_URL)).willReturn(okJson("""
				{"id":"b-1","serviceId":"srv-1","serviceName":"Masaje","price":120000,
				 "start":"2026-11-05T10:00:00-05:00","end":"2026-11-05T11:00:00-05:00",
				 "status":"PENDIENTE_PAGO","paymentUrl":"https://kamerinos.example/pago?booking=b-1&exp=1&sig=x"}
				""")));
		authenticate(false);
		SuggestedLinkCollector collector = new SuggestedLinkCollector();
		ToolContext toolContext = new ToolContext(Map.of(SuggestedLinkCollector.TOOL_CONTEXT_KEY, collector));

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T10:00:00-05:00",
				UUID.randomUUID().toString(), null, toolContext);

		assertThat(result.ok()).isTrue();
		assertThat(result.estado()).isEqualTo("CONFIRMADA");
		assertThat(result.citaId()).isEqualTo("b-1");
		assertThat(collector.links()).singleElement()
				.satisfies(link -> assertThat(link.label()).isEqualTo(BookingWriteTools.PAY_LABEL));
		this.backend.verify(postRequestedFor(urlPathEqualTo(BOOKINGS_URL))
				.withHeader("Idempotency-Key", equalTo("bookings.create:" + TURN_ID))
				.withRequestBody(matchingJsonPath("$.serviceId", equalTo("srv-1"))));
	}

	@Test
	@DisplayName("un turno anonimo no escribe y explica que hace falta sesion")
	void anonymousCannotWrite() {
		authenticate(true);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T10:00:00-05:00", null, null, null);

		assertThat(result.ok()).isFalse();
		assertThat(result.mensaje()).contains("sesion");
		this.backend.verify(0, postRequestedFor(urlPathEqualTo(BOOKINGS_URL)));
	}

	@Test
	@DisplayName("una confirmacion de la misma conversacion pero otro turno no canjea dos veces")
	void invalidConfirmationDoesNotWrite() {
		given(this.store.consume(any(), any(), any(), any())).willReturn(Optional.empty());
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T10:00:00-05:00",
				UUID.randomUUID().toString(), null, null);

		assertThat(result.ok()).isFalse();
		assertThat(result.mensaje()).contains("confirmacion");
		this.backend.verify(0, postRequestedFor(urlPathEqualTo(BOOKINGS_URL)));
	}

	@Test
	@DisplayName("SLOT_TAKEN se traduce a un texto para la clienta")
	void mapsSlotTaken() {
		given(this.store.consume(any(), any(), any(), any()))
				.willReturn(Optional.of(new PendingAction(Operation.CREATE, Map.of("serviceId", "srv-1",
						"startTime", "2026-11-05T10:00:00-05:00"))));
		this.backend.stubFor(post(urlPathEqualTo(BOOKINGS_URL)).willReturn(aResponse().withStatus(409)
				.withHeader("Content-Type", "application/json").withBody("{\"code\":\"SLOT_TAKEN\"}")));
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T10:00:00-05:00",
				UUID.randomUUID().toString(), null, null);

		assertThat(result.ok()).isFalse();
		assertThat(result.mensaje()).contains("ocup");
	}

	@Test
	@DisplayName("reprogramar confirma con el turno y hace PATCH sin Idempotency-Key")
	void reschedules() {
		given(this.store.consume(any(), any(), any(), any()))
				.willReturn(Optional.of(new PendingAction(Operation.RESCHEDULE,
						Map.of("bookingId", "b-1", "startTime", "2026-11-06T09:00:00-05:00"))));
		this.backend.stubFor(patch(urlPathEqualTo(BOOKING_URL)).willReturn(okJson("""
				{"id":"b-1","serviceId":"srv-1","serviceName":"Masaje","price":120000,
				 "start":"2026-11-06T09:00:00-05:00","end":"2026-11-06T10:00:00-05:00","status":"PENDIENTE_PAGO"}
				""")));
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().reprogramarCita("b-1", "2026-11-06T09:00:00-05:00",
				UUID.randomUUID().toString(), null);

		assertThat(result.ok()).isTrue();
		assertThat(result.estado()).isEqualTo("CONFIRMADA");
		this.backend.verify(patchRequestedFor(urlPathEqualTo(BOOKING_URL)));
	}

	@Test
	@DisplayName("cancelar confirma con el turno y hace DELETE")
	void cancels() {
		given(this.store.consume(any(), any(), any(), any()))
				.willReturn(Optional.of(new PendingAction(Operation.CANCEL, Map.of("bookingId", "b-1"))));
		this.backend.stubFor(delete(urlPathEqualTo(BOOKING_URL)).willReturn(okJson("""
				{"id":"b-1","serviceId":"srv-1","serviceName":"Masaje","price":120000,
				 "start":"2026-11-05T10:00:00-05:00","end":"2026-11-05T11:00:00-05:00","status":"CANCELADA"}
				""")));
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().cancelarCita("b-1", UUID.randomUUID().toString(), null);

		assertThat(result.ok()).isTrue();
		assertThat(result.estadoCita()).isEqualTo("CANCELADA");
	}

	@Test
	@DisplayName("reenviar el enlace de pago lo registra en reply.links")
	void reissuesPaymentLink() {
		this.backend.stubFor(post(urlPathEqualTo(PAYMENT_LINK_URL))
				.willReturn(okJson("{\"paymentUrl\":\"https://kamerinos.example/pago?booking=b-1&exp=2&sig=y\"}")));
		authenticate(false);
		SuggestedLinkCollector collector = new SuggestedLinkCollector();

		BookingWriteTools.WriteResult result = tools().reenviarEnlacePago("b-1",
				new ToolContext(Map.of(SuggestedLinkCollector.TOOL_CONTEXT_KEY, collector)));

		assertThat(result.ok()).isTrue();
		assertThat(result.pagoUrl()).contains("/pago");
		assertThat(collector.links()).singleElement()
				.satisfies(link -> assertThat(link.url()).contains("/pago"));
	}

	@Test
	@DisplayName("una hora sin offset no se acepta")
	void rejectsNaiveInstant() {
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T10:00:00", null, null, null);

		assertThat(result.ok()).isFalse();
		assertThat(result.mensaje()).contains("offset");
	}

	@Test
	@DisplayName("confirmar sin id canjea la propuesta mas reciente de la conversacion")
	void confirmsWithLatestPendingAction() {
		given(this.store.consumeLatest(eq(Operation.CREATE), eq("kamerinos"), eq("conv-1"), eq(TURN_ID)))
				.willReturn(Optional.of(new PendingAction(Operation.CREATE,
						Map.of("serviceId", "srv-1", "startTime", "2026-11-05T10:00:00-05:00"))));
		this.backend.stubFor(post(urlPathEqualTo(BOOKINGS_URL)).willReturn(okJson("""
				{"id":"b-1","serviceId":"srv-1","serviceName":"Masaje","price":120000,
				 "start":"2026-11-05T10:00:00-05:00","end":"2026-11-05T11:00:00-05:00",
				 "status":"PENDIENTE_PAGO","paymentUrl":"https://kamerinos.example/pago?booking=b-1&exp=1&sig=x"}
				""")));
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T10:00:00-05:00", null, true,
				null);

		assertThat(result.ok()).isTrue();
		assertThat(result.estado()).isEqualTo("CONFIRMADA");
		this.backend.verify(postRequestedFor(urlPathEqualTo(BOOKINGS_URL)));
	}

	@Test
	@DisplayName("confirmar con otro offset y un id vencido usa la propuesta vigente")
	void confirmsWithAnotherOffsetAndStaleId() {
		given(this.store.consume(any(), any(), any(), any())).willReturn(Optional.empty());
		given(this.store.consumeLatest(eq(Operation.CREATE), eq("kamerinos"), eq("conv-1"), eq(TURN_ID)))
				.willReturn(Optional.of(new PendingAction(Operation.CREATE,
						Map.of("serviceId", "srv-1", "startTime", "2026-11-05T10:00:00-05:00"))));
		this.backend.stubFor(post(urlPathEqualTo(BOOKINGS_URL)).willReturn(okJson("""
				{"id":"b-1","serviceId":"srv-1","serviceName":"Masaje","price":120000,
				 "start":"2026-11-05T15:00:00Z","end":"2026-11-05T16:00:00Z","status":"PENDIENTE_PAGO"}
				""")));
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-1", "2026-11-05T15:00:00Z",
				UUID.randomUUID().toString(), true, null);

		assertThat(result.ok()).isTrue();
		assertThat(result.estado()).isEqualTo("CONFIRMADA");
		this.backend.verify(postRequestedFor(urlPathEqualTo(BOOKINGS_URL)));
	}

	@Test
	@DisplayName("confirmar una propuesta con otro servicio u hora no escribe")
	void mismatchedConfirmationDoesNotWrite() {
		given(this.store.consumeLatest(any(), any(), any(), any()))
				.willReturn(Optional.of(new PendingAction(Operation.CREATE,
						Map.of("serviceId", "srv-1", "startTime", "2026-11-05T10:00:00-05:00"))));
		authenticate(false);

		BookingWriteTools.WriteResult result = tools().crearCita("srv-2", "2026-11-05T10:00:00-05:00", null, true,
				null);

		assertThat(result.ok()).isFalse();
		assertThat(result.mensaje()).contains("no coincide");
		this.backend.verify(0, postRequestedFor(urlPathEqualTo(BOOKINGS_URL)));
	}

	private BookingWriteTools tools() {
		BookingWriteTools[] holder = new BookingWriteTools[1];
		runner().run(context -> holder[0] = new BookingWriteTools(context.getBean(BackendClient.class),
				context.getBean(TenantProperties.class), this.store, new WriteToolsProperties(true, Duration.ofMinutes(10))));
		return holder[0];
	}

	private ApplicationContextRunner runner() {
		return new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
				.withUserConfiguration(BackendClientConfig.class, ToolsConfig.class)
				.withPropertyValues("chatbot.backend.base-url=" + this.backend.baseUrl(),
						"chatbot.backend.internal-api-key=" + SERVICE_KEY, "chatbot.backend.connect-timeout=500ms",
						"chatbot.backend.read-timeout=2s", "chatbot.tenant.timezone=America/Bogota",
						"chatbot.frontend.base-url=" + "https://kamerinos.example");
	}

	private static void authenticate(boolean anonymous) {
		TurnToken token = new TurnToken(TURN_ID, "kamerinos", "conv-1", TurnToken.Channel.WEB_LOGGED,
				TurnToken.Agent.CLIENTAS, anonymous ? null : "user-1", anonymous ? null : TurnToken.Role.CLIENTE, null,
				Instant.now().plusSeconds(300), TURN_TOKEN);
		SecurityContextHolder.getContext().setAuthentication(new TurnTokenAuthentication(token));
	}

}
