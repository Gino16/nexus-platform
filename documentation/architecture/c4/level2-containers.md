# C4 Level 2 — Local containers

The diagram shows the implemented platform architecture. Docker Compose runs PostgreSQL, Kafka, Keycloak, Redis, and the observability stack (Tempo, Loki, Prometheus, and Grafana). The four Quarkus services run via the Maven Wrapper or in local Kubernetes (`kind` + Helm pulling from GHCR). [Local setup](../../../devops/README.md)

```mermaid
flowchart TB
    customer["Customer"]
    admin["Administrator"]

    subgraph services["NEXUS services"]
        catalog["Catalog Service<br/>Quarkus (:8080)"]
        order["Order Service<br/>Quarkus (:8082)<br/>Checkout and notification consumer"]
        inventory["Inventory Service<br/>Quarkus (:8081)"]
        payment["Payment Service<br/>Quarkus (:8083)<br/>Simulated authorizations"]
    end

    subgraph identity["Identity"]
        keycloak["Keycloak<br/>OAuth2 / OIDC (nexus realm)"]
    end

    subgraph cache["Cache"]
        redis[("Redis Cache")]
    end

    subgraph messaging["Messaging"]
        kafka[("Apache Kafka")]
    end

    subgraph persistence["PostgreSQL"]
        dbcatalog[("Catalog DB")]
        dborder[("Orders and outbox")]
        dbinventory[("Inventory DB")]
        dbpayment[("Payment authorizations")]
    end

    subgraph observability["Observability"]
        tempo["Grafana Tempo<br/>OTLP Traces (:4317)"]
        loki["Grafana Loki<br/>OTLP Logs (:3100/otlp)"]
        prometheus["Prometheus<br/>Metrics (/q/metrics)"]
        grafana["Grafana (:3000)<br/>Dashboards and Explore"]
    end

    customer -->|"Authenticate (JWT)"| keycloak
    admin -->|"Authenticate (JWT)"| keycloak
    customer -->|"Browse active products"| catalog
    customer -->|"Submit and read own orders"| order
    admin -->|"Manage products"| catalog
    admin -->|"Manage stock"| inventory
    admin -->|"Read all orders"| order

    order -->|"Request M2M token (ORDER_SERVICE)"| keycloak
    order -->|"HTTP · Read active products and prices"| catalog
    order -->|"HTTP · Reserve, confirm or release stock (M2M JWT)"| inventory
    order -->|"Publish payment requests and terminal events"| kafka
    kafka -->|"Deliver payment results and terminal events"| order
    kafka -->|"Deliver payment requests"| payment
    payment -->|"Publish simulated results"| kafka

    catalog --> redis
    catalog --> dbcatalog
    order --> dborder
    inventory --> dbinventory
    payment --> dbpayment

    services -->|"OTLP gRPC traces"| tempo
    services -->|"OTLP HTTP logs"| loki
    prometheus -->|"Scrape /q/metrics"| services
    grafana --> tempo
    grafana --> loki
    grafana --> prometheus
```

The order service logs terminal events through its notification consumer. Keycloak OIDC authentication, role enforcement (`CUSTOMER`, `ADMIN`, `ORDER_SERVICE`), and order ownership checks are implemented across catalog, inventory, and order services. [Order flow](../integrations/order-flow.md) · [ADR 005](../adr/ADR-005-Identity-Access-Management.md)
