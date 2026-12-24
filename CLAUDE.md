# Payment Authorization Gateway

Laboratorio de autorización de pagos con Java y Spring Boot. Se desarrolla con GitHub Spec Kit.
Quien usa este repo quiere entender cada decisión: explica el porqué en español, breve.
Specs y documentación en español. Código y commits en inglés.

Entorno: Windows, VS Code y Git Bash. Usa comandos de Bash.

Principios del proyecto: @.specify/memory/constitution.md

## Fuentes de verdad

- Arquitectura, contrato, valores y reglas: `docs/DESIGN.md`
- Feature actual: `spec.md`, `plan.md` y `tasks.md` en su carpeta de `specs/`
- Si el código debe apartarse del spec, propón primero el cambio al spec y espera aprobación.

## Comandos

- Tests unitarios: `./mvnw test`
- Todos los tests (requiere Docker): `./mvnw verify`
- Verificación final (requiere Docker): `./mvnw clean verify`
- Un solo test unitario: `./mvnw -pl payment-api test -Dtest=PaymentServiceTest`
- Un solo test de integración: `./mvnw -pl payment-api verify -Dit.test=PaymentIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false`
- Levantar el entorno: `docker compose up --build`

## Forma de trabajar

- Implementa solo la feature y las tareas pedidas. No agregues librerías que el plan no incluya.
- Una parte termina cuando `./mvnw clean verify` pasa. Muestra la salida.
- La verificación final siempre lleva `clean`: sin él, una corrida leyó un resumen viejo de los
  tests de integración.
- No borres, desactives ni debilites un test para que pase el build.
- No hagas commit, push ni pull request hasta que se te pida.

## Commits

Conventional Commits en inglés e imperativo: `<type>(<scope>): <description>`, máximo 72 caracteres.

- Tipos: feat, fix, test, refactor, docs, build, chore
- Scopes: payment-api, core-bank, infra, specs
- Un comportamiento por commit, junto con sus tests
- Ejemplo: `feat(payment-api): enforce idempotency key on payments`
