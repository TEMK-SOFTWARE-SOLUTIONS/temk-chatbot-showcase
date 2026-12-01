package com.temk.chatbot.tools;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.util.StringUtils;

import com.temk.chatbot.backend.BackendClient;
import com.temk.chatbot.backend.BackendException;
import com.temk.chatbot.backend.dto.BookingWriteDto;
import com.temk.chatbot.backend.dto.CreateBookingRequest;
import com.temk.chatbot.backend.dto.PaymentLinkDto;
import com.temk.chatbot.backend.dto.RescheduleBookingRequest;
import com.temk.chatbot.backend.dto.ServiceDto;
import com.temk.chatbot.config.TenantProperties;
import com.temk.chatbot.config.WriteToolsProperties;
import com.temk.chatbot.security.CurrentTurnToken;
import com.temk.chatbot.security.TurnToken;
import com.temk.chatbot.tools.PendingActionStore.Operation;
import com.temk.chatbot.tools.PendingActionStore.PendingAction;

/**
 * Escrituras de agenda por chat (Fase 2): crear, reprogramar y cancelar citas, y reemitir el enlace de
 * pago.
 *
 * <p>Reglas que aplica el codigo, no el prompt:
 * <ul>
 *   <li><strong>identidad (R1/ADR 0012):</strong> el sujeto sale del turn token; un turno anonimo no
 *       escribe y recibe una invitacion a iniciar sesion;
 *   <li><strong>confirmacion explicita (R9/ADR 0008):</strong> la primera llamada solo propone y guarda
 *       una accion pendiente; la escritura ocurre cuando el modelo devuelve el {@code confirmacionId} en
 *       un turno <em>posterior</em> de la misma conversacion. Un id inventado, caducado, de otra
 *       conversacion o del mismo turno no escribe nada;
 *   <li><strong>idempotencia (ADR 0021):</strong> la {@code Idempotency-Key} del alta es
 *       {@code bookings.create:<jti>} (el {@code jti} firmado es el {@code turnId}), la construye este
 *       codigo y nunca el modelo;
 *   <li><strong>enlaces (R12):</strong> el {@code paymentUrl} firmado viaja en {@code reply.links} con
 *       una etiqueta fija; el modelo no inventa URLs;
 *   <li><strong>datos (R11):</strong> precios, horas y estados salen del backend; los errores 400/403/409
 *       se traducen a un texto apto para la clienta.
 * </ul>
 */
public class BookingWriteTools implements AgentToolset {

	private static final Logger log = LoggerFactory.getLogger(BookingWriteTools.class);

	static final String BOOKINGS_PATH = "/api/internal/v1/bookings";

	static final String BOOKING_PATH = "/api/internal/v1/bookings/{id}";

	static final String PAYMENT_LINK_PATH = "/api/internal/v1/bookings/{id}/payment-link";

	static final String SERVICE_PATH = "/api/internal/v1/services/{servicio}";

	static final String PAY_LABEL = "Pagar la cita";

