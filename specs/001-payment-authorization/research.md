# Research: Autorización de pagos

El stack y los valores vienen de `docs/DESIGN.md`. Aquí está lo que el diseño no fijaba.

## 1. Un solo intento de cobro en HttpClient 5

- **Decisión**: `disableAutomaticRetries()` y `disableRedirectHandling()`.
- **Por qué**: la estrategia por defecto reintenta ante 429 y 503 sin importar el método, así que
  repetiría el `POST`. Una redirección 307 también lo reenviaría. Ambas rompen FR-004.
- **Alternativa descartada**: una estrategia propia de reintento; en la 001 no se reintenta nada.
- **Comprobación**: un `IT` responde 503 desde WireMock y verifica una sola llamada.

## 2. Timeouts y pool

- **Decisión**: `ConnectionConfig` (connect 1 s, socket 2 s) y `RequestConfig` (response 2 s,
  connection request 500 ms). Pool con `maxTotal` y `maxPerRoute` en 20. Todo en `application.yml`.
- **Por qué**: el `maxPerRoute` por defecto es 5; con un solo destino, el pool real sería de 5.
- **Nota**: el socket timeout mide silencio entre lecturas, no la duración total. Basta para este
  core simulado. El peor caso es 0,5 s + 1 s + 2 s, dentro de los 4 s de SC-002.

## 3. Cómo se clasifica cada fallo

`CoreBankClient` usa `exchange()` y devuelve un `CoreResult`, no lanza excepciones de negocio.

| Lo que ocurre | Resultado | HTTP | Estado |
| --- | --- | --- | --- |
| 2xx con `APPROVED` o `DECLINED` | `APPROVED` / `DECLINED` | 201 | igual |
| Respuesta no 2xx (incluye 3xx y 4xx) | `ERROR_RESPONSE` | 502 | `FAILED` |
| `ConnectionRequestTimeoutException`, `ConnectTimeoutException`, `HttpHostConnectException`, `UnknownHostException` | `NOT_SENT` | 503 | `FAILED` |
| Read timeout, conexión cortada, 2xx ilegible o cualquier otro `IOException` | `NO_RESPONSE` | 504 | `UNKNOWN` |

- **Por qué el último es el caso por defecto**: ante la duda, el core pudo haber cobrado.
- **Cuidado**: `ConnectTimeoutException` hereda de `SocketTimeoutException`; se evalúa antes.

## 4. Idempotencia: insertar primero

- **Decisión**: insertar el `PENDING` con `saveAndFlush`. Si salta
  `uq_payments_merchant_key`, leer la fila existente y decidir, en este orden:
  HMAC distinto → 422; sin respuesta guardada → 409; si no, repetir la respuesta.
- **Por qué**: un `SELECT` previo no resiste dos solicitudes simultáneas.
- **Alternativa descartada**: `INSERT ... ON CONFLICT DO NOTHING` nativo; evita la excepción, pero
  duplica en SQL el mapeo de la entidad.

## 5. Transacciones

- **Decisión**: `PaymentService` sin `@Transactional`. Cada llamada al repositorio abre y cierra
  la suya: insertar `PENDING`, llamar al core sin transacción, guardar el resultado.
- **Por qué**: principio III. Si falla el segundo guardado, el pago queda `PENDING` y repetir la
  llave responde 409: no se cobra otra vez.

## 6. Qué se guarda de la respuesta

- **Decisión**: se guarda `response_status`. El cuerpo se reconstruye con los datos de la fila,
  que no cambia tras terminar. El monto se normaliza a 2 decimales y las fechas a microsegundos
  antes de guardar, para que la repetición sea equivalente (FR-009).
- **Por qué**: el `ProblemDetail` sigue saliendo de un solo sitio y no se guarda JSON duplicado.
  En la 002, el pago reconciliado devuelve el resultado actualizado sin reescribir nada más.
- **Alternativa descartada**: guardar el JSON de respuesta. Daría una copia exacta, pero obliga a
  generar el cuerpo HTTP dentro del servicio de negocio.

## 7. Huella del request

- **Decisión**: HMAC-SHA256 sobre `merchantId`, monto sin ceros finales, moneda en mayúsculas y
  tarjeta, cada campo precedido de su longitud. Secreto en `IDEMPOTENCY_HMAC_SECRET`, sin valor
  por defecto: si falta, el servicio no arranca.
- **Por qué**: compara valores, no texto JSON (`150.5` y `150.50` son iguales), y sin el secreto no
  se puede adivinar la tarjeta. La longitud evita que dos campos distintos se confundan.

## 8. Tarjeta fuera de los logs

- **Decisión**: el `record` del request enmascara la tarjeta en `toString`; no se registran
  cuerpos, valores rechazados ni parámetros SQL; el log `wire` de HttpClient queda apagado.
- **Por qué**: el número viaja al core, así que un log de depuración lo expondría.

## 9. Banco simulado

- **Decisión**: el modo vive en memoria y empieza en `OK`. En la 001 no guarda autorizaciones.
- **Por qué**: solo las necesita la consulta de la 002 (principio VII).

## 10. Build y tests

- **Decisión**: el padre es `spring-boot-starter-parent` 3.5.16, que ya fija Surefire y Failsafe
  3.5.6; solo se activan los goals `integration-test` y `verify`. Wrapper de tipo `only-script`
  (3.3.4) con Maven 3.9.16. Los tests usan `wiremock-standalone` 3.13.3, con alcance `test`.
- **Por qué**: `standalone` trae su Jetty reubicado dentro del jar, así que no entra en conflicto
  con la versión de Jetty que gestiona Spring Boot (12.0.36). Tampoco con la de Jackson.
- **Alternativa descartada**: el artefacto `wiremock`, que expone esas dependencias al classpath.

## 11. PostgreSQL local

- **Decisión**: imagen `postgres:17-alpine` en Compose y en Testcontainers. Compose publica el
  puerto `${POSTGRES_PORT:-5433}`.
- **Por qué**: en esta máquina el servicio `postgresql-x64-15` ya ocupa el 5432.
