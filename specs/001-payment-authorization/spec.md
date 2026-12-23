# Feature Specification: Autorización de pagos

**Feature Branch**: `feat/001-payment-authorization`

**Created**: 2026-12-23

**Status**: Draft

**Input**: User description: "Autorización de pagos. Un comercio envía un pago con tarjeta y recibe
si fue aprobado o rechazado. Si repite la misma solicitud, recibe el mismo resultado y nunca se
cobra dos veces, ni con solicitudes simultáneas. Si el banco no responde a tiempo, el pago queda
con resultado desconocido y no se vuelve a cobrar. El comercio puede consultar el estado de un
pago. El banco se simula con un servicio que puede responder normal, lento, con error o de forma
intermitente. Sigue el flujo, los estados y los códigos de docs/DESIGN.md. Debe cubrir los tests de
integración 1 a 5 (el 1 sin el evento) y el 8. Fuera de alcance: Circuit Breaker, Retry,
reconciliación, mensajería e imágenes Docker de los servicios."

Los códigos de respuesta aparecen en esta especificación porque son parte del contrato con el
comercio. El flujo y el contrato completos están en `docs/DESIGN.md`.

## Clarifications

### Session 2026-12-23

- Q: ¿La llave de idempotencia es única en todo el sistema o solo dentro de cada comercio? → A: por
  comercio, con un índice `UNIQUE` sobre `merchantId` y la llave.
- Q: ¿Cómo se resuelve un pago que queda en `PENDING` porque el sistema cayó a mitad del cobro? →
  A: en la feature 002, `reconcile` también acepta un `PENDING` con más de 60 segundos; uno más
  reciente responde 409. En la 001 solo queda anotado, sin código.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Cobrar un pago con tarjeta (Priority: P1)

Un comercio envía un pago (comercio, monto, moneda y número de tarjeta) con una llave de
idempotencia y recibe si el banco lo aprobó o lo rechazó.

**Why this priority**: es el valor principal; sin cobro no hay nada que proteger ni consultar.

**Independent Test**: enviar un pago con el banco en modo normal y comprobar la respuesta y que el
pago quedó guardado, sin el número de tarjeta completo en los datos ni en los registros.

**Acceptance Scenarios**:

1. **Given** el banco responde normal, **When** el comercio envía un pago de hasta 10000 con una
   llave nueva, **Then** recibe 201 con estado `APPROVED` y el identificador del pago, que queda
   guardado.
2. **Given** el banco responde normal, **When** el comercio envía un pago mayor que 10000,
   **Then** recibe 201 con estado `DECLINED`.
3. **Given** una solicitud con datos inválidos o sin llave de idempotencia, **When** se envía,
   **Then** recibe 400, no se guarda nada y no se llama al banco.
4. **Given** cualquier pago procesado, **When** se revisan los datos guardados y los registros,
   **Then** el número de tarjeta completo no aparece; solo se conservan los últimos 4 dígitos.

---

### User Story 2 - Repetir una solicitud sin cobrar dos veces (Priority: P1)

Un comercio que no está seguro de haber recibido la respuesta repite la solicitud con la misma
llave y obtiene el mismo resultado, sin un segundo cobro.

**Why this priority**: un cobro duplicado es el peor fallo posible; va junto con la historia 1.

**Independent Test**: enviar la misma solicitud dos veces, y también dos a la vez, y contar las
llamadas que recibe el banco.

**Acceptance Scenarios**:

1. **Given** un pago ya resuelto, **When** se repite la misma llave con el mismo contenido,
   **Then** recibe el mismo código y un cuerpo equivalente, y el banco fue llamado una sola vez.
2. **Given** una llave nueva, **When** llegan dos solicitudes iguales al mismo tiempo, **Then** se
   hace un solo cobro; la otra recibe 409 si el pago sigue en curso, o el resultado de ese pago
   si ya terminó.
3. **Given** una llave ya usada por el comercio, **When** se envía con un contenido distinto,
   **Then** recibe 422 y no se llama al banco.
4. **Given** un pago que terminó en 502, 503 o 504, **When** se repite la misma llave con el mismo
   contenido, **Then** recibe el mismo código y un cuerpo equivalente, sin llamar al banco.

---

### User Story 3 - Saber qué pasó cuando el banco falla (Priority: P2)

Cuando el banco tarda, falla o no está disponible, el comercio recibe una respuesta que dice la
verdad: que no se cobró, o que no se sabe.

**Why this priority**: protege al comercio de dar por fallido un cobro que sí ocurrió. Depende de
que ya exista el flujo de cobro.

**Independent Test**: enviar pagos con el banco en modo lento, con error, intermitente y apagado,
y comprobar código y estado en cada caso.

**Acceptance Scenarios**:

