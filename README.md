# fumiga-plagas-operations-service

Microservicio **operations** de Fumiga Plagas (ADR-004). Técnicos y licencias, productos e inventario, órdenes de servicio, agenda y la app del técnico (sincronización sin conexión, fotos).

- **Puerto:** 8093 (`FUMIGA_OPERATIONS_PORT`). La web y el móvil entran por el gateway en :8080 (`fumiga-plagas-infra`).
- **Rutas:** `/api/v1/technicians/**`, `/api/v1/products/**`, `/api/v1/orders/**`, `/api/v1/me/orders`, `/api/v1/sync`
- **Base de datos:** esquema `operations`, migrado por [`fumiga-plagas-operations-db`](https://github.com/Kevin-Stiven-Lopez-Amaya404/fumiga-plagas-operations-db).
- **Contrato:** [`fumiga-plagas-contracts`](https://github.com/Kevin-Stiven-Lopez-Amaya404/fumiga-plagas-contracts).
- **Depende de:** `customers-service` por HTTP (`FUMIGA_CUSTOMERS_URL`, por defecto `http://localhost:8092`). Nunca lee el esquema `customers`.

## Estructura (DDD + hexagonal)
| Módulo | Qué contiene |
|---|---|
| `operations-core` | Dominio y casos de uso puros (un caso de uso por HU, puertos in/out). Sin Spring. |
| `operations-adapters` | Adaptadores: REST (in), JDBC y otros servicios (out), wiring del módulo. |
| `operations-app` | Arranque Spring Boot, seguridad (JWT) y `application.yml`. |
| `platform` | Filtro JWT, sobre de errores, outbox. Copia común a los 3 servicios. |

> shortcut: `platform` está copiado en cada servicio. Si cambia, cámbialo en los 3; cuando cambie seguido, publicarlo como librería (GitHub Packages).

## Arrancar
```bash
# 1. Postgres + migraciones + gateway: ver fumiga-plagas-infra
# 2. Variables de fumiga-plagas-infra/.env (FUMIGA_DB_PASSWORD, FUMIGA_JWT_SECRET, FUMIGA_CORS_ALLOWED_ORIGINS)
mvn -q install -DskipTests
mvn -pl operations-app spring-boot:run
```

## Pruebas
`mvn verify`. La CI las corre en cada PR.
