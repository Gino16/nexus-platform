# NEXUS — Cloud-Native Commerce Platform

NEXUS is an educational portfolio project demonstrating the design, implementation, and integration of a cloud-native, API-first commerce platform using **Java 21**, **Quarkus**, **Hexagonal Architecture**, **PostgreSQL**, **Apache Kafka**, and **Keycloak (OAuth2/OIDC)**.

> **Scope note:** This is a portfolio/learning system, not a commercial production application. Payments are **simulated** (in `PEN`) and no real financial transactions are performed. See [Software Requirements](documentation/requirements.md) for the full MVP scope.

---

## Architecture & Engineering Highlights

- **Maven Multi-Module Monorepo** ([ADR-001](documentation/architecture/adr/ADR-001-Monorepo.md)) with shared Maven Wrapper (`mvnw` / `mvnw.cmd`).
- **Hexagonal Architecture (Ports & Adapters)** ([ADR-002](documentation/architecture/adr/ADR-002-Hexagonal-architecture.md)): domain and application logic stay independent of Quarkus, Panache, JPA, HTTP, and Kafka.
- **Database per Microservice** ([ADR-003](documentation/architecture/adr/ADR-003-Microservices-data-ownership.md)): each service owns its own PostgreSQL database and Flyway migrations.
- **Contract-First APIs**: Documented OpenAPI 3 specs (`src/main/openapi/*.yaml`) generate JAX-RS interfaces and DTOs at build time; Kafka payment events are documented in AsyncAPI 3 (`documentation/architecture/integrations/payment-events.yaml`).
- **Resilient Service-to-Service HTTP**: `order-service` calls `catalog-service` and `inventory-service` through Quarkus REST Client with externalized Resilience4j retries and circuit breakers (`application.yml`).
- **Identity & Access Management ([ADR-005](documentation/architecture/adr/ADR-005-Identity-Access-Management.md))**: Keycloak (`nexus` realm) issues OAuth2/OIDC JWTs validated statelessly via JWKS in `quarkus-oidc`; `order-service` authenticates M2M calls to `inventory-service` with `client_credentials` (`@OidcClientFilter`, role `ORDER_SERVICE`) and enforces order ownership by JWT `sub`.
- **Observability Base**: Structured JSON logging across all four services (`quarkus-logging-json`, toggleable via `LOG_JSON=false`) and end-to-end `X-Correlation-Id` propagation through HTTP filters, REST clients, scheduler MDC, and Kafka headers.
- **Event-Driven Integration, Saga & Transactional Outbox** ([ADR-004](documentation/architecture/adr/ADR-004-Event-driven-architecture.md), [ADR-006](documentation/architecture/adr/ADR-006-Saga-pattern.md), [ADR-007](documentation/architecture/adr/ADR-007-Transactional-outboox.md)):
  - Checkout snapshots active product prices from Catalog over HTTP, reserves/confirms/releases stock in Inventory over HTTP (idempotently by `orderId`), and coordinates simulated payments and terminal order notifications (`OrderConfirmed` / `OrderRejected`) asynchronously via Kafka with retry topics and dead-letter queues.
  - See [Order Flow](documentation/architecture/integrations/order-flow.md) and [C4 Level 2 Containers](documentation/architecture/c4/level2-containers.md).

---

## Services Overview

| Service | HTTP Port | PostgreSQL Port | Responsibility | Details |
| --- | --- | --- | --- | --- |
| `catalog-service` | `8080` | `5432` (`nexus_catalog`) | Product catalog CRUD, filtering, and pagination | [README](services/catalog-service/README.md) |
| `inventory-service` | `8081` | `5433` (`nexus_inventory`) | Stock registration, adjustments, and atomic idempotent reservations | [README](services/inventory-service/README.md) |
| `order-service` | `8082` | `5434` (`nexus_order`) | Order submission, paginated listing, checkout saga orchestration, outbox, and notification consumer | [README](services/order-service/README.md) |
| `payment-service` | Kafka only | `5435` (`nexus_payment`) | Simulated payment authorization (`APPROVED` / `DECLINED`) in PEN | [README](services/payment-service/README.md) |

---

## Prerequisites

- **Java 21** (JDK 21+) — verify with `java -version`
- **Docker** and **Docker Compose** (v2) — for local PostgreSQL instances and Apache Kafka
- **Maven is NOT required** — use the included root Maven Wrapper (`./mvnw` on Linux/macOS, `.\mvnw.cmd` on Windows)
- *(Optional)* **Python 3** — to run the end-to-end integration scripts (`test_inventory.py`, `test_checkout.py`)
- *(Optional)* **Postman** — import [postman.json](postman.json) to test endpoints manually

---

## Running Locally

### 1. Clone the repository and prepare environment variables

**Linux / macOS:**
```bash
cp devops/.env.example .env
```

**Windows (PowerShell):**
```powershell
Copy-Item devops\.env.example .env
```

> The sample credentials in `devops/.env.example` are for local development only. `.env` is ignored by Git.

