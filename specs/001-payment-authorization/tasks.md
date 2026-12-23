---
description: "Tareas de la feature 001: autorización de pagos"
---

# Tasks: Autorización de pagos

**Input**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Tests**: obligatorios, unitarios (`*Test`) y de integración (`*IT`) en cada historia, escritos
antes que la implementación.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: puede hacerse en paralelo (archivos distintos, sin dependencias pendientes)
- **[US1] a [US4]**: historia de usuario del spec

## Reglas para todas las tareas

- Rutas abreviadas: `PAY/` es `payment-api/src/main/java/com/example/payments/`, `PAYT/` es
  `payment-api/src/test/java/com/example/payments/`, `CORE/` es
  `mock-core-bank/src/main/java/com/example/corebank/` y `CORET/` es
  `mock-core-bank/src/test/java/com/example/corebank/`.
- **Rojo antes que verde**: antes de implementar, crea solo las firmas vacías que necesiten los
  tests para compilar y ejecuta `./mvnw verify -Dmaven.test.failure.ignore=true`. Así corren los
  `*Test` y los `*IT` aunque fallen; el build termina en verde, así que revisa los fallos en
  `target/surefire-reports/` y `target/failsafe-reports/`. La opción solo sirve para esto.
- Una tarea se da por terminada cuando `./mvnw verify` pasa sin esa opción (requiere Docker). Las
  tareas de tests de una historia quedan terminadas junto con su implementación.
- El nombre de cada test describe su comportamiento. Ningún test se borra ni se debilita.
- Inyección por constructor con campos `final`, DTO como `record`, código en inglés.
- No hagas commit, push ni pull request hasta que se pida.

---

## Phase 1: Setup

**Goal**: el proyecto multi-módulo compila con el wrapper.

- [X] T001 Crear `pom.xml` padre: parent `spring-boot-starter-parent` 3.5.16, `groupId` `com.example`, packaging `pom`, módulos `payment-api` y `mock-core-bank`, `java.version` 21, `testcontainers.version` la del BOM, propiedad `wiremock.version` 3.13.3 y `maven-failsafe-plugin` en `build/plugins` con los goals `integration-test` y `verify`
- [X] T002 [P] Crear `payment-api/pom.xml` con `spring-boot-starter-web`, `-data-jpa`, `-validation`, `flyway-core`, `flyway-database-postgresql`, `postgresql` (runtime), `httpclient5`; en `test`: `spring-boot-starter-test`, `spring-boot-testcontainers`, `org.testcontainers:junit-jupiter`, `org.testcontainers:postgresql`, `org.wiremock:wiremock-standalone`; y `spring-boot-maven-plugin`
- [X] T003 [P] Crear `mock-core-bank/pom.xml` con `spring-boot-starter-web`, `-validation`, `spring-boot-starter-test` (test) y `spring-boot-maven-plugin`
- [X] T004 Generar el wrapper en la raíz (`mvnw`, `mvnw.cmd`, `.mvn/`) con `mvn -N wrapper:wrapper -Dmaven=3.9.16 -Dtype=only-script` y crear `.gitattributes` con `mvnw text eol=lf` y `*.cmd text eol=crlf`
- [X] T005 [P] Crear `docker-compose.yml` solo con PostgreSQL: servicio `postgres`, imagen `postgres:17-alpine`, puerto `${POSTGRES_PORT:-5433}:5432`, `POSTGRES_DB`, `POSTGRES_USER` y `POSTGRES_PASSWORD` desde el entorno, volumen y healthcheck con `pg_isready`
- [X] T006 [P] Crear `.env.example` con `POSTGRES_DB=payments`, `POSTGRES_USER=payments`, `POSTGRES_PASSWORD=change-me`, `POSTGRES_PORT=5433` e `IDEMPOTENCY_HMAC_SECRET=change-me`

---

## Phase 2: Foundational (bloquea las historias)

