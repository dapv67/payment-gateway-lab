# Constitución de Payment Authorization Gateway

## Core Principles

### I. Idempotencia garantizada por la base de datos (NO NEGOCIABLE)

- La unicidad de `Idempotency-Key` entre los pagos del mismo comercio MUST garantizarla un índice
  `UNIQUE`, no un `if` en Java.
- Para detectar un body distinto con la misma llave, se MUST guardar un HMAC-SHA256 del request.
- Dos requests simultáneos con la misma llave del mismo comercio MUST producir un solo cobro.

**Por qué:** una comprobación en Java no resiste la concurrencia. Un hash simple de un request con
tarjeta se puede adivinar por fuerza bruta.

### II. Nunca repetir un cobro con resultado desconocido (NO NEGOCIABLE)

- Un cobro cuyo resultado se desconoce, por ejemplo tras un timeout, MUST quedar en `UNKNOWN` y
  MUST NOT repetirse.
- Ese estado se MUST resolver consultando al core.
- Retry MUST aplicarse solo a la consulta, nunca al cobro.

**Por qué:** el core pudo haber cobrado. Leer varias veces no cambia nada; cobrar otra vez sí.

### III. Ninguna transacción abierta durante la llamada al core (NO NEGOCIABLE)

- El pago MUST guardarse como `PENDING`, con commit en su propia transacción, antes de llamar al
  core.
- MUST NOT haber una transacción de base de datos abierta mientras se espera al core.
- `spring.jpa.open-in-view` MUST ser `false`.

**Por qué:** un core lento retendría conexiones del pool y detendría también las peticiones que no
dependen de él. Además, el `PENDING` confirmado deja rastro si el proceso cae.

### IV. El número de tarjeta nunca se guarda ni se registra (NO NEGOCIABLE)

- El número completo MUST NOT guardarse en la base de datos ni aparecer en logs.
- Solo se MAY conservar los últimos 4 dígitos.
- MUST usarse solo tarjetas de prueba, como `4111111111111111`.

**Por qué:** un dato que no se almacena no se puede filtrar.

### V. Errores con ProblemDetail (NO NEGOCIABLE)

- Todo error MUST salir como `ProblemDetail` (RFC 9457), desde un único `@RestControllerAdvice`.
- Un error MUST NOT responder 200. Un pago rechazado no es un error: responde 201 con `DECLINED`.
- El mensaje MUST NOT exponer stack traces, SQL ni nombres internos.

**Por qué:** el cliente necesita un formato único y un código HTTP que diga la verdad, sin conocer
el interior del servicio.

### VI. Tests unitarios y de integración en cada feature (NO NEGOCIABLE)

- Cada feature MUST incluir tests unitarios (`*Test`) y de integración (`*IT`).
- Los unitarios prueban decisiones sin levantar Spring. Los tests web usan `@WebMvcTest` para
  validación, códigos HTTP y formato `ProblemDetail`.
- Los de integración MUST usar Postgres real con Testcontainers, nunca H2, y WireMock como core
  simulado. Desde la 003, MUST usar además Kafka real con Testcontainers.
- Los casos obligatorios de la sección "Tests" de `docs/DESIGN.md` MUST cubrirse en la feature que
  implemente el comportamiento correspondiente.
- El nombre de un test MUST describir su comportamiento, por ejemplo
  `returnsStoredPaymentWhenKeyIsRepeated`.
- Los eventos se MUST esperar con Awaitility, nunca con `Thread.sleep`.
- MUST NOT borrarse, desactivarse ni debilitarse un test para que pase el build.

**Por qué:** el índice `UNIQUE`, los tipos y la mensajería deben comportarse en los tests como en la
ejecución real.

### VII. Simplicidad: nada que ningún spec pida (NO NEGOCIABLE)

- MUST NOT agregarse una librería, abstracción o funcionalidad que ningún spec necesite.

**Por qué:** cada pieza extra hay que entenderla, probarla y mantenerla, y en este laboratorio cada
decisión debe poder explicarse.

## Reglas técnicas

### Aplicación por feature

Cada regla de esta constitución, incluidos los principios, se exige desde la feature que introduce
la pieza a la que se refiere.

| Feature | Piezas que introduce |
| --- | --- |
| 001 | Pagos, idempotencia, errores, PostgreSQL y core simulado |
| 002 | Circuit Breaker, Retry, reconciliación, `correlationId` y logs JSON |
| 003 | Kafka y contenedores |

- Una feature MUST NOT considerarse en incumplimiento por no incluir piezas de una posterior.
- La prohibición de registrar el número de tarjeta rige desde la 001, aunque los logs JSON lleguen
  en la 002.

### Código

- `payment-api` MUST organizarse por responsabilidad: `api`, `domain`, `persistence`, `corebank`,
  `messaging`, `observability`.
- El controller solo valida y traduce HTTP. Las decisiones de negocio MUST vivir en
  `PaymentService`.
- Los DTO MUST ser `record`. Las entidades JPA MUST NOT exponerse en el API.
- Las dependencias MUST inyectarse por constructor, con campos `final`.
- Los montos MUST usar `BigDecimal` y `NUMERIC(15,2)`, nunca `double`.
- Timeouts, pool y umbrales MUST configurarse en `application.yml`, no en el código.

### Resiliencia y eventos

- Toda llamada al core MUST tener connect timeout de 1 s y read timeout de 2 s.
- El circuit breaker MUST contar timeouts, fallos de conexión y 5xx, y MUST NOT contar 4xx.
- El evento MUST publicarse después del commit. El consumidor MUST tolerar mensajes repetidos.

### Secretos y logs

- Los secretos MUST llegar por variables de entorno. `.env` MUST NOT subirse; `.env.example` sí.
- Cada request MUST dejar una línea JSON con `correlationId`, `status` y `latencyMs`.

## Flujo de trabajo y calidad

- `./mvnw verify` MUST pasar antes de cada commit que incluya código. Los commits que solo
  contienen documentación o specs no lo necesitan.
- Los commits MUST seguir Conventional Commits, en inglés e imperativo:
  `<type>(<scope>): <description>`, con máximo 72 caracteres y sin punto final.
  - Tipos: `feat`, `fix`, `test`, `refactor`, `docs`, `build`, `chore`.
  - Scopes: `payment-api`, `core-bank`, `infra`, `specs`.
- Cada commit MUST contener un solo comportamiento, junto con sus tests.
- Cada feature MUST desarrollarse en su propia rama, por ejemplo
  `feat/001-payment-authorization`.
- Specs y documentación en español; código y commits en inglés.

## Governance

- Esta constitución prevalece sobre specs, planes y tareas. `docs/DESIGN.md` sigue siendo la fuente
  de la arquitectura, el contrato y los valores.
- Si una regla estorba, se MUST cambiar primero en `docs/DESIGN.md` y aquí, con aprobación, antes
  de romperla en el código.
- **Versionado:** MAJOR al eliminar o redefinir un principio; MINOR al agregar un principio o
  sección, o ampliar una regla; PATCH para aclaraciones de redacción.
- **Cumplimiento:** cada plan MUST verificar los principios antes de diseñar, y cada revisión de
  código MUST comprobarlos antes de dar una feature por terminada.

**Version**: 1.0.1 | **Ratified**: 2026-12-23 | **Last Amended**: 2026-12-23
