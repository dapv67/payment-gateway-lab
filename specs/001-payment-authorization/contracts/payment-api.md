# Contrato: `payment-api` (puerto 8080)

## `POST /api/v1/payments`

Cabecera obligatoria: `Idempotency-Key`.

```json
{ "merchantId": "store-001", "amount": 150.75, "currency": "BRL", "cardNumber": "4111111111111111" }
```

### 201 Created

`Location: /api/v1/payments/{id}`. `status` es `APPROVED` o `DECLINED`.

```json
{
  "id": "2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f",
  "merchantId": "store-001",
  "amount": 150.75,
  "currency": "BRL",
  "cardLast4": "1111",
  "status": "APPROVED",
  "createdAt": "2026-12-23T15:00:00.123456Z",
  "updatedAt": "2026-12-23T15:00:00.234567Z"
}
```

### Errores (`application/problem+json`)

| Código | Cuándo | `paymentId` |
| --- | --- | --- |
| 400 | Falta la llave o un dato es inválido | no |
| 409 | La llave pertenece a un pago en curso | no |
| 422 | La llave ya se usó con otro contenido | no |
| 502 | El core respondió un código que no es 2xx | sí |
| 503 | La solicitud no llegó a enviarse al core | sí |
| 504 | Se envió y no hubo respuesta útil; no repetir con otra llave | sí |
| 500 | Fallo interno, sin detalles | no |

```json
{
  "type": "about:blank",
  "title": "Gateway Timeout",
  "status": 504,
  "detail": "The core bank did not answer in time. The payment result is unknown.",
  "instance": "/api/v1/payments",
  "paymentId": "2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f"
}
```

Repetir la llave con el mismo contenido devuelve el mismo código y un cuerpo
equivalente: los mismos campos con los mismos valores.

## `GET /api/v1/payments/{id}`

- **200**: el mismo cuerpo que el 201, con `status` `PENDING`, `APPROVED`, `DECLINED`, `FAILED` o
  `UNKNOWN`.
- **404**: `ProblemDetail`. Un `id` que no es UUID responde 400.
