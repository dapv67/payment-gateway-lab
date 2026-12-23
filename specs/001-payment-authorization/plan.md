# Implementation Plan: Autorización de pagos

**Branch**: `feat/001-payment-authorization` | **Date**: 2026-12-23 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/001-payment-authorization/spec.md`

## Summary

`payment-api` recibe un pago, lo guarda como `PENDING` con commit, llama una sola vez al core y
guarda el resultado. La base de datos garantiza la idempotencia por comercio. `mock-core-bank`
imita un core normal, lento, con error o intermitente. Las decisiones y su porqué están en
[research.md](research.md).

## Technical Context

**Language/Version**: Java 21 (Temurin 21.0.13 instalado)

**Primary Dependencies**: Spring Boot 3.5.16 (Web, Data JPA, Validation), Flyway 11.7.2,
RestClient con Apache HttpClient 5.5.2. Las versiones las fija el BOM de Spring Boot.

**Storage**: PostgreSQL 17, HikariCP (`maximum-pool-size` 10), esquema con Flyway

**Testing**: JUnit 5, Mockito, AssertJ, `@WebMvcTest`, Testcontainers 1.21.4, WireMock 3.13.3.
Surefire ejecuta `*Test` y Failsafe ejecuta `*IT`.

**Target Platform**: ejecución local en Windows con Git Bash; PostgreSQL en Docker Compose

**Project Type**: dos servicios web en un proyecto Maven multi-módulo con wrapper

**Performance Goals**: respuesta en menos de 4 s aunque el core no responda (SC-002)

**Constraints**: connect 1 s, read 2 s, pool HTTP de 20 conexiones, espera de 500 ms por una
conexión, un solo intento de cobro

**Scale/Scope**: laboratorio; 2 endpoints en `payment-api`, 2 en `mock-core-bank`, 1 tabla

## Constitution Check

*GATE: revisado antes de la fase 0 y después del diseño. Resultado: pasa en ambos.*

| Principio | Cómo lo cumple el diseño | Estado |
| --- | --- | --- |
| I. Idempotencia en la base de datos | Índice `UNIQUE (merchant_id, idempotency_key)`, insertar primero, HMAC-SHA256 | Pasa |
| II. No repetir un cobro desconocido | Sin reintentos, ni los propios de HttpClient ni redirecciones; queda `UNKNOWN` | Pasa |
| III. Sin transacción durante el core | `PaymentService` no es `@Transactional`; dos transacciones cortas; `open-in-view=false` | Pasa |
| IV. Tarjeta nunca guardada ni registrada | Solo `card_last4`; `toString` enmascarado; sin logs de cuerpos | Pasa |
| V. `ProblemDetail` | Un `@RestControllerAdvice` por servicio | Pasa |
| VI. Tests unitarios e integración | `*Test` y `*IT` con Postgres real y WireMock; casos 1 a 5 y 8 | Pasa |
| VII. Simplicidad | Una tabla; sin Actuator, Resilience4j, Kafka ni Dockerfiles | Pasa |
| Reglas técnicas | DTO `record`, `BigDecimal`, inyección por constructor, valores en `application.yml` | Pasa |

`correlationId` y logs JSON llegan en la 002, según la tabla "Aplicación por feature".

## Project Structure

### Documentation (this feature)

```text
specs/001-payment-authorization/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── payment-api.md
│   └── core-bank.md
└── tasks.md             # lo crea /speckit-tasks
```

### Source Code (repository root)

```text
pom.xml                  # padre: spring-boot-starter-parent 3.5.16, módulos, Failsafe
mvnw, mvnw.cmd, .mvn/    # wrapper, Maven 3.9.16
.gitattributes           # mvnw con fin de línea LF
docker-compose.yml       # solo PostgreSQL
.env.example

payment-api/
├── pom.xml
└── src/
    ├── main/java/com/example/payments/
    │   ├── PaymentApiApplication.java
    │   ├── api/          # PaymentController, DTO, ApiExceptionHandler
    │   ├── domain/       # PaymentService, PaymentStatus, RequestFingerprint
    │   ├── persistence/  # Payment, PaymentRepository
    │   └── corebank/     # CoreBankClient, CoreBankConfig, CoreBankProperties, CoreResult
    ├── main/resources/
    │   ├── application.yml
    │   └── db/migration/V1__create_payments.sql
    └── test/java/com/example/payments/   # *Test e *IT en el mismo árbol

mock-core-bank/
├── pom.xml
└── src/
    ├── main/java/com/example/corebank/
    │   # MockCoreBankApplication, AuthorizationController, AdminController,
    │   # CoreMode, CoreBehavior, ApiExceptionHandler, DTO
    ├── main/resources/application.yml
    └── test/java/com/example/corebank/
```

El árbol es un resumen; la lista completa de clases está en [tasks.md](tasks.md).

**Structure Decision**: un módulo por servicio y paquetes por responsabilidad. `messaging` y
`observability` se crean en las features que los usan.

## Complexity Tracking

Sin violaciones.
