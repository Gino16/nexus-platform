# Local development infrastructure

Docker Compose starts Kafka, Keycloak, Redis, the observability stack (Tempo, Loki, Prometheus, and Grafana),
and one PostgreSQL instance for each service. Start the Quarkus services separately with the Maven Wrapper
or deploy them into a local `kind` cluster via Helm.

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

## Redis & Observability (Tempo, Loki, Prometheus, Grafana)

- **Redis** listens on `localhost:6379` for `catalog-service` cache-aside reads (`CATALOG_CACHE_ENABLED`, `CATALOG_CACHE_TTL`).
- **Grafana Tempo** receives OpenTelemetry OTLP traces on `localhost:4317` (gRPC) and `localhost:4318` (HTTP), query API on `localhost:3200`.
- **Grafana Loki** receives OpenTelemetry OTLP HTTP logs on `localhost:3100/otlp` (configured in `devops/observability/loki.yaml` with TSDB `v13` and structured metadata enabled) and is linked bidirectionally with Tempo in Grafana.
- **Prometheus** listens on `http://localhost:9090` and scrapes `/q/metrics` from both `host.docker.internal:8080..8083` (local `quarkus:dev`) and `nexus-control-plane:30080..30083` (`kind` `NodePort` services).
- **Grafana** listens on `http://localhost:3000` with anonymous local admin access and pre-provisioned `Prometheus`, `Tempo`, `Loki`, and the `NEXUS Platform Overview` dashboard.

## Installing local Kubernetes tools

To run the four services in a local `kind` cluster instead of `quarkus:dev`, install `kubectl`, `kind`, and `helm`:

### Linux (`x86_64`)

```bash
# kubectl
curl -LO "https://dl.k8s.io/release/$(curl -L -s https://dl.k8s.io/release/stable.txt)/bin/linux/amd64/kubectl"
sudo install -o root -g root -m 0755 kubectl /usr/local/bin/kubectl
rm kubectl

# kind
curl -Lo ./kind https://kind.sigs.k8s.io/dl/v0.27.0/kind-linux-amd64
sudo install -o root -g root -m 0755 kind /usr/local/bin/kind
rm kind

# helm
curl https://raw.githubusercontent.com/helm/helm/main/scripts/get-helm-3 | bash

# Verify installations
kubectl version --client && kind version && helm version
```

### macOS (Homebrew)

```bash
brew install kubectl kind helm
```

### Windows (Winget)

```powershell
winget install Kubernetes.kubectl Kubernetes.kind Helm.Helm
```

## Kubernetes & Helm

The Helm chart lives under `devops/helm/nexus-platform` and defaults to the public GHCR images (`ghcr.io/gino16/nexus-*`):

```bash
helm lint --strict devops/helm/nexus-platform
helm template nexus devops/helm/nexus-platform
```

For a hybrid local `kind` deployment connected to the Docker Compose network (`devops_default`):

```bash
kind create cluster --name nexus --config ./devops/helm/kind-config.yaml
docker network connect devops_default nexus-control-plane
helm upgrade --install nexus ./devops/helm/nexus-platform \
  -f ./devops/helm/nexus-platform/values-local.yaml \
  -n nexus --create-namespace
```

`values-local.yaml` configures `imagePullPolicy: Always`, `NodePort` (`30080..30083`), Kafka's internal listener (`kafka:29092`), and `QUARKUS_OIDC_TOKEN_ISSUER: "any"` so both Postman (`localhost:8180`) and M2M (`keycloak:8080`) JWTs are accepted while keeping RS256 signature verification active. Override placeholder passwords and `ORDER_OIDC_CLIENT_SECRET` before deploying to a shared cluster.

To tear down the local cluster:

```bash
helm uninstall nexus -n nexus
kind delete cluster --name nexus
```
