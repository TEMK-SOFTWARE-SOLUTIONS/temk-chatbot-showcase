package com.temk.chatbot.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.temk.chatbot.TestcontainersConfiguration;
import com.temk.chatbot.tools.PendingActionStore.Operation;

import tools.jackson.databind.json.JsonMapper;

/**
 * Acciones pendientes de confirmacion sobre PostgreSQL real (Fase 2): alcance por tenant y conversacion,
 * canje en un turno posterior, caducidad y un solo uso.
 */
@SpringBootTest(properties = { "spring.ai.deepseek.api-key=test-key",
		"chatbot.cost-guard.origin-salt=test-origin-salt" })
@Import(TestcontainersConfiguration.class)
class PendingActionStoreTest {

	private static final String TENANT = "kamerinos";

	private static final String CONVERSATION = "conv-1";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private PendingActionStore store;

	@BeforeEach
	void setUp() {
		this.jdbcTemplate.update("DELETE FROM ia.pending_action");
		this.store = new PendingActionStore(this.jdbcTemplate, JsonMapper.builder().build());
	}

	@Test
	@DisplayName("la confirmacion canjea la accion en un turno posterior")
	void consumesInALaterTurn() {
		UUID id = propose("turn-1", Operation.CREATE, Map.of("serviceId", "srv-1"));

		Optional<PendingActionStore.PendingAction> action = this.store.consume(id, TENANT, CONVERSATION, "turn-2");

		assertThat(action).isPresent();
		assertThat(action.get().operation()).isEqualTo(Operation.CREATE);
		assertThat(action.get().text("serviceId")).isEqualTo("srv-1");
	}

	@Test
	@DisplayName("no se canjea en el mismo turno en que se propuso")
	void doesNotConsumeInTheSameTurn() {
		UUID id = propose("turn-1", Operation.CREATE, Map.of("serviceId", "srv-1"));

		assertThat(this.store.consume(id, TENANT, CONVERSATION, "turn-1")).isEmpty();
	}

	@Test
	@DisplayName("no se canjea desde otra conversacion ni desde otro tenant")
	void isScopedToTenantAndConversation() {
		UUID id = propose("turn-1", Operation.CREATE, Map.of("serviceId", "srv-1"));

		assertThat(this.store.consume(id, TENANT, "otra-conversacion", "turn-2")).isEmpty();
		assertThat(this.store.consume(id, "otro-tenant", CONVERSATION, "turn-2")).isEmpty();
	}

	@Test
	@DisplayName("caduca y no se canjea")
	void expires() {
		UUID id = propose("turn-1", Operation.CANCEL, Map.of("bookingId", "b-1"), Instant.now().minusSeconds(1));

		assertThat(this.store.consume(id, TENANT, CONVERSATION, "turn-2")).isEmpty();
	}

	@Test
	@DisplayName("es de un solo uso")
	void isSingleUse() {
		UUID id = propose("turn-1", Operation.CANCEL, Map.of("bookingId", "b-1"));

		assertThat(this.store.consume(id, TENANT, CONVERSATION, "turn-2")).isPresent();
		assertThat(this.store.consume(id, TENANT, CONVERSATION, "turn-3")).isEmpty();
	}

	@Test
	@DisplayName("reproponer el mismo payload reutiliza la propuesta de un turno anterior")
	void reusesProposalOfALaterTurn() {
		UUID first = propose("turn-1", Operation.CREATE, Map.of("serviceId", "srv-1"));

		UUID again = propose("turn-2", Operation.CREATE, Map.of("serviceId", "srv-1"));

		assertThat(again).isEqualTo(first);
		assertThat(this.jdbcTemplate.queryForObject("SELECT count(*) FROM ia.pending_action", Integer.class))
				.isEqualTo(1);
		assertThat(this.store.consume(again, TENANT, CONVERSATION, "turn-2")).isPresent();
	}

	@Test
	@DisplayName("un payload distinto crea una propuesta nueva")
	void differentPayloadsAreNotReused() {
		propose("turn-1", Operation.CREATE, Map.of("serviceId", "srv-1"));

		UUID other = propose("turn-2", Operation.CREATE, Map.of("serviceId", "srv-2"));

		assertThat(this.jdbcTemplate.queryForObject("SELECT count(*) FROM ia.pending_action", Integer.class))
				.isEqualTo(2);
		assertThat(other).isNotNull();
	}

	@Test
	@DisplayName("sin id se canjea la propuesta mas reciente de un turno anterior")
	void consumesLatestOfALaterTurn() {
		propose("turn-1", Operation.CREATE, Map.of("serviceId", "srv-1"));
		propose("turn-2", Operation.CREATE, Map.of("serviceId", "srv-2"));

		Optional<PendingActionStore.PendingAction> action = this.store.consumeLatest(Operation.CREATE, TENANT,
				CONVERSATION, "turn-3");

		assertThat(action).isPresent();
		assertThat(action.get().text("serviceId")).isEqualTo("srv-2");
		assertThat(this.jdbcTemplate.queryForObject("SELECT count(*) FROM ia.pending_action", Integer.class))
				.isEqualTo(1);
	}

	@Test
	@DisplayName("sin id no se canjea lo propuesto en el mismo turno")
	void latestRespectsTheSameTurnRule() {
		propose("turn-3", Operation.CREATE, Map.of("serviceId", "srv-1"));

		assertThat(this.store.consumeLatest(Operation.CREATE, TENANT, CONVERSATION, "turn-3")).isEmpty();
	}

	@Test
	@DisplayName("la operacion filtra la propuesta mas reciente")
	void latestIsScopedToTheOperation() {
		propose("turn-1", Operation.CANCEL, Map.of("bookingId", "b-1"));
		propose("turn-2", Operation.CREATE, Map.of("serviceId", "srv-1"));

		assertThat(this.store.consumeLatest(Operation.CANCEL, TENANT, CONVERSATION, "turn-3")).isPresent();
		Optional<PendingActionStore.PendingAction> create = this.store.consumeLatest(Operation.CREATE, TENANT,
				CONVERSATION, "turn-3");
		assertThat(create).isPresent();
		assertThat(create.get().text("serviceId")).isEqualTo("srv-1");
	}

	private UUID propose(String turnId, Operation operation, Map<String, Object> payload) {
		return propose(turnId, operation, payload, Instant.now().plusSeconds(600));
	}

	private UUID propose(String turnId, Operation operation, Map<String, Object> payload, Instant expiresAt) {
		return this.store.propose(TENANT, CONVERSATION, turnId, operation, payload, expiresAt);
	}

}