**Goal**: ambos servicios arrancan, el esquema existe y los `*IT` tienen Postgres y WireMock.

- [X] T007 [P] Crear `PAY/PaymentApiApplication.java` y `payment-api/src/main/resources/application.yml`: `server.port` 8080; datasource `jdbc:postgresql://localhost:${POSTGRES_PORT:5433}/${POSTGRES_DB:payments}` con `${POSTGRES_USER:payments}` y `${POSTGRES_PASSWORD}`; `hikari.maximum-pool-size` 10; `spring.jpa.open-in-view` false; `ddl-auto` validate; `core-bank.base-url` `${CORE_BANK_URL:http://localhost:8081}`, `connect-timeout` 1s, `read-timeout` 2s, `max-connections` 20, `connection-request-timeout` 500ms; `payments.idempotency-hmac-secret` `${IDEMPOTENCY_HMAC_SECRET}`; `logging.level.org.apache.hc.client5.http.wire` OFF
- [X] T008 [P] Crear `CORE/MockCoreBankApplication.java` y `mock-core-bank/src/main/resources/application.yml` con `server.port` 8081
- [X] T009 [P] Crear `payment-api/src/main/resources/db/migration/V1__create_payments.sql` con la tabla `payments`: `id UUID PRIMARY KEY`; `merchant_id VARCHAR(64) NOT NULL`; `idempotency_key VARCHAR(255) NOT NULL`; `request_hmac CHAR(64) NOT NULL`; `amount NUMERIC(15,2) NOT NULL CHECK (amount > 0)`; `currency CHAR(3) NOT NULL`; `card_last4 CHAR(4) NOT NULL`; `status VARCHAR(10) NOT NULL CHECK (status IN ('PENDING','APPROVED','DECLINED','FAILED','UNKNOWN'))`; `response_status SMALLINT` (nulo mientras está en curso); `created_at` y `updated_at TIMESTAMPTZ NOT NULL`; `CONSTRAINT uq_payments_merchant_key UNIQUE (merchant_id, idempotency_key)`
- [X] T010 Crear `PAY/domain/PaymentStatus.java` (los cinco estados), `PAY/persistence/Payment.java` (entidad de `payments`, `id` con `GenerationType.UUID`, `@JdbcTypeCode` `SqlTypes.CHAR` en las columnas `CHAR` y `SqlTypes.SMALLINT` en `response_status`) y `PAY/persistence/PaymentRepository.java` (`findByMerchantIdAndIdempotencyKey`)
- [X] T011 Crear `PAYT/AbstractIT.java`: `@SpringBootTest(webEnvironment = RANDOM_PORT)`, contenedor `postgres:17-alpine` compartido con `@ServiceConnection`, `WireMockExtension` en puerto dinámico, `@DynamicPropertySource` para `core-bank.base-url` y un secreto HMAC de prueba, y limpieza de `payments` antes de cada test. No crear un `application.yml` de test, porque ocultaría el principal

**Checkpoint**: `./mvnw verify` compila los dos módulos.

---

## Phase 3: User Story 1 - Cobrar un pago con tarjeta (P1) 🎯 MVP

**Goal**: un pago válido responde 201 `APPROVED` o `DECLINED` y queda guardado sin la tarjeta.

**Independent Test**: enviar un pago con el core normal; comprobar respuesta, fila y logs.

### Tests (primero)

