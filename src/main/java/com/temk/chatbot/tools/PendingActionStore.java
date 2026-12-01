package com.temk.chatbot.tools;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Acciones pendientes de confirmacion de las escrituras por chat (ADR 0008, Fase 2).
 *
 * <p>La herramienta que propone una escritura guarda aqui los argumentos validados y devuelve un
 * {@code confirmacionId}. La confirmacion solo se canjea en un <strong>turno posterior</strong> de la
 * misma conversacion y tenant: asi el modelo no puede escribir en el mismo turno en que se lo piensa y
 * la confirmacion es una decision del codigo, no una instruccion del prompt.
 *
 * <p>El canje es atomico y de un solo uso ({@code DELETE ... RETURNING}): dos llamadas con el mismo id
 * no ejecutan dos veces la escritura.
 */
public class PendingActionStore {

	/** Operacion pendiente, en mayusculas y estable para la base. */
	public enum Operation {

		/** Crear una cita. */
		CREATE,

		/** Reprogramar una cita. */
		RESCHEDULE,

		/** Cancelar una cita. */
		CANCEL

	}

	/**
	 * Propuesta vigente de un turno anterior con el mismo payload. Evita que el modelo, al volver a
	 * proponer en el turno de confirmacion, cree una propuesta nueva del mismo turno (que no se podria
	 * canjear) y pierda la que si era valida.
	 */
	private static final String FIND_REUSABLE = """
			SELECT id FROM ia.pending_action
			WHERE tenant_id = ? AND conversation_id = ? AND operation = ? AND payload = CAST(? AS jsonb)
				AND turn_id <> ? AND expires_at > now()
			ORDER BY created_at DESC
			LIMIT 1
			""";

	private static final String INSERT = """
			INSERT INTO ia.pending_action (id, tenant_id, conversation_id, turn_id, operation, payload, expires_at)
			VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
			""";

	private static final String CONSUME = """
			DELETE FROM ia.pending_action
			WHERE id = ? AND tenant_id = ? AND conversation_id = ? AND turn_id <> ? AND expires_at > now()
			RETURNING operation, payload
			""";

	/**
	 * Canjea la propuesta mas reciente de la conversacion para una operacion.
	 *
	 * <p>Permite confirmar sin que el modelo tenga que recordar un UUID opaco entre turnos (la memoria
	 * puede recortar el resultado de la herramienta). La garantia sigue siendo de codigo: el subconsulta
	 * exige {@code turn_id <> currentTurnId}, asi que la propuesta y el canje nunca ocurren en el mismo
	 * turno, y el {@code DELETE ... RETURNING} la hace de un solo uso.
	 */
	private static final String CONSUME_LATEST = """
			DELETE FROM ia.pending_action
			WHERE id = (
				SELECT id FROM ia.pending_action
				WHERE tenant_id = ? AND conversation_id = ? AND operation = ? AND turn_id <> ?
					AND expires_at > now()
				ORDER BY created_at DESC
				LIMIT 1
			)
			RETURNING operation, payload
			""";

	private final JdbcTemplate jdbcTemplate;

	private final ObjectMapper objectMapper;

	public PendingActionStore(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
		this.jdbcTemplate = jdbcTemplate;
		this.objectMapper = objectMapper;
	}

	/**
	 * Guarda una accion propuesta.
	 *
	 * @param tenantId tenant del turno
	 * @param conversationId conversacion del turno
	 * @param turnId turno que propone (la confirmacion exige otro distinto)
	 * @param operation operacion a confirmar
	 * @param payload argumentos ya validados
	 * @param expiresAt caducidad
	 * @return identificador que el modelo debe devolver al confirmar
	 */
	public UUID propose(String tenantId, String conversationId, String turnId, Operation operation,
			Map<String, Object> payload, Instant expiresAt) {
		String payloadJson = this.objectMapper.writeValueAsString(payload);
		Optional<UUID> reusable = findReusable(tenantId, conversationId, turnId, operation, payloadJson);
		if (reusable.isPresent()) {
			return reusable.get();
		}
		UUID id = UUID.randomUUID();
		this.jdbcTemplate.update(INSERT, id, tenantId, conversationId, turnId, operation.name(), payloadJson,
				java.sql.Timestamp.from(expiresAt));
		return id;
	}

	private Optional<UUID> findReusable(String tenantId, String conversationId, String turnId,
			Operation operation, String payloadJson) {
		try {
			return this.jdbcTemplate
					.query(FIND_REUSABLE, (rs, rowNum) -> rs.getObject("id", UUID.class), tenantId, conversationId,
							operation.name(), payloadJson, turnId)
					.stream()
					.findFirst();
		}
		catch (DataAccessException ex) {
			return Optional.empty();
		}
	}

	/**
	 * Canjea (y borra) una accion pendiente.
	 *
	 * <p>Devuelve vacio si no existe, si es de otro tenant u otra conversacion, si se propuso en el mismo
	 * turno o si expiro.
	 *
	 * @param id identificador devuelto por {@link #propose}
	 * @param tenantId tenant del turno actual
	 * @param conversationId conversacion del turno actual
	 * @param currentTurnId turno actual (debe ser distinto del que propuso)
	 * @return operacion y argumentos, o vacio
	 */
	public Optional<PendingAction> consume(UUID id, String tenantId, String conversationId, String currentTurnId) {
		try {
			return this.jdbcTemplate.query(CONSUME,
					(rs, rowNum) -> new PendingAction(Operation.valueOf(rs.getString("operation")),
							readPayload(rs.getString("payload"))),
					id, tenantId, conversationId, currentTurnId).stream().findFirst();
		}
		catch (DataAccessException ex) {
			return Optional.empty();
		}
	}

	/**
	 * Canjea la propuesta mas reciente de esta conversacion y operacion.
	 *
	 * @param operation operacion que se confirma
	 * @param tenantId tenant del turno actual
	 * @param conversationId conversacion del turno actual
	 * @param currentTurnId turno actual (la propuesta debe ser de un turno anterior)
	 * @return operacion y argumentos, o vacio si no hay propuesta vigente
	 */
	public Optional<PendingAction> consumeLatest(Operation operation, String tenantId, String conversationId,
			String currentTurnId) {
		try {
			return this.jdbcTemplate.query(CONSUME_LATEST,
					(rs, rowNum) -> new PendingAction(Operation.valueOf(rs.getString("operation")),
							readPayload(rs.getString("payload"))),
					tenantId, conversationId, operation.name(), currentTurnId).stream().findFirst();
		}
		catch (DataAccessException ex) {
			return Optional.empty();
		}
	}

	private Map<String, Object> readPayload(String json) {
		return this.objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
		});
	}

	/**
	 * Accion pendiente canjeada.
	 *
	 * @param operation operacion original
	 * @param payload argumentos guardados al proponer
	 */
	public record PendingAction(Operation operation, Map<String, Object> payload) {

		/** @return valor de texto del payload, o {@code null} */
		public String text(String key) {
			Object value = this.payload.get(key);
			return value == null ? null : value.toString();
		}

	}

}
