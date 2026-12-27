# NEXUS project context

Use this document to resume work in a new Codex chat or on another development machine. The repository and its current files remain the source of truth.

## Product goal

NEXUS is an educational portfolio project demonstrating a cloud-native commerce platform through an end-to-end API-based MVP. It is not a real business, commercial product, or production system. Payments are simulated only; no real monetary transactions are in scope. The planned capabilities include catalog, inventory, orders, identity, event-driven processing, and notifications. See `requirements.md` for the baseline scope.

## Architecture and working agreements

- Maven monorepo; Java 21 and Quarkus 3.40.1.2.
- Hexagonal architecture. Keep business/domain types framework-independent.
- Contract-first HTTP APIs: OpenAPI is the source of truth; generated code is build output and must not be edited directly.
- Catalog, inventory, orders, and payments each own a PostgreSQL database and use Panache in their persistence adapters.
- Docker Compose runs the four local databases, Kafka, and Keycloak. Start the Quarkus services separately with the root Maven Wrapper.
- Unit tests: JUnit 5, Mockito `@Mock` / `@InjectMocks`, AAA. Prefer YAGNI and DRY.
- Root `AGENTS.md` carries the instructions Codex should follow when opening this repository.

## Current implementation

All four services follow a consistent hexagonal package structure (`domain.model`, `domain.exception`, `application.port.in`, `application.port.out`, `application.usecase`, `infrastructure.adapter.in.*`, `infrastructure.adapter.out.*`, and `infrastructure.config`) with dedicated persistence mappers, documented OpenAPI/AsyncAPI contracts, and `src/main/docker/Dockerfile.*` definitions for JVM and native builds.

### Catalog service