- [X] T012 [P] [US1] Crear `PAYT/domain/RequestFingerprintTest.java`: 64 caracteres hexadecimales; `150.5` y `150.50` dan lo mismo, igual que `brl` y `BRL`; cambiar `merchantId`, monto, moneda o tarjeta lo cambia; otro secreto lo cambia; campos corridos (`ab`+`c` y `a`+`bc`) no coinciden; secreto en blanco lanza excepción
- [X] T013 [P] [US1] Crear `PAYT/domain/PaymentServiceTest.java` con Mockito: guarda `PENDING` antes de llamar al core (`InOrder`); `APPROVED` y `DECLINED` quedan con `responseStatus` 201; solo se guarda `cardLast4`; monto con escala 2, moneda en mayúsculas, fechas en microsegundos; una sola llamada al core. Crear además `PAYT/corebank/CoreBankConfigTest.java`, sin contexto de Spring y con los valores de `application.yml`: connect 1 s, socket y response 2 s, `maxTotal` y `maxPerRoute` 20, connection request 500 ms
- [X] T014 [P] [US1] Crear `PAYT/api/PaymentControllerTest.java` con `@WebMvcTest`: 201 con `Location` y el cuerpo de `contracts/payment-api.md`; 400 `application/problem+json` sin llamar al servicio si falta `Idempotency-Key`, está vacía o pasa de 255; `merchantId` vacío o de más de 64; `amount` cero, negativo, con más de 2 decimales o más de 13 enteros; `currency` que no sean 3 letras (`brl` se acepta); `amount` `150.500`; `cardNumber` fuera de 13 a 19 dígitos; JSON ilegible. Ningún cuerpo de error contiene la tarjeta. Si el servicio lanza una excepción inesperada, responde 500 como `ProblemDetail` sin el mensaje, la clase ni el stack trace
- [X] T015 [P] [US1] Crear `PAYT/PaymentAuthorizationIT.java` (casos 1 y 8): 201 `APPROVED` con la fila guardada; 201 `DECLINED` para 10000.01; el core recibe `paymentId`, comercio, monto, moneda y tarjeta una vez; con `OutputCaptureExtension` y `JdbcTemplate`, `4111111111111111` no aparece en logs ni en ninguna columna, tampoco tras un 400
- [X] T016 [P] [US1] Crear `CORET/AuthorizationControllerTest.java` con `@WebMvcTest`: `APPROVED` hasta 10000 inclusive, `DECLINED` por encima, 400 como `ProblemDetail`, la tarjeta no aparece en logs ni respuestas
- [X] T017 [P] [US1] Crear `CORET/AuthorizationIT.java` con servidor en puerto aleatorio: `POST /core/v1/authorizations` responde según `contracts/core-bank.md`
- [X] T018 [US1] Crear las firmas vacías, ejecutar `./mvnw verify -Dmaven.test.failure.ignore=true` y comprobar en los reportes que los tests nuevos de T012 a T017 fallan

### Implementación

- [X] T019 [P] [US1] Implementar `CORE/AuthorizationRequest.java` (`toString` sin tarjeta), `CORE/AuthorizationResponse.java`, `CORE/AuthorizationController.java` (responde tras 50 ms; `APPROVED` si `amount <= 10000`) y `CORE/ApiExceptionHandler.java` (`@RestControllerAdvice` con `ProblemDetail`)
- [X] T020 [P] [US1] Implementar `PAY/domain/RequestFingerprint.java`: HMAC-SHA256 en hexadecimal sobre `merchantId`, monto `stripTrailingZeros().toPlainString()`, moneda en mayúsculas y tarjeta, cada campo precedido de su longitud; secreto con `@Value("${payments.idempotency-hmac-secret}")`, rechazado si está en blanco
- [X] T021 [P] [US1] Implementar en `PAY/corebank/`: `CoreBankProperties.java`, `CoreBankConfig.java` (HttpClient 5 con `maxTotal` y `maxPerRoute` 20, connect 1 s, socket y response 2 s, connection request 500 ms, `disableAutomaticRetries()`, `disableRedirectHandling()`, y el `RestClient`; el connection manager, `ConnectionConfig` y `RequestConfig` accesibles para `CoreBankConfigTest`), `CoreAuthorizationRequest.java` (`toString` sin tarjeta), `CoreResult.java` (`APPROVED`, `DECLINED`, `ERROR_RESPONSE`, `NOT_SENT`, `NO_RESPONSE`) y `CoreBankClient.java` con `exchange()`, por ahora solo la respuesta 2xx
- [X] T022 [US1] Implementar `PAY/domain/PaymentCommand.java` (`toString` sin tarjeta) y `PAY/domain/PaymentService.java`, sin `@Transactional`: insertar `PENDING` con `saveAndFlush`, llamar al core, guardar estado y `responseStatus` 201
- [X] T023 [US1] Implementar `PAY/api/PaymentRequest.java` (validaciones de T014, `toString` sin tarjeta), `PaymentResponse.java`, `PaymentController.java` (`POST /api/v1/payments`, solo valida y traduce) y `ApiExceptionHandler.java`: `@RestControllerAdvice` que extiende `ResponseEntityExceptionHandler`, sin valores rechazados en el mensaje y con un 500 genérico
- [X] T024 [US1] Ejecutar `./mvnw verify` y mostrar la salida en verde

