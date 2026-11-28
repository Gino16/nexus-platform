# C4 Level 2 — Local containers

The diagram shows the implemented local checkout flow. Docker Compose runs PostgreSQL and Kafka. The four Quarkus services run separately through the Maven Wrapper. [Local setup](../../../devops/README.md)

```mermaid
flowchart TB
    customer["Customer"]
    admin["Administrator"]

    subgraph services["NEXUS services"]
        catalog["Catalog Service<br/>Quarkus"]
        order["Order Service<br/>Quarkus<br/>Checkout and notification consumer"]
        inventory["Inventory Service<br/>Quarkus"]
        payment["Payment Service<br/>Quarkus<br/>Simulated authorizations"]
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

    customer -->|"Browse active products"| catalog
    customer -->|"Submit and read orders"| order
    admin -->|"Manage products"| catalog
    admin -->|"Manage stock"| inventory
    admin -->|"Read orders"| order

    order -->|"HTTP · Read active products and prices"| catalog
    order -->|"HTTP · Reserve, confirm or release stock"| inventory
    order -->|"Publish payment requests and terminal events"| kafka
    kafka -->|"Deliver payment results and terminal events"| order
    kafka -->|"Deliver payment requests"| payment
    payment -->|"Publish simulated results"| kafka

    catalog --> dbcatalog
    order --> dborder
    inventory --> dbinventory
    payment --> dbpayment

```

The order service logs terminal events through its notification consumer. Keycloak authentication, role enforcement, and order ownership checks are pending. [Order flow](../integrations/order-flow.md) · [ADR 005](../adr/ADR-005-Identity-Access-Management.md)
