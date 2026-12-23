# Contrato: `mock-core-bank` (puerto 8081)

## `POST /core/v1/authorizations`

```json
{
  "paymentId": "2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f",
  "merchantId": "store-001",
  "amount": 150.75,
  "currency": "BRL",
  "cardNumber": "4111111111111111"
}
```

**200**:

```json
{ "paymentId": "2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f", "status": "APPROVED" }
```

`APPROVED` hasta 10000 inclusive; `DECLINED` por encima. En este laboratorio, un 5xx significa que
no cobró.

## `PUT /admin/mode`

```json
{ "mode": "SLOW" }
```

**204**. Un modo desconocido responde 400.

| Modo | Comportamiento del cobro |
| --- | --- |
| `OK` | Responde en 50 ms |
| `SLOW` | Responde tras 3 s |
| `ERROR` | 503 |
| `FLAKY` | 500 la mitad de las veces |

Los errores son `ProblemDetail`. La consulta de autorizaciones llega en la 002.