**Checkpoint**: MVP. Un pago se cobra y se guarda.

---

## Phase 4: User Story 2 - Repetir sin cobrar dos veces (P1)

**Goal**: repetir una llave no vuelve a cobrar, tampoco con solicitudes simultáneas.

**Independent Test**: enviar la misma solicitud dos veces y dos a la vez; contar llamadas al core.

### Tests (primero)

- [ ] T025 [P] [US2] Ampliar `PAYT/domain/PaymentServiceTest.java`: ante la violación de `uq_payments_merchant_key` no se llama al core; HMAC distinto lanza `IdempotencyKeyReusedException`, también si el pago sigue en curso; sin `responseStatus` lanza `PaymentInProgressException`; si no, devuelve el pago guardado (`returnsStoredPaymentWhenKeyIsRepeated`); otra violación de integridad se propaga
- [ ] T026 [P] [US2] Crear `PAYT/api/PaymentIdempotencyWebTest.java` con `@WebMvcTest`: 409 y 422 como `ProblemDetail`, sin nombres internos ni `paymentId`
- [ ] T027 [P] [US2] Crear `PAYT/IdempotencyIT.java`: caso 2 (mismo código, cuerpo equivalente comparado como JSON, una llamada al core, también con `150.5` y `150.50`); caso 3 (dos hilos liberados con `CountDownLatch` y core con demora de 500 ms: una llamada, una fila, la otra recibe 409 o 201); concurrentes con distinto cuerpo (una 422); caso 4 (422 sin llamar al core); dos comercios con la misma llave crean dos pagos; un 400 no consume la llave; una fila `PENDING` sin respuesta da 409
- [ ] T028 [US2] Crear las firmas vacías, ejecutar `./mvnw verify -Dmaven.test.failure.ignore=true` y comprobar en los reportes que los tests nuevos de T025 a T027 fallan

### Implementación

- [ ] T029 [US2] En `PAY/domain/PaymentService.java`, capturar `DataIntegrityViolationException` solo si la restricción es `uq_payments_merchant_key`, leer la fila y decidir en este orden: HMAC distinto, en curso, repetir; crear `PAY/domain/IdempotencyKeyReusedException.java` y `PAY/domain/PaymentInProgressException.java`
- [ ] T030 [US2] En `PAY/api/ApiExceptionHandler.java`, traducir esas excepciones a 422 y 409
- [ ] T031 [US2] Ejecutar `./mvnw verify` y mostrar la salida en verde

**Checkpoint**: SC-001 se cumple.

---

## Phase 5: User Story 3 - Saber qué pasó cuando el core falla (P2)

**Goal**: 502 y 503 dicen que no se cobró; 504 dice que no se sabe.

**Independent Test**: enviar pagos con el core lento, con error, intermitente y apagado.

**Depende de**: US1. La repetición de 502, 503 y 504 depende además de US2.

### Tests (primero)

