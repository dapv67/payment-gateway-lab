# Quickstart: validar la autorización de pagos

Describe cómo comprobar la feature una vez implementada. Contratos en [contracts/](contracts/).

## Requisitos

- Java 21 y Docker Desktop en marcha (`docker info` sin errores).
- Copiar `.env.example` a `.env` y poner un `IDEMPOTENCY_HMAC_SECRET` propio.

## Tests

```bash
./mvnw test     # unitarios y web (*Test)
./mvnw verify   # además los de integración (*IT), requiere Docker
```

Se espera `BUILD SUCCESS`, con los casos 1 a 5 y 8 de `docs/DESIGN.md` entre los `*IT`.

## Entorno manual

```bash
docker compose up -d                                        # PostgreSQL en el 5433
./mvnw -q package -DskipTests
java -jar mock-core-bank/target/mock-core-bank-*.jar        # terminal 2
set -a; source .env; set +a                                 # terminal 3
java -jar payment-api/target/payment-api-*.jar
```

```bash
pay() {  # pay <llave> <monto>
  curl -i -X POST http://localhost:8080/api/v1/payments \
    -H "Content-Type: application/json" -H "Idempotency-Key: $1" \
    -d "{\"merchantId\":\"store-001\",\"amount\":$2,\"currency\":\"BRL\",\"cardNumber\":\"4111111111111111\"}"
}
mode() {  # mode OK|SLOW|ERROR|FLAKY
  curl -i -X PUT http://localhost:8081/admin/mode \
    -H "Content-Type: application/json" -d "{\"mode\":\"$1\"}"
}
```

| Paso | Se espera |
| --- | --- |
| `pay k1 150.75` | 201 `APPROVED` |
| `pay k1 150.75` otra vez | 201, cuerpo equivalente |
| `pay k1 99` | 422 |
| `pay k2 10000.01` | 201 `DECLINED` |
| `mode SLOW; pay k3 10` | 504 con `paymentId`; el `GET` muestra `UNKNOWN` |
| `mode ERROR; pay k4 10` | 502; `FAILED` |
| Detener `mock-core-bank`; `pay k5 10` | 503; `FAILED` |
| `curl -i http://localhost:8080/api/v1/payments/<id>` | 200 con el estado |

Para comprobar la tarjeta, ni los logs ni la tabla deben contener `4111111111111111`:

```bash
docker compose exec postgres sh -c 'psql -U $POSTGRES_USER -d $POSTGRES_DB -c "select * from payments"'
```