### 2. Start local infrastructure (PostgreSQL x4 + Kafka + Keycloak)

```bash
docker compose -f devops/compose.yaml up -d --wait
```

This starts:
- `catalog-postgres` (`localhost:5432`)
- `inventory-postgres` (`localhost:5433`)
- `order-postgres` (`localhost:5434`)
- `payment-postgres` (`localhost:5435`)
- `kafka` in KRaft mode (`localhost:9092`)
- `keycloak` (`localhost:8180`, realm `nexus` auto-imported from `devops/keycloak/nexus-realm.json`)

### Authentication & Roles (Keycloak)

| Username | Password | Role | Access |
| --- | --- | --- | --- |
| `admin` | `admin123` | `ADMIN` | Manage catalog products and stock, inspect reservations and all orders |
| `customer1` | `customer123` | `CUSTOMER` | Browse active products, submit orders, view only own orders |
| `customer2` | `customer123` | `CUSTOMER` | Second customer for verifying cross-customer isolation (`403`) |

> The service client `nexus-order-service` uses `client_credentials` to obtain an M2M token with role `ORDER_SERVICE` for reservation calls to `inventory-service`.

Obtain an access token locally:

```bash
curl -s -X POST http://localhost:8180/realms/nexus/protocol/openid-connect/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=password&client_id=nexus-api&username=admin&password=admin123"
```

### 3. Start the four Quarkus services

Open **4 separate terminals** at the repository root (each service uses a distinct JDWP debug port):

**Linux / macOS:**
```bash
# Terminal 1 — Catalog (port 8080)
./mvnw -pl services/catalog-service quarkus:dev

# Terminal 2 — Inventory (port 8081)
./mvnw -pl services/inventory-service quarkus:dev -Ddebug=5006

# Terminal 3 — Order (port 8082)
./mvnw -pl services/order-service quarkus:dev -Ddebug=5007

# Terminal 4 — Payment (Kafka worker)
./mvnw -pl services/payment-service quarkus:dev -Ddebug=5008
```

**Windows (PowerShell):**
```powershell
# Terminal 1 — Catalog (port 8080)
.\mvnw.cmd -pl services/catalog-service quarkus:dev

# Terminal 2 — Inventory (port 8081)
.\mvnw.cmd -pl services/inventory-service quarkus:dev -Ddebug=5006

# Terminal 3 — Order (port 8082)
.\mvnw.cmd -pl services/order-service quarkus:dev -Ddebug=5007

# Terminal 4 — Payment (Kafka worker)
.\mvnw.cmd -pl services/payment-service quarkus:dev -Ddebug=5008
```

Flyway runs each service's SQL migrations automatically at startup.

### 4. Stop local infrastructure

```bash
docker compose -f devops/compose.yaml down
```

Add `-v` if you also want to wipe the local PostgreSQL and Kafka volumes.

---

## Testing

### Unit tests (no Docker required)

Run all unit tests across the monorepo:

```bash
# Linux / macOS
./mvnw test

# Windows (PowerShell)
.\mvnw.cmd test
```

Run tests for a single service (e.g., `order-service`):

```bash
./mvnw -pl services/order-service test
```

### End-to-end integration scripts (requires Docker Compose + all 4 services running)

```bash
python3 services/inventory-service/src/test/integration/test_inventory.py
python3 services/order-service/src/test/integration/test_checkout.py
```

### Inspect Kafka terminal order events

```bash
docker compose -f devops/compose.yaml exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:29092 --topic nexus.orders.events.v1 --from-beginning \
  --property print.key=true --timeout-ms 5000
```

---

## Documentation

- [Software Requirements](documentation/requirements.md)
- [Project Context](documentation/PROJECT_CONTEXT.md)
- [Local Infrastructure Guide](devops/README.md)
- [Order Flow Diagram](documentation/architecture/integrations/order-flow.md)
- [Payment Kafka Contract](documentation/architecture/integrations/payment-events.yaml)
- [Architecture Decision Records (ADRs)](documentation/architecture/adr/)
- [C4 Architecture Diagrams](documentation/architecture/c4/)

---

## Roadmap / Next Milestones

- [x] **Identity & Access Management ([ADR-005](documentation/architecture/adr/ADR-005-Identity-Access-Management.md)):** Keycloak integration (OAuth2/OIDC), `CUSTOMER` / `ADMIN` / `ORDER_SERVICE` role enforcement, M2M client credentials, and order ownership validation.
- [x] **CI Pipeline:** GitHub Actions workflow (`.github/workflows/ci.yml`) to build all services, run automated unit tests, and validate Python/JSON contracts.
- [x] **Observability (MVP base):** Structured JSON logs (`quarkus-logging-json`) and `X-Correlation-Id` propagation across HTTP, REST Client, scheduler, and Kafka.
- [ ] **Observability (Post-MVP):** OpenTelemetry distributed tracing, Prometheus metrics, and Grafana dashboards.
- [ ] **Cloud Deployment:** Kubernetes manifests and Helm charts (JVM and native Dockerfiles are ready in all four services).