- [ ] T032 [P] [US3] Crear `PAYT/corebank/CoreBankFailureClassificationTest.java`: `ConnectionRequestTimeoutException`, `ConnectTimeoutException`, `HttpHostConnectException` y `UnknownHostException` son `NOT_SENT`; `SocketTimeoutException`, `NoHttpResponseException`, `SocketException` y cualquier otro `IOException` son `NO_RESPONSE`
- [ ] T033 [P] [US3] Ampliar `PAYT/domain/PaymentServiceTest.java`: `ERROR_RESPONSE` da `FAILED`/502, `NOT_SENT` da `FAILED`/503, `NO_RESPONSE` da `UNKNOWN`/504, siempre con una sola llamada; repetir no llama al core
- [ ] T034 [P] [US3] Crear `PAYT/api/PaymentFailureWebTest.java` con `@WebMvcTest`: 502, 503 y 504 como `ProblemDetail` con `paymentId`, `title` y `detail` sin detalles internos
- [ ] T035 [P] [US3] Crear `PAYT/CoreBankFailureIT.java`: caso 5 (core a 3 s: 504, `UNKNOWN`, una llamada, menos de 4 s); 503, 429, 400 y 307 del core dan 502 y `FAILED` con una sola llamada; `Fault.EMPTY_RESPONSE`, `CONNECTION_RESET_BY_PEER`, 2xx ilegible y 2xx sin `status` válido dan 504; respuestas alternas 200 y 500 terminan en 201 o 502; repetir la llave tras 502 y 504 da el mismo código y cuerpo equivalente sin otra llamada; con `OutputCaptureExtension`, la tarjeta no aparece en los logs de los casos 502 y 504
- [ ] T036 [P] [US3] Crear `PAYT/CoreBankUnreachableIT.java` con `core-bank.base-url` en `http://127.0.0.1:1`: 503, `FAILED`, repetir la llave devuelve el 503 y la tarjeta no aparece en los logs. Crear además `PAYT/CoreBankPoolIT.java` con `core-bank.max-connections` 1 y el core con 1,5 s de demora: de dos pagos simultáneos, uno recibe 201 y el otro 503 `FAILED` tras esperar 500 ms, con una sola llamada al core y sin la tarjeta en los logs
- [ ] T037 [P] [US3] Crear `CORET/AdminControllerTest.java` con `@WebMvcTest` (204; modo desconocido 400) y `CORET/CoreModeIT.java`: `OK` 200; `SLOW` tarda al menos 3 s; `ERROR` 503; `FLAKY` produce 200 y 500, con la fuente aleatoria sustituida para que sea determinista
- [ ] T038 [US3] Crear las firmas vacías, ejecutar `./mvnw verify -Dmaven.test.failure.ignore=true` y comprobar en los reportes que los tests nuevos de T032 a T037 fallan

### Implementación

- [ ] T039 [P] [US3] Implementar `CORE/CoreMode.java` (`OK`, `SLOW`, `ERROR`, `FLAKY`), `CORE/CoreBehavior.java` (modo en memoria, inicial `OK`; demora 50 ms o 3 s; fuente aleatoria inyectada) y `CORE/AdminController.java` (`PUT /admin/mode`, 204); aplicar el modo en `CORE/AuthorizationController.java` y `CORE/ApiExceptionHandler.java`
- [ ] T040 [P] [US3] En `PAY/corebank/CoreBankClient.java`, clasificar según `research.md` §3: no 2xx es `ERROR_RESPONSE`; 2xx ilegible es `NO_RESPONSE`; los `IOException` con un método `classify` que evalúa `ConnectTimeoutException` antes que `SocketTimeoutException`, con `NO_RESPONSE` por defecto
- [ ] T041 [US3] En `PAY/domain/PaymentService.java`, guardar estado y `responseStatus` según la tabla de FR-005
- [ ] T042 [US3] Crear `PAY/api/CoreBankFailureException.java`; `PAY/api/PaymentController.java` la lanza si `responseStatus` es 502, 503 o 504, y `PAY/api/ApiExceptionHandler.java` la convierte en `ProblemDetail` con `paymentId`
- [ ] T043 [US3] Ejecutar `./mvnw verify` y mostrar la salida en verde

