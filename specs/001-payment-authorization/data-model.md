# Data Model: Autorización de pagos

Una sola tabla: el pago y su registro de idempotencia son uno a uno.

## Tabla `payments` (`V1__create_payments.sql`)

| Columna | Tipo | Nulo | Nota |
| --- | --- | --- | --- |
| `id` | `UUID` | no | Clave primaria, la genera Hibernate |
| `merchant_id` | `VARCHAR(64)` | no | Máximo 64 (FR-002) |
| `idempotency_key` | `VARCHAR(255)` | no | |
| `request_hmac` | `CHAR(64)` | no | HMAC-SHA256 en hexadecimal |
| `amount` | `NUMERIC(15,2)` | no | `CHECK (amount > 0)` |
| `currency` | `CHAR(3)` | no | En mayúsculas |
| `card_last4` | `CHAR(4)` | no | Único dato de la tarjeta |
| `status` | `VARCHAR(10)` | no | `CHECK` con los cinco estados |
| `response_status` | `SMALLINT` | sí | 201, 502, 503 o 504; nulo mientras está en curso |
| `created_at` | `TIMESTAMPTZ` | no | |
| `updated_at` | `TIMESTAMPTZ` | no | |

`CONSTRAINT uq_payments_merchant_key UNIQUE (merchant_id, idempotency_key)`

## Validación de entrada (400, no se guarda nada)

| Dato | Regla |
| --- | --- |
| `Idempotency-Key` | Obligatoria, no vacía, máximo 255 |
| `merchantId` | No vacío, máximo 64 |
| `amount` | Mayor que cero, máximo 13 enteros y 2 decimales escritos (`150.500` no vale) |
| `currency` | 3 letras, también minúsculas; se convierte a mayúsculas antes del HMAC |
| `cardNumber` | De 13 a 19 dígitos; sin dígito de control |

## Estados

```mermaid
stateDiagram-v2
  [*] --> PENDING
  PENDING --> APPROVED: 201
  PENDING --> DECLINED: 201
  PENDING --> FAILED: 502 o 503
  PENDING --> UNKNOWN: 504
```

En la 001 ningún estado final cambia. Un `PENDING` que quede por una caída se resuelve en la 002.

## Modo del banco simulado

`OK` (inicial), `SLOW`, `ERROR`, `FLAKY`. Vive en memoria.
