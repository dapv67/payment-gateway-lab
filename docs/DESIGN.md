# Payment Authorization Gateway: diseño

Este laboratorio construye dos microservicios que simulan una autorización de pagos. `payment-api` recibe el pago y `mock-core-bank` imita un core bancario lento o inestable.

## Alcance y stack

| Pieza | Elección | Por qué |
| --- | --- | --- |
| Lenguaje y framework | Java 21, Spring Boot 3.5.16 | Es la última versión open source de la línea 3.x |
| Build | Maven multi-módulo | Un solo `./mvnw verify` prueba todo |
| Base de datos | PostgreSQL, HikariCP, Flyway | El esquema queda versionado y el pool es explícito |
| Llamada al core | RestClient con Apache HttpClient 5 | Permite pool, connect timeout y read timeout |
| Resiliencia | Resilience4j: Circuit Breaker y Retry | Corta las llamadas a un core que falla y reintenta solo las consultas |
| Mensajería | Kafka en modo KRaft | Publica `payment-processed` sin Zookeeper |
| Observabilidad | Logs JSON, MDC, Actuator | Permite seguir un pago entre los dos servicios |
| Tests | JUnit 5, Mockito, Testcontainers, WireMock | Prueban contra Postgres y Kafka reales |
| Contenedores | Dockerfile multi-stage, Docker Compose | Todo levanta con un comando |
| Proceso | GitHub Spec Kit con Claude Code en VS Code | El spec se define y revisa antes del código |

Spring Boot 3.5 [terminó su soporte open source con la versión 3.5.16](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/). Es suficiente para este laboratorio, pero un proyecto nuevo debería usar 4.x.

**Fuera del alcance:** autenticación, Kubernetes, interfaz web, reembolsos y conciliación automática.

## System design

El core es la dependencia más frágil, así que `payment-api` lo aísla detrás de un solo cliente.

```mermaid
flowchart TB
  client["Cliente"] -->|"POST /api/v1/payments"| filter
  subgraph api["payment-api"]
    filter["CorrelationIdFilter"] --> controller["PaymentController"] --> service["PaymentService"]
    service --> repo["PaymentRepository"]
    service --> core["CoreBankClient<br/>pool, timeouts, circuit breaker, retry"]
    service --> pub["EventPublisher<br/>después del commit"]
    consumer["EventConsumer<br/>reintentos y DLT"]
  end
  repo -->|"JDBC, HikariCP"| pg[("PostgreSQL")]
  core -->|"HTTP, 1 s y 2 s"| bank["mock-core-bank<br/>OK, SLOW, ERROR, FLAKY"]
  pub --> topic["Kafka: payment-processed"]
  topic --> consumer
  consumer -->|"tras 3 reintentos"| dlt["Kafka: payment-processed-dlt"]
```

Para mantener solo dos servicios, el consumidor de Kafka vive dentro de `payment-api`. En producción sería otro servicio, por ejemplo notificaciones o conciliación.

## Flujo de un pago y contrato

Cada pago termina en un estado guardado y un código HTTP que dice la verdad.

```mermaid
flowchart TB
  a{"¿Request válido?"} -->|no| e400["400, no se guarda nada"]
  a -->|sí| k{"¿Idempotency-Key nueva?"}
  k -->|no| rep["Mismo código y cuerpo equivalente<br/>409 si sigue en curso<br/>422 si cambió el body"]
  k -->|sí| p["Guardar PENDING y commit"]
  p --> c{"¿Circuito cerrado y hay conexión?"}
  c -->|no| e503["503 FAILED"]
  c -->|sí| t{"¿Responde antes de 2 s?"}
  t -->|no| e504["504 UNKNOWN, se consulta sin repetir el cobro"]
  t -->|sí| r{"¿Respuesta 2xx?"}
  r -->|no| e502["502 FAILED"]
  r -->|sí| ok["201 APPROVED o DECLINED<br/>commit y luego evento"]
```

El pago se guarda como `PENDING` antes de llamar al core, en su propia transacción. Repetir la misma llave con el mismo body devuelve el mismo código y un cuerpo equivalente, también para 502, 503 y 504. Tras un 502 o 503 no hubo cobro, así que el cliente puede intentarlo otra vez con una llave nueva. Tras un 504 no debe hacerlo mientras el pago siga en `UNKNOWN`, porque podría cobrar dos veces.

En este laboratorio, un 5xx del core significa que no cobró. Un core real tendría que garantizarlo en su contrato.

### Endpoints