1. **Given** el banco tarda 3 segundos, **When** se envía un pago, **Then** el comercio recibe 504,
   el pago queda en `UNKNOWN` y el banco recibió una sola solicitud de cobro.
2. **Given** el banco responde con error, **When** se envía un pago, **Then** recibe 502 y el pago
   queda en `FAILED`.
3. **Given** no se puede establecer conexión con el banco, **When** se envía un pago, **Then**
   recibe 503 y el pago queda en `FAILED`.
4. **Given** el banco es intermitente, **When** se envían varios pagos, **Then** cada uno termina
   en `APPROVED` o `DECLINED` (201), o en `FAILED` (502), con un solo intento de cobro.

---

### User Story 4 - Consultar el estado de un pago (Priority: P3)

El comercio consulta un pago por su identificador y ve su estado actual.

**Why this priority**: es útil sobre todo tras un 504, pero el cobro funciona sin ella.

**Independent Test**: crear un pago, consultarlo por su identificador y comparar.

**Acceptance Scenarios**:

1. **Given** un pago existente, **When** el comercio lo consulta, **Then** recibe 200 con el estado
   actual (`PENDING`, `APPROVED`, `DECLINED`, `FAILED` o `UNKNOWN`) y sin el número de tarjeta
   completo.
2. **Given** un identificador que no existe, **When** se consulta, **Then** recibe 404.

### Edge Cases

- El banco recibe la solicitud pero la conexión se corta antes de responder, o responde éxito con
  un contenido que no se entiende: no se sabe si cobró, así que el pago queda en `UNKNOWN` (504).
- El sistema cae entre guardar el pago y conocer el resultado: el pago queda en `PENDING` y repetir
  la llave responde 409. No se vuelve a cobrar. En la feature 002, `reconcile`
  resolverá los `PENDING` de más de 60 segundos; uno más reciente responderá 409. En esta feature
  no hay código para resolverlo.
- No hay conexión disponible hacia el banco dentro de la espera máxima: la solicitud no salió, así
  que responde 503 con `FAILED`.
- El banco responde un error de tipo 4xx: se trata como cualquier respuesta no exitosa (502,
  `FAILED`).
- Una solicitud rechazada con 400 no consume la llave: puede corregirse y reenviarse con ella.
- Dos solicitudes simultáneas del mismo comercio con la misma llave y distinto contenido: una cobra
  y la otra recibe 422.
- Dos comercios usan la misma llave: se crean dos pagos distintos, cada uno con su cobro y su
  resultado. Ninguno recibe 409 ni 422 por la llave del otro.
- Tras un 504, el comercio envía el mismo cobro con una llave nueva mientras el pago sigue en
  `UNKNOWN`: el sistema no puede detectarlo, porque una llave nueva es un pago nuevo, y podría
  cobrar dos veces. Evitarlo le corresponde al comercio.

## Requirements *(mandatory)*

### Functional Requirements

**Cobro**

- **FR-001**: El sistema MUST aceptar un pago con identificador de comercio, monto, moneda, número
  de tarjeta y una llave de idempotencia.
- **FR-002**: El sistema MUST responder 400, sin guardar nada ni llamar al banco, si falta la llave
  o un dato es inválido: comercio vacío o de más de 64 caracteres; monto que no sea mayor que
  cero, con más de 2 decimales o con más de 13 dígitos enteros; moneda que no sea un código de 3
  letras; tarjeta que no tenga entre 13 y 19 dígitos; llave vacía o de más de 255 caracteres.
  La moneda se acepta en minúsculas y se convierte a mayúsculas antes de calcular la huella del
  contenido, así que `brl` y `BRL` son el mismo contenido. Los decimales del monto se cuentan como
  vienen escritos: `150.500` responde 400, y `150.5` y `150.50` son el mismo contenido.
- **FR-003**: El sistema MUST guardar el pago como `PENDING`, de forma definitiva, antes de llamar
  al banco.
- **FR-004**: El sistema MUST hacer como máximo un intento de cobro por pago.
- **FR-005**: El sistema MUST terminar cada pago según esta tabla:

  | Situación | Código | Estado del pago |
  | --- | --- | --- |
  | El banco aprueba | 201 | `APPROVED` |
  | El banco rechaza | 201 | `DECLINED` |
  | El banco responde con un código que no es de éxito | 502 | `FAILED` |
  | No se logra enviar la solicitud al banco | 503 | `FAILED` |
  | La solicitud salió y no hay respuesta útil a tiempo | 504 | `UNKNOWN` |

- **FR-006**: El sistema MUST esperar como máximo 1 segundo para conectar con el banco y 2 segundos
  para recibir su respuesta.
- **FR-007**: Las respuestas 502, 503 y 504 MUST incluir el identificador del pago, para que el
  comercio pueda consultarlo.

**Idempotencia**