- Application use cases and ports support creating and updating products, looking up active products by ID, and listing active products with filters and pagination.
- PostgreSQL persistence is implemented with a Panache repository, persistence entity, and mapper.
- Flyway manages the schema migration.
- `devops/compose.yaml` provisions local PostgreSQL.
- `src/main/openapi/catalog-api.yaml` defines `POST /products`, `GET /products`, and `GET` and `PUT` on `/products/{productId}` under `/api/v1`.
- Maven uses OpenAPI Generator to generate a JAX-RS API interface and request/response DTOs into `target/generated-sources/openapi`; Build Helper adds those files to compilation.
- Root Maven Wrapper files (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`) let the project build without a separately installed Maven.

`ProductsResource` implements the generated `ProductsApi` and maps between the generated DTOs and the catalog use cases. `CatalogUseCaseConfiguration` wires the use cases to the persistence port through CDI producers. The REST adapter exposes only active products on reads and uses `ApiExceptionMapper` to return the OpenAPI `ErrorResponse` for catalog errors.

### Inventory service

`services/inventory-service` registers, reads, and adjusts stock. It can reserve all lines of an order
atomically and release or confirm the reservation. Reservations are keyed by order ID so retries do
not change stock twice. The service runs locally on port 8081 and uses its own PostgreSQL database
on port 5433. Catalog prices and inventory reservations are integrated with the local order flow.
See the [inventory service README](../services/inventory-service/README.md).

### Order service

`services/order-service` stores price snapshots and coordinates inventory and simulated payment.
It exposes `PUT /api/v1/orders/{orderId}`, `GET /api/v1/orders/{orderId}`, and paginated
`GET /api/v1/orders` (with optional `customerId` and `status` filters).
Checkout uses Quarkus REST Client with externalized Resilience4j retries and circuit breakers
(`nexus.resilience.*` in `application.yml`) to read catalog prices and to reserve, confirm, or
release inventory. A background scheduler advances persisted orders, and a transactional outbox
records payment requests and terminal events for Kafka publication. A consumer in the order service
logs `OrderConfirmed` and `OrderRejected`.
The checkout startup instructions and integration tests are in the [order service README](../services/order-service/README.md).

### Payment service

`services/payment-service` receives authorization requests over Kafka and simulates the requested
`APPROVED` or `DECLINED` outcome in PEN. It persists one authorization per order ID in its own database
and publishes the result back to Kafka. [Payment service README](../services/payment-service/README.md)

### Identity and access control

Keycloak OAuth2/OIDC authentication and role-based authorization are implemented ([ADR 005](architecture/adr/ADR-005-Identity-Access-Management.md)):

- `devops/compose.yaml` runs Keycloak on port `8180` and auto-imports `devops/keycloak/nexus-realm.json` (realm `nexus`, roles `CUSTOMER`, `ADMIN`, and `ORDER_SERVICE`, public client `nexus-api`, confidential M2M client `nexus-order-service`, and demo users `admin`, `customer1`, and `customer2`).
- `catalog-service`, `inventory-service`, and `order-service` use `quarkus-oidc` (`application-type: service`) for stateless JWT validation via JWKS.
- `order-service` uses `quarkus-rest-client-oidc-filter` (`@OidcClientFilter` on `InventoryRestClient`) to obtain `client_credentials` tokens (`ORDER_SERVICE`) for calls to `inventory-service`.
- `PUT /api/v1/orders/{orderId}` keeps `customerId` in the request body for traceability and enforces that it matches the JWT `sub` claim.
- `GET /api/v1/orders/{orderId}` and `GET /api/v1/orders` enforce customer ownership (customers can only access their own orders; `ADMIN` can inspect any order).

### CI and observability base

- `.github/workflows/ci.yml` defines a 3-job CI/CD pipeline:
  - `build-and-test`: compiles all services, runs `sh ./mvnw test`, and validates Python integration scripts and JSON assets (`devops/keycloak/nexus-realm.json`, `devops/observability/grafana/dashboards/nexus-overview.json`, and `postman.json`).
  - `helm-lint`: runs `helm lint --strict` (default, `values-local.yaml`, and Ingress/HPA enabled) and `helm template`.
  - `docker-images`: parallel matrix across the four services packaging `Dockerfile.jvm` with Docker Buildx layer caching and publishing `ghcr.io/gino16/nexus-*` (`sha-<commit>` and `latest`) to GHCR on pushes to `main`/`master`.
- All four services include `quarkus-logging-json` (`LOG_JSON`, default `true`) and emit `correlationId` and `orderId` MDC fields.
- `X-Correlation-Id` propagates end to end via JAX-RS `CorrelationIdFilter` (catalog, inventory, order), `CorrelationIdClientFilter` on `CatalogRestClient` / `InventoryRestClient`, `OrderProcessingScheduler` MDC binding, and Kafka headers in `order-service` and `payment-service`.

### Post-MVP cloud-native additions

- **OpenTelemetry, Loki, Tempo, Prometheus, Health & Grafana**: all four services include `quarkus-opentelemetry` (OTLP gRPC traces to Tempo `4317` and OTLP HTTP `http/protobuf` logs via `quarkus.otel.logs.enabled: true` to Loki `3100/otlp`), `quarkus-micrometer-registry-prometheus` (`/q/metrics`), and `quarkus-smallrye-health` (`/q/health/live`, `/q/health/ready`). `payment-service` exposes HTTP on `PAYMENT_HTTP_PORT` (default `8083`) for metrics and health probes. `devops/compose.yaml` provisions Tempo, Loki (`grafana/loki:3.4.2`, `devops/observability/loki.yaml`), Prometheus (scraping both `host.docker.internal:8080..8083` and `nexus-control-plane:30080..30083`), and Grafana with bidirectional Loki ↔ Tempo linking and the `NEXUS Platform Overview` dashboard (`devops/observability/grafana/dashboards/nexus-overview.json`).
- **Redis cache (`catalog-service`)**: `CachedProductRepository` implements `ProductRepository` as a fail-safe cache-aside decorator over `PostgresProductRepository` (`@Typed(PostgresProductRepository.class)`), caching by product ID with configurable TTL (`CATALOG_CACHE_TTL`), evicting on updates, and falling back to PostgreSQL if Redis fails.
- **Kubernetes + Helm**: `devops/helm/nexus-platform` provides Deployments (non-root, health probes, Prometheus annotations, defaulting to `ghcr.io/gino16/nexus-*`), Services (`ClusterIP` by default, `NodePort` in `values-local.yaml`), ConfigMap (including `OTEL_EXPORTER_OTLP_LOGS_ENDPOINT` and optional `QUARKUS_OIDC_TOKEN_ISSUER`), Secret, and optional Ingress and HPA. `devops/helm/values-local.yaml` (`imagePullPolicy: Always`, `NodePort` `30080..30083`, `kafka:29092`, `oidcTokenIssuer: "any"`) and `devops/helm/kind-config.yaml` support hybrid local `kind` deployments.

## Useful commands

From the repository root on Linux:

```bash
./mvnw -pl services/catalog-service compile -DskipTests
cp devops/.env.example .env
docker compose -f devops/compose.yaml up -d
./mvnw -pl services/catalog-service quarkus:dev
```

The first command generates the OpenAPI Java sources and compiles them. Do not commit generated `target` output. No test suite was run during the OpenAPI generation/Wrapper setup step.

## Resume prompt

The MVP and core cloud-native portfolio milestones (security, Redis cache-aside, full Grafana/Tempo/Loki/Prometheus observability, GHCR CI/CD, and local `kind` + Helm deployment) are complete. Open this repository and ask the agent to read `AGENTS.md`, `documentation/PROJECT_CONTEXT.md`, and the relevant ADRs before extending the platform. Preserve the existing hexagonal boundaries and contract-first OpenAPI workflow.
