-- ============================================================================
-- TEMK-ChatBot-MultiTenant - conocimiento del negocio para RAG (Fase 4, ADR 0024/0028)
-- PostgreSQL + pgvector en el esquema propio `ia` (R6): el chatbot no indexa la
-- base del backend ni MongoDB. Solo documentos de politicas/FAQ/guias; nunca
-- precios, stock, disponibilidad ni citas (esos salen de las herramientas).
--
-- Dimension fija 1536: el proveedor cloud (`text-embedding-3-small`) devuelve
-- 1536; el local (`nomic-embed-text`) devuelve 768 y el codigo lo rellena con
-- ceros hasta 1536 (la similitud de coseno no cambia). Un solo proveedor por
-- despliegue; cambiar de modelo exige reindexar (ADR 0028).
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE ia.knowledge_document (
    id              UUID PRIMARY KEY,
    tenant_id       VARCHAR(64) NOT NULL,
    title           TEXT NOT NULL,
    source          TEXT NOT NULL,
    source_type     VARCHAR(32) NOT NULL,
    version         VARCHAR(32) NOT NULL,
    language        VARCHAR(8) NOT NULL,
    checksum        VARCHAR(64) NOT NULL,
    effective_from  DATE,
    effective_to    DATE,
    metadata        JSONB NOT NULL DEFAULT '{}',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE ia.knowledge_document IS
    'Documento fuente del RAG (politicas, FAQ, guias). tenant_id obligatorio (R5).';

CREATE UNIQUE INDEX knowledge_document_tenant_source_idx
    ON ia.knowledge_document (tenant_id, source);

CREATE TABLE ia.knowledge_chunk (
    id              UUID PRIMARY KEY,
    document_id     UUID NOT NULL REFERENCES ia.knowledge_document(id) ON DELETE CASCADE,
    tenant_id       VARCHAR(64) NOT NULL,
    chunk_index     INT NOT NULL,
    content         TEXT NOT NULL,
    token_count     INT NOT NULL,
    embedding       vector(1536) NOT NULL,
    metadata        JSONB NOT NULL DEFAULT '{}',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE ia.knowledge_chunk IS
    'Fragmento indexado del documento. embedding con relleno de ceros a 1536 (ADR 0028).';

CREATE UNIQUE INDEX knowledge_chunk_document_chunk_idx
    ON ia.knowledge_chunk (document_id, chunk_index);

CREATE INDEX knowledge_chunk_tenant_idx
    ON ia.knowledge_chunk (tenant_id);

CREATE INDEX knowledge_chunk_embedding_idx
    ON ia.knowledge_chunk USING hnsw (embedding vector_cosine_ops);