- **FR-008**: Cada llave de idempotencia MUST identificar un solo pago por comercio, incluso con
  solicitudes simultáneas. La unicidad de comercio y llave MUST garantizarla la base de datos.
  FR-009 a FR-011 se refieren a llaves del mismo comercio.
- **FR-009**: Repetir una llave con el mismo contenido MUST devolver el mismo código y un cuerpo
  equivalente (los mismos campos con los mismos valores), sin llamar al banco.
- **FR-010**: Repetir una llave cuyo pago sigue en curso MUST responder 409.
- **FR-011**: Usar una llave existente con contenido distinto MUST responder 422.

**Consulta**

- **FR-012**: El comercio MUST poder consultar un pago por su identificador; si no existe, el
  sistema MUST responder 404.

**Datos sensibles y errores**

- **FR-013**: El número de tarjeta completo MUST NOT guardarse ni aparecer en registros ni en
  respuestas, en el sistema de pagos ni en el banco simulado. Solo MAY conservarse los últimos 4
  dígitos.
- **FR-014**: Lo que se guarde para comparar el contenido de una llave repetida MUST NOT permitir
  adivinar el número de tarjeta.
- **FR-015**: Todo error MUST tener el mismo formato estándar (RFC 9457) y MUST NOT exponer
  detalles internos. Un pago rechazado no es un error.

**Banco simulado**

- **FR-016**: El banco simulado MUST aprobar montos de hasta 10000 y rechazar los mayores.
- **FR-017**: El banco simulado MUST permitir cambiar su comportamiento mientras funciona: normal
  (responde en 50 ms), lento (tarda 3 s), error (responde 503) e intermitente (falla con 500 la
  mitad de las veces).

**Verificación**

- **FR-018**: La feature MUST incluir tests unitarios y estos casos de integración obligatorios de
  `docs/DESIGN.md`:

  | Caso | Comportamiento | Historia |
  | --- | --- | --- |
  | 1 (sin evento) | Pago aprobado: 201 y queda guardado | 1 |
  | 2 | Misma llave y contenido: mismo pago, una sola llamada al banco | 2 |
  | 3 | Dos solicitudes simultáneas: un solo cobro | 2 |
  | 4 | Misma llave con otro contenido: 422 | 2 |
  | 5 | Banco que tarda 3 s: 504 y `UNKNOWN` | 3 |
  | 8 | La tarjeta completa no está en registros ni en datos guardados | 1 |

### Key Entities

- **Pago**: un intento de cobro. Tiene identificador, comercio, monto, moneda, últimos 4 dígitos de
  la tarjeta, estado y fechas. Nace `PENDING` y termina en `APPROVED`, `DECLINED`, `FAILED` o
  `UNKNOWN`.
- **Registro de idempotencia**: relaciona un comercio y una llave con un único pago,
  la huella no reversible del contenido original y la respuesta que se devolvió.
- **Modo del banco simulado**: comportamiento actual (normal, lento, error o intermitente).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: En el 100 % de las repeticiones y solicitudes simultáneas de un comercio con la
  misma llave, el banco recibe como máximo una solicitud de cobro.
- **SC-002**: El comercio recibe una respuesta en menos de 4 segundos, incluso cuando el banco no
  responde.
- **SC-003**: El 100 % de los pagos sin respuesta útil del banco quedan en `UNKNOWN` y ninguno se
  vuelve a cobrar.
- **SC-004**: Cero apariciones del número de tarjeta completo en datos guardados y registros.
- **SC-005**: Todo pago que recibió 201, 502, 503 o 504 puede consultarse y muestra un estado
  coherente con ese código.
- **SC-006**: Los seis casos de integración obligatorios pasan junto con todos los demás tests.

## Assumptions

- La llave de idempotencia es única por comercio y no expira. Como no hay autenticación, el comercio
  es el `merchantId` que llega en la solicitud.
- "Mismo contenido" compara los valores de los datos; el orden de los campos o los espacios no
  cuentan.
- Tras un 502 o 503 no hubo cobro, así que el comercio puede intentarlo otra vez con una llave
  nueva. Tras un 504 no debe hacerlo mientras el pago siga en `UNKNOWN`, porque podría cobrar dos
  veces.
- Un error del banco significa que no cobró, como fija `docs/DESIGN.md` para este laboratorio.
- No hay autenticación: cualquiera que conozca el identificador de un pago puede consultarlo.
- Solo se usan tarjetas de prueba, como `4111111111111111`. No se valida el dígito de control.

## Out of Scope

- Circuit Breaker, Retry y reconciliación de pagos `UNKNOWN` y de `PENDING` antiguos (feature 002),
  incluida la consulta de autorizaciones en el banco simulado.
- `correlationId`, logs JSON y health checks.
- Mensajería y publicación de eventos (feature 003).
- Imágenes Docker de los servicios (feature 003).
- Autenticación, reembolsos, interfaz web y conciliación automática.