| Servicio | Endpoint | Uso |
| --- | --- | --- |
| `payment-api` | `POST /api/v1/payments` | Crea un pago; exige `Idempotency-Key` |
| `payment-api` | `GET /api/v1/payments/{id}` | Consulta el estado, útil tras un 504 |
| payment-api | POST /api/v1/payments/{id}/reconcile | Resuelve un pago UNKNOWN consultando al core, con Retry |
| `mock-core-bank` | `POST /core/v1/authorizations` | Aprueba hasta 10000 y rechaza montos mayores |
| mock-core-bank | GET /core/v1/authorizations/{paymentId} | Dice si el core autorizó ese pago; 404 si nunca lo recibió |
| `mock-core-bank` | `PUT /admin/mode` | Cambia el comportamiento del core |
| Ambos | `/actuator/health/liveness` y `/readiness` | Health checks |

```json
{
  "merchantId": "store-001",
  "amount": 150.75,
  "currency": "BRL",
  "cardNumber": "4111111111111111"
}
```

Modos del core: `OK` responde en 50 ms, `SLOW` tarda 3 s, `ERROR` responde 503 y `FLAKY` falla con 500 la mitad de las veces.

El core registra la autorización antes de aplicar la demora, así que en `SLOW` el cobro ocurre aunque `payment-api` reciba un timeout. Los modos `ERROR` y `FLAKY` también afectan la consulta; `SLOW` solo demora el cobro.

### Valores iniciales

| Parámetro | Valor |
| --- | --- |
| Connect timeout y read timeout | 1 s y 2 s |
| Pool HTTP hacia el core | 20 conexiones |
| Espera máxima por una conexión del pool HTTP | 500 ms |
| HikariCP `maximum-pool-size` | 10 |
| Circuit breaker: ventana y mínimo de llamadas | 10 y 5 |
| Circuit breaker: umbral de fallos | 50 % |
| Circuit breaker: tiempo abierto | 10 s |
| Circuit breaker: llamadas en half-open | 3 |
| Consumidor de Kafka | 3 reintentos, luego DLT |
| Retry de la consulta al core | 3 intentos, espera inicial de 200 ms, backoff ×2 con jitter |

Son puntos de partida para el laboratorio. En producción se ajustan con mediciones.

### Decisión: Retry en la consulta, no en el cobro

Resilience4j se aplica en las dos llamadas al core, con una regla distinta para cada una:

| Llamada | Circuit Breaker | Retry | Por qué |
| --- | --- | --- | --- |
| Cobrar: `POST` al core | Sí | No | Tras un timeout, repetir puede cobrar dos veces |
| Consultar: `GET` al core | Sí | Sí | Leer varias veces no cambia nada |

Así se resuelve un pago `UNKNOWN`: `reconcile` consulta al core y guarda `APPROVED`, `DECLINED` o, si el core responde 404, `FAILED`. Si resulta aprobado o rechazado, publica el evento. Repetir la llave original devuelve desde entonces el resultado actualizado. Si se agotan los intentos, el pago sigue en `UNKNOWN` y `reconcile` responde 503.

En la feature 002, `reconcile` también acepta un pago en `PENDING` con más de 60 segundos, que es lo que queda si el sistema cae a mitad del cobro. Uno más reciente responde 409, porque el cobro puede seguir en curso.

Detalles de la configuración:

