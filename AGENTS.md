# Audit Log Service

## Repo Map

- `src/main/java/com/example/auditlog/domain` contains framework-free domain types and repository ports.
- `src/main/java/com/example/auditlog/application/append` contains the write use case.
- `src/main/java/com/example/auditlog/application/query` contains the read use case.
- `src/main/java/com/example/auditlog/persistence` adapts Spring Data JPA and PostgreSQL to the domain ports.
- `src/main/java/com/example/auditlog/api/append` exposes `POST /api/v1/audit-events`.
- `src/main/java/com/example/auditlog/api/query` exposes `GET /api/v1/audit-events`.
- `src/main/resources/db/migration` contains Flyway migrations.
- `.specs/` contains product requirements, design, and API contracts.

## Commands

- `./gradlew build`
- `./gradlew test`

## The Invariant

**Audit events are append-only. Never add application UPDATE or DELETE behavior for audit events. Never weaken or remove the database trigger that rejects UPDATE and DELETE. Query code must never touch the append/write path.**

## Layering Rules

- `domain` has no Spring, web, or JPA imports.
- API code depends on application code.
- Application code depends on domain code.
- Persistence implements domain ports.
- Query code lives separately from append code and must stay read-only.

## Test Discipline

Do not delete or weaken failing tests to make them pass. If a test is wrong, fix it in a separate commit and justify the correction.

Use DTOs in the API layer, `jakarta.validation` at the HTTP edge, and enums for `action` and `outcome`.
