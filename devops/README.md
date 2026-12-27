# Local development infrastructure

Docker Compose starts Kafka, Keycloak, and one PostgreSQL instance for each service. Start the
Quarkus services separately with the Maven Wrapper.

## Start local infrastructure

From the repository root, copy the sample environment file and start the infrastructure.

```bash
cp devops/.env.example .env
docker compose -f devops/compose.yaml up -d --wait
```

Catalog PostgreSQL listens on `localhost:5432` and uses the `catalog-postgres-data` volume.
Inventory PostgreSQL listens on `localhost:5433` and uses the `inventory-postgres-data` volume.
Each database has its own readiness check.

The sample credentials are for local development only. Do not reuse them in deployed
environments. The `.env` file is ignored by Git.

## Run the catalog service

After PostgreSQL is healthy, run the service in dev mode from the repository root:

```bash
./mvnw -pl services/catalog-service quarkus:dev
```

Flyway applies versioned migrations from `src/main/resources/db/migration` at startup.


## Run the inventory service

From the repository root:

```bash
docker compose -f devops/compose.yaml up -d --wait inventory-postgres
./mvnw -pl services/inventory-service quarkus:dev
```

The inventory API listens on `http://localhost:8081/api/v1`. Flyway creates the inventory tables at startup.
If you change the database port, name, or credentials, set `INVENTORY_DB_URL`, `INVENTORY_DB_USERNAME`,
and `INVENTORY_DB_PASSWORD` in the environment used to start Quarkus.
See the [inventory service README](../services/inventory-service/README.md) for the reservation flow.

## Run the local checkout flow

Order PostgreSQL listens on `localhost:5434` and uses the `order-postgres-data` volume.
See the [order service README](../services/order-service/README.md) for the checkout startup
commands, order API, and end-to-end test.

Kafka runs in KRaft mode and listens on `localhost:9092` for applications started on the host.
The [order service README](../services/order-service/README.md#kafka-terminal-events) describes the
terminal events and how to inspect the topic.

Payment PostgreSQL listens on `localhost:5435` and uses the `payment-postgres-data` volume.

## Keycloak (OAuth2/OIDC)

Keycloak listens on `http://localhost:8180` and auto-imports the `nexus` realm from
`devops/keycloak/nexus-realm.json` at startup:

- **Demo users** (via public client `nexus-api`): `admin`/`admin123` (`ADMIN`),
  `customer1`/`customer123` (`CUSTOMER`), and `customer2`/`customer123` (`CUSTOMER`).
- **M2M service client**: confidential client `nexus-order-service` (`client_credentials`, role
  `ORDER_SERVICE`) used by `order-service` when calling `inventory-service`.

Obtain an access token for manual testing:

```bash
curl -s -X POST http://localhost:8180/realms/nexus/protocol/openid-connect/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=password&client_id=nexus-api&username=admin&password=admin123"
```

## Redis & Observability (Tempo, Prometheus, Grafana)

- **Redis** listens on `localhost:6379` for `catalog-service` cache-aside reads (`CATALOG_CACHE_ENABLED`, `CATALOG_CACHE_TTL`).
- **Grafana Tempo** receives OpenTelemetry OTLP traces on `localhost:4317` (gRPC) and `localhost:4318` (HTTP), query API on `localhost:3200`.
- **Prometheus** listens on `http://localhost:9090` and scrapes `/q/metrics` from ports `8080`, `8081`, `8082`, and `8083` (`payment-service`).
- **Grafana** listens on `http://localhost:3000` with anonymous local admin access and pre-provisioned `Prometheus`, `Tempo`, and the `NEXUS Platform Overview` dashboard.

## Kubernetes & Helm

The Helm chart lives under `devops/helm/nexus-platform`:

```bash
helm lint devops/helm/nexus-platform
helm template nexus devops/helm/nexus-platform
helm upgrade --install nexus devops/helm/nexus-platform -n nexus --create-namespace
```

Override placeholder passwords and `ORDER_OIDC_CLIENT_SECRET` before deploying to a shared cluster.
