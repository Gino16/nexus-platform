# Inventory service

Inventory owns stock and reservations in its own PostgreSQL database. Register stock using the UUID of
a catalog product. During checkout, the order service calls the inventory API to reserve stock, confirm
the reservation after simulated payment approval, or release it after a decline. [Order flow](../../documentation/architecture/integrations/order-flow.md)

Run the service using the [local infrastructure guide](../../devops/README.md). Import
[the OpenAPI contract](src/main/openapi/inventory-api.yaml) into Postman and use
`http://localhost:8081/api/v1` as the base URL.

| Operation | Method and path | Body |
| --- | --- | --- |
| Register stock | `POST /stocks` | `{"productId":"<uuid>","quantity":10}` |
| Read stock | `GET /stocks/{productId}` | |
| Adjust available stock | `POST /stocks/{productId}/adjustments` | `{"delta":-2}` |
| Reserve stock for an order | `PUT /reservations/{orderId}` | `{"lines":[{"productId":"<uuid>","quantity":2}]}` |
| Read a reservation | `GET /reservations/{orderId}` | |
| Release reserved stock | `PUT /reservations/{orderId}/release` | |
| Confirm stock consumption | `PUT /reservations/{orderId}/confirm` | |

An adjustment affects only available units. A reservation accepts up to 100 distinct products. A reservation moves units from available to reserved
for every line in one transaction. A release returns those units to available stock. A confirmation
consumes them from reserved stock. Use release after payment rejection and confirmation after
payment approval.

A retry with the same order ID and product quantities returns the existing reservation, regardless
of line order. Repeating a release or confirmation returns the current state. A different set of
lines or a conflicting transition returns `409`. If any line is missing stock or requests more than
is available, the entire reservation rolls back.

## Security

All endpoints require a Keycloak OAuth2/OIDC Bearer JWT (`quarkus-oidc`, realm `nexus`):

- `/stocks/**` (`POST /stocks`, `GET /stocks/{productId}`, `POST /stocks/{productId}/adjustments`)
  requires the `ADMIN` role.
- `/reservations/**` (`PUT /reservations/{orderId}`, `GET /reservations/{orderId}`,
  `PUT /reservations/{orderId}/release`, `PUT /reservations/{orderId}/confirm`) requires `ADMIN` or
  `ORDER_SERVICE` (obtained via M2M `client_credentials` by `order-service`).

## Integration tests

With inventory, PostgreSQL, and Keycloak running locally, execute from the repository root:

```bash
python3 services/inventory-service/src/test/integration/test_inventory.py
```

The script fetches tokens automatically from `KEYCLOAK_TOKEN_URL` (default
`http://localhost:8180/realms/nexus/protocol/openid-connect/token`). Set `INVENTORY_BASE_URL` if the
API runs at a different address. The scenarios use fresh UUIDs and leave their stock and reservation
records in the database. Run them against a local test database.

## Container packaging

Container build definitions are available under `src/main/docker/` (`Dockerfile.jvm`,
`Dockerfile.native`, `Dockerfile.native-micro`, exposing port `8081`):

```bash
./mvnw -pl services/inventory-service package -DskipTests
docker build -f services/inventory-service/src/main/docker/Dockerfile.jvm -t nexus/inventory-service-jvm services/inventory-service
```