- Retry [envuelve a Circuit Breaker por defecto](https://resilience4j.readme.io/docs/getting-started-3), así que cada intento cuenta en la ventana del circuito.
- El fallback de la consulta va en `@Retry`. Si va en `@CircuitBreaker`, puede ocultar la excepción y el reintento no ocurre.
- Se reintentan timeouts, fallos de conexión y 5xx. No se reintentan 404 ni un circuito abierto.
- TimeLimiter queda fuera porque es para llamadas asíncronas; aquí corta el read timeout.

## Reglas del proyecto

Estas reglas valen para todo el código del repo. Si una regla estorba, se cambia aquí antes de romperla en el código.

### Código

1. Organiza `payment-api` por responsabilidad: `api`, `domain`, `persistence`, `corebank`, `messaging`, `observability`.
2. El controller solo valida y traduce HTTP. Las decisiones de negocio viven en `PaymentService`.
3. Usa `record` para los DTO y nunca expongas entidades JPA en el API.
4. Inyecta dependencias por constructor, con campos `final`.
5. Usa `BigDecimal` para montos y `NUMERIC(15,2)` en la base de datos. Nunca `double`.
6. Pon timeouts, pool y umbrales en `application.yml`, no en el código.
7. No agregues una librería ni una abstracción que ningún spec necesite.

### Pagos y resiliencia

1. Toda llamada al core tiene connect timeout de 1 s y read timeout de 2 s.
2. Nunca mantengas una transacción de base de datos abierta mientras esperas al core. Usa `spring.jpa.open-in-view=false`.
3. La unicidad de `Idempotency-Key` es por comercio y la garantiza un índice `UNIQUE` sobre `merchantId` y la llave, no un `if` en Java.
4. Un timeout deja el pago en `UNKNOWN` y no se vuelve a cobrar, porque el core pudo haber cobrado. Se resuelve consultando al core, y solo esa consulta usa Retry.
5. El evento se publica después del commit. El consumidor tolera mensajes repetidos.
6. El circuit breaker cuenta timeouts, fallos de conexión y 5xx. No cuenta errores 4xx.

### Errores HTTP

1. Todo error sale como `ProblemDetail`, desde un único `@RestControllerAdvice`.
2. Un error nunca responde 200. Un pago rechazado sí es un resultado válido: responde 201 con `DECLINED`.
3. El mensaje no expone stack traces, SQL ni nombres internos.

Los errores siguen [RFC 9457, que reemplaza a RFC 7807](https://rfc-editor.org/info/rfc9457).

### Seguridad y logs

1. El número de tarjeta completo nunca se guarda ni se registra. Solo se conservan los últimos 4 dígitos.
2. Para detectar un body distinto con la misma llave, guarda un HMAC-SHA256 del request. Un hash simple de una tarjeta se puede adivinar por fuerza bruta.
3. Los secretos llegan por variables de entorno. `.env` no se sube y `.env.example` sí.
4. Cada request deja una línea JSON con `correlationId`, `status` y `latencyMs`.
5. Usa solo tarjetas de prueba, como `4111111111111111`.

### Commits

Usa [Conventional Commits](https://raw.githubusercontent.com/conventional-commits/conventionalcommits.org/refs/heads/master/content/v1.0.0/index.md), en inglés y en imperativo: el mensaje declara qué hace el commit.

```text
<type>(<scope>): <verbo en imperativo + qué cambia>

<por qué, solo si no es obvio>
```

- **Tipos:** `feat`, `fix`, `test`, `refactor`, `docs`, `build`, `chore`.
- **Scopes:** `payment-api`, `core-bank`, `infra`, `specs`.
- **Primera línea:** máximo 72 caracteres y sin punto final.
- **Tamaño:** un comportamiento por commit, junto con sus tests.
- **Condición:** `./mvnw verify` pasa antes de cada commit.
- **Ramas:** una por feature, por ejemplo `feat/001-payment-authorization`.

| Bien | Mal |
| --- | --- |
| `feat(payment-api): enforce idempotency key on payments` | `added idempotency` |
| `fix(payment-api): mask card number in request logs` | `fix bug` |
| `build(infra): add multi-stage Dockerfiles` | `docker, kafka and tests` |

## Tests

Los tests unitarios prueban decisiones sin levantar Spring. Los de integración prueban que las piezas reales funcionan juntas. `./mvnw test` corre los primeros y `./mvnw verify` corre todos.

| Tipo | Nombre | Herramientas | Qué prueba |
| --- | --- | --- | --- |
| Unitario | `*Test` | JUnit 5, Mockito, AssertJ | Estados del pago, llave repetida, máscara de tarjeta |
| Web | `*Test` | `@WebMvcTest` | Validación, códigos HTTP y formato `ProblemDetail` |
| Integración | `*IT` | Testcontainers, WireMock | Flujo completo con Postgres, Kafka y un core simulado |

Estos casos de integración son obligatorios:

1. Un pago aprobado responde 201, queda guardado y publica un evento.
2. La misma llave con el mismo body devuelve el mismo pago y llama al core una sola vez.
3. Dos requests simultáneos con la misma llave producen un solo cobro.
4. La misma llave con otro body responde 422.
5. Un core que tarda 3 s responde 504 y deja el pago en `UNKNOWN`.
6. Tras varios fallos, el circuito se abre, responde 503 y deja de llamar al core.
7. Un mensaje que falla siempre termina en la dead letter topic.
8. El número de tarjeta completo no aparece en los logs ni en la base de datos.
9. Si la consulta al core falla dos veces y luego responde, `reconcile` resuelve el pago `UNKNOWN` sin crear otro cobro.

Reglas al escribirlos:

- Nombra el test por su comportamiento: `returnsStoredPaymentWhenKeyIsRepeated`.
- Usa Postgres real, no H2, porque el índice `UNIQUE` y los tipos deben comportarse igual que en producción.
- Espera eventos con Awaitility, nunca con `Thread.sleep`.
- No borres ni desactives un test para que pase el build.

## Fuentes

- [Spring Boot 3.5.16 y fin del soporte open source](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/)
- [RFC 9457, Problem Details for HTTP APIs](https://rfc-editor.org/info/rfc9457)
- [Best practices for Claude Code](https://code.claude.com/docs/en/best-practices.md)
- [Resilience4j con Spring Boot](https://resilience4j.readme.io/docs/getting-started-3)
- [Spec Kit: guía de Spec-Driven Development](https://github.github.io/spec-kit/quickstart.html)
- [Claude Code en VS Code](https://code.claude.com/docs/en/vs-code.md)
