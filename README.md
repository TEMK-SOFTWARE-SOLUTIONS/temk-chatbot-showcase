# TEMK ChatBot — Multi-tenant AI Agent Service (Showcase)

[![Java 21](https://img.shields.io/badge/Java-21-orange?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot 4](https://img.shields.io/badge/Spring_Boot-4-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring AI](https://img.shields.io/badge/Spring_AI-2.0-6DB33F?logo=spring&logoColor=white)](https://spring.io/projects/spring-ai)
[![PostgreSQL pgvector](https://img.shields.io/badge/PostgreSQL-pgvector-4169E1?logo=postgresql&logoColor=white)](https://github.com/pgvector/pgvector)
[![Docker](https://img.shields.io/badge/Docker-ready-2496ED?logo=docker&logoColor=white)](https://www.docker.com/)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](./LICENSE)

A production-inspired, **multi-tenant AI agent service** that acts as the conversational "brain" for a business platform while keeping the system of record in the existing backend.

> **This is a sanitized public showcase.** Client-specific knowledge, prompts, internal docs and production configuration were removed. It is intended to demonstrate architecture and engineering decisions, not to run a specific customer deployment.

## Why this exists

Most teams bolt an LLM onto an existing product and end up with a second source of truth. This service separates concerns:

- The **business backend** owns data and logic (bookings, prices, stock, payments).
- The **agent service** owns conversation, retrieval, tool-calling, memory and evaluation.
- They communicate over a narrow internal HTTP contract with their own keys.

## Architecture

```mermaid
flowchart LR
    U["Customer (web / messaging)"] --> W["Channel adapter"]
    W --> A["Agent service<br/>Spring Boot 4 + Spring AI"]
    A -->|tool calls| B["Business backend<br/>system of record"]
    A -->|RAG| V[("PostgreSQL + pgvector")]
    A -->|memory / turn log| D[("PostgreSQL schema ia")]
    A -->|LLM| L["LLM provider<br/>tool-calling model"]
    B --> A
```

## Features

- **Tool-calling agents** with a typed tool profile per tenant/vertical.
- **RAG** over private domain knowledge using `pgvector` (disabled by default; configurable).
- **Conversation memory** and turn logging for audits and evaluation.
- **Multi-tenant by deployment**: identity, vertical, city, language, currency and prompt are configuration, not code.
- **Security**: OAuth2 resource server, internal API keys per direction, turn tokens, cost guard.
- **Operability**: actuator health/info, Flyway migrations, Docker images.
- **Quality**: unit, contract and integration tests with Testcontainers and WireMock (no real LLM calls in CI).

## Stack

- Java 21, Spring Boot 4, Spring AI 2.0
- Spring Security OAuth2 Resource Server, Spring JDBC, Flyway
- PostgreSQL 15 + pgvector
- Testcontainers, WireMock, JUnit
- Docker / Docker Compose

## Run locally

```bash
cp .env.example .env        # fill values; never commit .env
docker compose up -d        # PostgreSQL + pgvector for development
./mvnw spring-boot:run
# health: http://localhost:8080/actuator/health
```

## Test

```bash
./mvnw -B verify
```

## Configuration

Business identity and behavior are configured via environment variables (`IA_TENANT_*`, `IA_AGENT_TOOLS_PROFILE`, `IA_HANDOFF_PROFILE`). No customer names or assumptions live in the code.

## License

Apache-2.0 — see [LICENSE](./LICENSE). Copyright 2026 TEMK Software Solutions.

## About TEMK Software Solutions

We build web platforms, e-commerce and applied-AI agents for LATAM businesses. Contact: **juan@temk.dev** · [GitHub org](https://github.com/TEMK-SOFTWARE-SOLUTIONS)
