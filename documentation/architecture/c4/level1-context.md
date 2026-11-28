# C4 nivel 1 — Contexto del sistema

NEXUS es un proyecto educativo de portafolio. El flujo de compra se demuestra mediante APIs, con pagos simulados en PEN y notificaciones registradas en los logs de la aplicación.

```mermaid
flowchart TB
    customer["Cliente"]
    admin["Administrador"]
    platform["NEXUS<br/>Catálogo, inventario, pedidos<br/>y pagos simulados"]

    customer -->|"Consulta productos y crea o consulta pedidos"| platform
    admin -->|"Gestiona catálogo e inventario y consulta pedidos"| platform
```

Las relaciones representan las operaciones previstas para cada actor. La autenticación con Keycloak, la autorización por rol y la comprobación de titularidad de pedidos siguen pendientes. [Requisitos del MVP](../../requirements.md) · [ADR 005](../adr/ADR-005-Identity-Access-Management.md)
