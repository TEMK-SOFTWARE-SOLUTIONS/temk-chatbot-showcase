-- ============================================================================
-- TEMK-ChatBot-MultiTenant - acciones pendientes de confirmacion (Fase 2, ADR 0008)
-- Escrituras por chat: la herramienta propone y guarda el resumen; solo un turno
-- POSTERIOR puede confirmarlo y ejecutarlo. Asi la confirmacion es una decision
-- del codigo, no una instruccion del prompt, y un reintento del modelo en el
-- mismo turno no escribe dos veces.
--
-- Tabla propia del esquema `ia` (R6); tenant y conversacion son obligatorios (R5).
-- ============================================================================

CREATE TABLE ia.pending_action (
    id              UUID PRIMARY KEY,
    tenant_id       VARCHAR(64) NOT NULL,
    conversation_id VARCHAR(255) NOT NULL,
    turn_id         VARCHAR(64) NOT NULL,
    operation       VARCHAR(32) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ NOT NULL
);

CREATE INDEX pending_action_conversation_idx
    ON ia.pending_action (tenant_id, conversation_id, created_at DESC);