**Checkpoint**: SC-002 y SC-003 se cumplen.

---

## Phase 6: User Story 4 - Consultar el estado de un pago (P3)

**Goal**: `GET /api/v1/payments/{id}` devuelve el estado actual.

**Independent Test**: crear un pago, consultarlo y comparar.

**Depende de**: US1 y, para consultar tras un 502, 503 o 504, de US3.

### Tests (primero)

- [ ] T044 [P] [US4] Crear `PAYT/domain/PaymentQueryServiceTest.java`: `find` devuelve el pago o lanza `PaymentNotFoundException`
- [ ] T045 [P] [US4] Crear `PAYT/api/PaymentQueryWebTest.java` con `@WebMvcTest`: 200 con el cuerpo del contrato, 404 como `ProblemDetail`, 400 si el `id` no es UUID
- [ ] T046 [P] [US4] Crear `PAYT/PaymentQueryIT.java`: el `GET` tras un 201 devuelve un cuerpo equivalente sin la tarjeta; tras un 502 y un 504 reales, el `GET` con el `paymentId` recibido muestra `FAILED` y `UNKNOWN`; muestra `PENDING` con una fila preparada; 404 para un id inexistente. Agregar a `PAYT/CoreBankUnreachableIT.java` el `GET` tras el 503, que muestra `FAILED`
- [ ] T047 [US4] Crear las firmas vacías, ejecutar `./mvnw verify -Dmaven.test.failure.ignore=true` y comprobar en los reportes que los tests nuevos de T044 a T046 fallan

### Implementación

- [ ] T048 [US4] Agregar `find(UUID)` en `PAY/domain/PaymentService.java` y crear `PAY/domain/PaymentNotFoundException.java`
- [ ] T049 [US4] Agregar el `GET` en `PAY/api/PaymentController.java` y el 404 en `PAY/api/ApiExceptionHandler.java`
- [ ] T050 [US4] Ejecutar `./mvnw verify` y mostrar la salida en verde

---

## Phase 7: Polish

- [ ] T051 Recorrer a mano `specs/001-payment-authorization/quickstart.md` con `docker compose up -d` y los dos servicios, y corregir lo que no coincida
- [ ] T052 Revisar el código contra `.specify/memory/constitution.md` (principios I a VII) y los casos 1 a 5 y 8 de `docs/DESIGN.md`, y ejecutar `./mvnw verify` una última vez

---

## Dependencies & Execution Order

```mermaid
flowchart LR
  S["Setup"] --> F["Foundational"] --> US1["US1"]
  US1 --> US2["US2"] --> US3["US3"]
  US1 --> US4["US4"]
  US3 --> P["Polish"]
  US4 --> P
```

- Las historias van en orden de prioridad: comparten `PaymentService`, `PaymentController` y
  `ApiExceptionHandler`.
- Dentro de cada historia: tests, verlos fallar, implementación, verlos pasar.

## Parallel Opportunities

| Fase | En paralelo |
| --- | --- |
| Setup | T002, T003; T005, T006 |
| Foundational | T007, T008, T009 |
| US1 | Tests T012 a T017; después T019, T020, T021 |
| US2 | Tests T025 a T027 |
| US3 | Tests T032 a T037; después T039, T040 |
| US4 | Tests T044 a T046 |

## Implementation Strategy

- **MVP**: Setup, Foundational y US1 (T001 a T024).
- **Antes de dar la feature por usable**: US2, porque hasta entonces repetir una llave responde 500,
  y US3, porque hasta entonces un fallo del core deja el pago en `PENDING`.
- **Commits**, solo cuando se pidan y con `./mvnw verify` en verde: uno por comportamiento, por
  ejemplo `feat(payment-api): enforce idempotency key on payments`. En el primero, marcar `mvnw`
  como ejecutable con `git update-index --chmod=+x mvnw`.