	private static final DateTimeFormatter SUMMARY_FORMAT = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'a las' HH:mm",
			new Locale("es", "CO"));

	private static final String MISMATCH = "La confirmacion no coincide con el servicio y la hora de la propuesta. "
			+ "Vuelve a prepararla y pide confirmacion otra vez.";

	private static final String NO_SESSION = "Para agendar, mover o cancelar una cita necesito que inicies sesion "
			+ "en la pagina del negocio; si prefieres, puedes agendar tu misma en la agenda web.";

	private final BackendClient backendClient;

	private final TenantProperties tenantProperties;

	private final PendingActionStore pendingActionStore;

	private final WriteToolsProperties writeToolsProperties;

	private final Clock clock;

	public BookingWriteTools(BackendClient backendClient, TenantProperties tenantProperties,
			PendingActionStore pendingActionStore, WriteToolsProperties writeToolsProperties) {
		this(backendClient, tenantProperties, pendingActionStore, writeToolsProperties, Clock.systemDefaultZone());
	}

	BookingWriteTools(BackendClient backendClient, TenantProperties tenantProperties,
			PendingActionStore pendingActionStore, WriteToolsProperties writeToolsProperties, Clock clock) {
		this.backendClient = backendClient;
		this.tenantProperties = tenantProperties;
		this.pendingActionStore = pendingActionStore;
		this.writeToolsProperties = writeToolsProperties;
		this.clock = clock;
	}

	@Override
	public Object tools() {
		return this;
	}

	/**
	 * Prepara (o confirma) la creacion de una cita.
	 *
	 * @param servicio id del servicio (el que devuelve {@code listarServicios})
	 * @param fechaHora instante con offset que devolvio la disponibilidad
	 * @param confirmacionId id devuelto al preparar la cita; ausente = solo se propone
	 * @param confirmar {@code true} en un turno posterior para confirmar la ultima propuesta
	 * @param toolContext contexto del turno para registrar el enlace de pago
	 * @return propuesta con resumen y {@code confirmacionId}, o la cita creada
	 */
	@Tool(name = "crearCita",
			description = """
					Agenda una cita para la clienta. PRIMERO llamala SIN confirmar (ni confirmacionId): devuelve
					un resumen. Muestra el resumen y pide confirmacion explicita; solo cuando la persona diga que
					si, vuelve a llamarla con confirmar=true (o con el confirmacionId si lo conservas). Nunca
					confirmes en el mismo mensaje en que propones. Necesita sesion iniciada.""")
	public WriteResult crearCita(
			@ToolParam(description = "id del servicio a agendar") String servicio,
			@ToolParam(description = "fecha y hora con offset que devolvio la disponibilidad") String fechaHora,
			@ToolParam(description = "id devuelto al preparar la cita; omitelo la primera vez",
					required = false) String confirmacionId,
			@ToolParam(description = "true solo para confirmar la propuesta de un turno anterior",
					required = false) Boolean confirmar,
			ToolContext toolContext) {
		Optional<TurnToken> turn = CurrentTurnToken.find();
		if (turn.isEmpty()) {
			return WriteResult.failure("No pude identificar el turno; pide a la persona que reintente.");
		}
		if (turn.get().isAnonymous()) {
			return WriteResult.failure(NO_SESSION);
		}
		if (!StringUtils.hasText(servicio) || !StringUtils.hasText(fechaHora)) {
			return WriteResult.failure("Necesito el servicio y la hora exacta que te propuso la agenda.");
		}
		String startTime = instant(fechaHora);
		if (startTime == null) {
			return WriteResult.failure("La hora debe incluir el offset que devolvio la disponibilidad.");
		}

		if (!confirmationRequested(confirmacionId, confirmar)) {
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put("serviceId", servicio);
			payload.put("startTime", startTime);
			String summary = canCreateSummary(turn.get(), servicio, startTime);
			UUID id = this.pendingActionStore.propose(turn.get().tenantId(), turn.get().conversationId(),
					turn.get().turnId(), Operation.CREATE, payload, expiresAt());
			return WriteResult.proposal(id.toString(), summary);
		}

		Optional<PendingAction> pending = consume(turn.get(), confirmacionId, confirmar, Operation.CREATE);
		if (pending.isEmpty()) {
			return WriteResult.failure("Esa confirmacion ya no es valida o expiro. Vuelve a preparar la cita "
					+ "y pide confirmacion otra vez.");
		}
		String serviceId = pending.get().text("serviceId");
		String confirmedStart = pending.get().text("startTime");
		if (!matches(servicio, serviceId) || !matches(startTime, confirmedStart)) {
			return WriteResult.failure(MISMATCH);
		}
		try {
			BookingWriteDto booking = this.backendClient.post(BOOKINGS_PATH, turn.get().rawToken(),
					new CreateBookingRequest(serviceId, confirmedStart), createKey(turn.get()),
					BookingWriteDto.class);
			collectPaymentLink(toolContext, booking.paymentUrl());
			return WriteResult.confirmed("Cita creada", booking.id(), booking.serviceName(),
					booking.start() == null ? null : booking.start().toString(),
					booking.status(), booking.paymentUrl());
		}
		catch (BackendException ex) {
			log.warn("crearCita fallo: status={}", ex.status().orElse(0));
			return WriteResult.failure(messageFor(ex));
		}
	}

	/**
	 * Prepara (o confirma) la reprogramacion de una cita.
	 *
	 * @param citaId id de la cita (el que devuelve {@code misCitas})
	 * @param fechaHora nuevo instante con offset
	 * @param confirmacionId id devuelto al preparar el cambio; ausente = solo se propone
	 * @param confirmar {@code true} en un turno posterior para confirmar la ultima propuesta
	 * @return propuesta con resumen y {@code confirmacionId}, o la cita reprogramada
	 */
	@Tool(name = "reprogramarCita",
			description = """
					Mueve una cita existente a otra hora. Primero, sin confirmar, devuelve el resumen del
					cambio; solo tras la confirmacion explicita de la persona vuelve a llamarla con
					confirmar=true (o con el confirmacionId). La cita debe ser de la clienta y la hora un slot
					de la agenda.""")
	public WriteResult reprogramarCita(
			@ToolParam(description = "id de la cita que devuelve misCitas") String citaId,
			@ToolParam(description = "nueva fecha y hora con offset que devolvio la disponibilidad") String fechaHora,
			@ToolParam(description = "id devuelto al preparar el cambio; omitelo la primera vez",
					required = false) String confirmacionId,
			@ToolParam(description = "true solo para confirmar la propuesta de un turno anterior",
					required = false) Boolean confirmar) {
		Optional<TurnToken> turn = CurrentTurnToken.find();
		if (turn.isEmpty()) {
			return WriteResult.failure("No pude identificar el turno; pide a la persona que reintente.");
		}
		if (turn.get().isAnonymous()) {
			return WriteResult.failure(NO_SESSION);
		}
		if (!StringUtils.hasText(citaId) || !StringUtils.hasText(fechaHora)) {
			return WriteResult.failure("Necesito la cita exacta y la nueva hora que te propuso la agenda.");
		}
		String startTime = instant(fechaHora);
		if (startTime == null) {
			return WriteResult.failure("La hora debe incluir el offset que devolvio la disponibilidad.");
		}

		if (!confirmationRequested(confirmacionId, confirmar)) {
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put("bookingId", citaId);
			payload.put("startTime", startTime);
			UUID id = this.pendingActionStore.propose(turn.get().tenantId(), turn.get().conversationId(),
					turn.get().turnId(), Operation.RESCHEDULE, payload, expiresAt());
			return WriteResult.proposal(id.toString(),
					"Mover la cita a " + localTime(startTime) + ".");
		}

		Optional<PendingAction> pending = consume(turn.get(), confirmacionId, confirmar, Operation.RESCHEDULE);
		if (pending.isEmpty()) {
			return WriteResult.failure("Esa confirmacion ya no es valida o expiro. Vuelve a preparar el cambio.");
		}
		if (!matches(citaId, pending.get().text("bookingId"))
				|| !matches(startTime, pending.get().text("startTime"))) {
			return WriteResult.failure(MISMATCH);
		}
		try {
			BookingWriteDto booking = this.backendClient.patch(BOOKING_PATH,
					Map.of("id", pending.get().text("bookingId")), turn.get().rawToken(),
					new RescheduleBookingRequest(pending.get().text("startTime")), BookingWriteDto.class);
			return WriteResult.confirmed("Cita reprogramada", booking.id(), booking.serviceName(),
					booking.start() == null ? null : booking.start().toString(),
					booking.status(), null);
		}
		catch (BackendException ex) {
			log.warn("reprogramarCita fallo: status={}", ex.status().orElse(0));
			return WriteResult.failure(messageFor(ex));
		}
	}

	/**
	 * Prepara (o confirma) la cancelacion de una cita.
	 *
	 * @param citaId id de la cita
	 * @param confirmacionId id devuelto al preparar la cancelacion; ausente = solo se propone
	 * @param confirmar {@code true} en un turno posterior para confirmar la ultima propuesta
	 * @return propuesta con resumen y {@code confirmacionId}, o la cita cancelada
	 */
	@Tool(name = "cancelarCita",
			description = """
					Cancela una cita de la clienta. Primero, sin confirmar, devuelve el resumen; solo tras la
					confirmacion explicita vuelve a llamarla con confirmar=true (o con el confirmacionId). No
					inventes politica de reembolso: si la cita ya tenia pago, ofrece pasar con el equipo.""")
	public WriteResult cancelarCita(
			@ToolParam(description = "id de la cita que devuelve misCitas") String citaId,
			@ToolParam(description = "id devuelto al preparar la cancelacion; omitelo la primera vez",
					required = false) String confirmacionId,
			@ToolParam(description = "true solo para confirmar la propuesta de un turno anterior",
					required = false) Boolean confirmar) {
		Optional<TurnToken> turn = CurrentTurnToken.find();
		if (turn.isEmpty()) {
			return WriteResult.failure("No pude identificar el turno; pide a la persona que reintente.");
		}
		if (turn.get().isAnonymous()) {
			return WriteResult.failure(NO_SESSION);
		}
		if (!StringUtils.hasText(citaId)) {
			return WriteResult.failure("Necesito la cita exacta que quieres cancelar.");
		}

		if (!confirmationRequested(confirmacionId, confirmar)) {
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put("bookingId", citaId);
			UUID id = this.pendingActionStore.propose(turn.get().tenantId(), turn.get().conversationId(),
					turn.get().turnId(), Operation.CANCEL, payload, expiresAt());
			return WriteResult.proposal(id.toString(), "Cancelar la cita.");
		}

		Optional<PendingAction> pending = consume(turn.get(), confirmacionId, confirmar, Operation.CANCEL);
		if (pending.isEmpty()) {
			return WriteResult.failure("Esa confirmacion ya no es valida o expiro. Vuelve a preparar la cancelacion.");
		}
		if (!matches(citaId, pending.get().text("bookingId"))) {
			return WriteResult.failure(MISMATCH);
		}
		try {
			BookingWriteDto booking = this.backendClient.delete(BOOKING_PATH,
					Map.of("id", pending.get().text("bookingId")), turn.get().rawToken(), BookingWriteDto.class);
			return WriteResult.confirmed("Cita cancelada", booking.id(), booking.serviceName(),
					booking.start() == null ? null : booking.start().toString(),
					booking.status(), null);
		}
		catch (BackendException ex) {
			log.warn("cancelarCita fallo: status={}", ex.status().orElse(0));
			return WriteResult.failure(messageFor(ex));
		}
	}

	/**
	 * Reemite el enlace de pago de una cita pendiente.
	 *
	 * <p>El enlace anterior caduca con la ventana de pago; nunca se reenvia uno viejo.
	 *
	 * @param citaId id de la cita
	 * @param toolContext contexto del turno para registrar el enlace
	 * @return enlace nuevo, listo para la respuesta
	 */
	@Tool(name = "reenviarEnlacePago",
			description = """
					Devuelve un enlace de pago nuevo para una cita pendiente de pago. Usalo cuando la persona
					lo pida o diga que el anterior no le sirvio; no reutilices enlaces viejos.""")
	public WriteResult reenviarEnlacePago(
			@ToolParam(description = "id de la cita pendiente de pago") String citaId,
			ToolContext toolContext) {
		Optional<TurnToken> turn = CurrentTurnToken.find();
		if (turn.isEmpty()) {
			return WriteResult.failure("No pude identificar el turno; pide a la persona que reintente.");
		}
		if (turn.get().isAnonymous()) {
			return WriteResult.failure(NO_SESSION);
		}
		if (!StringUtils.hasText(citaId)) {
			return WriteResult.failure("Necesito la cita de la que quieres el enlace de pago.");
		}
		try {
			PaymentLinkDto link = this.backendClient.post(PAYMENT_LINK_PATH.replace("{id}", citaId),
					turn.get().rawToken(), PaymentLinkDto.class);
			collectPaymentLink(toolContext, link.paymentUrl());
			return WriteResult.paymentLink(link.paymentUrl());
		}
		catch (BackendException ex) {
			log.warn("reenviarEnlacePago fallo: status={}", ex.status().orElse(0));
			return WriteResult.failure(messageFor(ex));
		}
	}

	/**
	 * @return {@code true} si el modelo esta confirmando (con id o con {@code confirmar=true})
	 */
	private static boolean confirmationRequested(String confirmacionId, Boolean confirmar) {
		return StringUtils.hasText(confirmacionId) || Boolean.TRUE.equals(confirmar);
	}

	/**
	 * Canjea la propuesta: por id si el modelo lo conserva, o la mas reciente de la conversacion cuando
	 * confirma con {@code confirmar=true}. En ambos casos la propuesta tiene que ser de un turno anterior.
	 */
	private Optional<PendingAction> consume(TurnToken turn, String confirmacionId, Boolean confirmar,
			Operation expected) {
		Optional<PendingAction> byId = Optional.empty();
		if (StringUtils.hasText(confirmacionId)) {
			try {
				UUID id = UUID.fromString(confirmacionId);
				byId = this.pendingActionStore.consume(id, turn.tenantId(), turn.conversationId(), turn.turnId())
						.filter(action -> action.operation() == expected);
			}
			catch (IllegalArgumentException ex) {
				byId = Optional.empty();
			}
		}
		if (byId.isPresent() || !Boolean.TRUE.equals(confirmar)) {
			return byId;
		}
		// confirmar=true es una confirmacion explicita: si el modelo trae un id vencido o inventado,
		// se usa la propuesta vigente de la conversacion. La coherencia del payload se valida despues.
		return this.pendingActionStore.consumeLatest(expected, turn.tenantId(), turn.conversationId(),
				turn.turnId());
	}

	/**
	 * Compara el argumento actual con el guardado en la propuesta. Evita crear una cita distinta de la
	 * que la persona confirmo si el modelo cambio el servicio o la hora.
	 *
	 * <p>Para las horas compara el instante, no el texto: la propuesta puede guardarse con otro offset
	 * valido para la misma hora.
	 */
	private boolean matches(String requested, String proposed) {
		if (requested == null || proposed == null) {
			return false;
		}
		String requestedInstant = instant(requested);
		String proposedInstant = instant(proposed);
		if (requestedInstant != null && proposedInstant != null) {
			return OffsetDateTime.parse(requestedInstant).toInstant()
					.equals(OffsetDateTime.parse(proposedInstant).toInstant());
		}
		return requested.trim().equals(proposed.trim());
	}

	private Instant expiresAt() {
		return this.clock.instant().plus(this.writeToolsProperties.pendingTtl());
	}

	/** @return {@code bookings.create:<jti>}; el backend exige este formato exacto (ADR 0021) */
	static String createKey(TurnToken turn) {
		return "bookings.create:" + turn.turnId();
	}

	private String canCreateSummary(TurnToken turn, String serviceId, String startTime) {
		String name = serviceId;
		try {
			ServiceDto service = this.backendClient.get(SERVICE_PATH, Map.of("servicio", serviceId), Map.of(),
					turn.rawToken(), ServiceDto.class);
			if (StringUtils.hasText(service.name())) {
				name = service.name();
			}
		}
		catch (BackendException ex) {
			log.debug("No se pudo leer el servicio {} para el resumen", serviceId);
		}
		return "Agendar " + name + " el " + localTime(startTime) + ".";
	}

	private String localTime(String instant) {
		try {
			return OffsetDateTime.parse(instant).atZoneSameInstant(this.tenantProperties.zoneId())
					.format(SUMMARY_FORMAT);
		}
		catch (DateTimeException ex) {
			return instant;
		}
	}

	/**
	 * Normaliza la hora recibida del modelo exigiendo offset explicito.
	 *
	 * <p>Se expresa con el offset de la zona del negocio: el backend rechaza {@code Z} y cualquier offset
	 * que no corresponda a su zona (400 {@code INVALID_OFFSET}), aunque represente el mismo instante.
	 *
	 * @return instante ISO con el offset del negocio, o {@code null} si no lo trae o es invalido
	 */
	String instant(String value) {
		if (!StringUtils.hasText(value)) {
			return null;
		}
		try {
			return OffsetDateTime.parse(value.strip())
					.atZoneSameInstant(this.tenantProperties.zoneId())
					.toOffsetDateTime()
					.toString();
		}
		catch (DateTimeException ex) {
			return null;
		}
	}

	private static void collectPaymentLink(ToolContext toolContext, String paymentUrl) {
		if (toolContext == null || !StringUtils.hasText(paymentUrl)) {
			return;
		}
		Object collector = toolContext.getContext().get(SuggestedLinkCollector.TOOL_CONTEXT_KEY);
		if (collector instanceof SuggestedLinkCollector suggestedLinkCollector) {
			suggestedLinkCollector.add(PAY_LABEL, paymentUrl);
		}
	}

	/**
	 * Traduce un error del backend a un texto apto para la clienta (R11). No filtra el cuerpo ni datos
	 * internos; usa el {@code code} estable del contrato.
	 */
	static String messageFor(BackendException ex) {
		int status = ex.status().orElse(0);
		String body = ex.responseBody().orElse("");
		if (status == 401 || status == 403) {
			return NO_SESSION;
		}
		if (body.contains("SLOT_TAKEN") || body.contains("INVALID_SLOT")) {
			return "Esa hora se acaba de ocupar o no esta en la agenda. Revisa la disponibilidad y ofrece "
					+ "otra franja.";
		}
		if (body.contains("PENDING_CAP_REACHED")) {
			return "Ya hay varias citas pendientes de pago en esta cuenta. Completa o cancela una antes de "
					+ "agendar otra.";
		}
		if (body.contains("IDEMPOTENCY_KEY_REUSED")) {
			return "No pude confirmar esa operacion. Vuelve a prepararla para que te de un codigo nuevo.";
		}
		if (body.contains("BOOKING_EXPIRED")) {
			return "Esa cita ya expiro y la franja se libero; si quieres, buscamos una nueva hora.";
		}
		if (body.contains("LATE_PAYMENT_REQUIRES_REVIEW")) {
			return "Esa cita ya tiene un pago reportado; el equipo debe revisarla antes de cancelarla.";
		}
		if (body.contains("INVALID_OFFSET")) {
			return "Necesito la hora exacta (con zona) que te propuso la agenda.";
		}
		return "No pude completar la operacion en este momento. Intentalo de nuevo o escribe al equipo.";
	}

	/**
	 * Resultado de una herramienta de escritura.
	 *
	 * @param ok si la operacion (o la propuesta) fue valida
	 * @param estado {@code PENDIENTE_CONFIRMACION}, {@code CONFIRMADA} o {@code ERROR}
	 * @param mensaje texto para la clienta
	 * @param resumen resumen legible de lo que se va a hacer
	 * @param confirmacionId id que hay que devolver en un turno posterior
	 * @param citaId id de la cita afectada
	 * @param servicio nombre del servicio
	 * @param inicio inicio con offset
	 * @param estadoCita estado de la cita devuelto por el backend
	 * @param pagoUrl enlace de pago firmado, si aplica
	 */
	public record WriteResult(boolean ok, String estado, String mensaje, String resumen, String confirmacionId,
			String citaId, String servicio, String inicio, String estadoCita, String pagoUrl) {

		static WriteResult proposal(String confirmacionId, String resumen) {
			return new WriteResult(true, "PENDIENTE_CONFIRMACION",
					"Confirma con la persona y vuelve a llamar con el confirmacionId.", resumen, confirmacionId, null,
					null, null, null, null);
		}

		static WriteResult confirmed(String message, String citaId, String serviceName, String start, String status,
				String paymentUrl) {
			return new WriteResult(true, "CONFIRMADA", message, null, null, citaId, serviceName, start, status,
					paymentUrl);
		}

		static WriteResult paymentLink(String paymentUrl) {
			return new WriteResult(true, "CONFIRMADA", "Enlace de pago generado.", null, null, null, null, null, null,
					paymentUrl);
		}

		static WriteResult failure(String message) {
			return new WriteResult(false, "ERROR", message, null, null, null, null, null, null, null);
		}

	}

}
