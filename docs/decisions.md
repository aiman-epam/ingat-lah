# Decisions log

A short entry per slice: what we built, why, and what else we considered.
This feeds the README section on why we chose each tool.

---

## Slice 1: Foundation

### What we built
- `pom.xml` on Spring Boot 4.2 / Java 21 with JPA, Flyway, Validation, AspectJ, `uuid-creator`,
  MapStruct, springdoc and Testcontainers.
- `docker-compose.yml` (repo root) running PostgreSQL 17. Credentials come from `.env` (gitignored).
  `.env.example` is the template.
- `application.yaml` reads every connection setting from env vars. `DB_PASSWORD` has no default.
- Flyway `V1__create_users_and_tasks.sql`, with `ddl-auto=validate` so Hibernate checks the entities
  against the schema at startup.
- `BaseEntity` with a UUID v7 id assigned in Java, plus `User` and `Task` entities.
- `ResponseUtil`, the one response shape for every endpoint.
- `GlobalExceptionHandler` (`@RestControllerAdvice`) and four custom exceptions (400/403/404/409).
- `ServiceLoggingAspect`, which logs each `@Service` method call with its duration in ms.
- `GET /api/health`, which checks the database and answers 200 or 503 in the `ResponseUtil` shape.

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Schema management | Flyway + `ddl-auto=validate` | Schema changes are versioned SQL that gets reviewed in PRs. `validate` fails fast if an entity and the schema drift apart | Liquibase (XML/YAML changelogs, more than we need). `ddl-auto=update` (unreviewed, can't be rolled back, not safe for production) |
| Primary keys | UUID v7 from `uuid-creator`, set in the entity's field initializer | Time-ordered, so B-tree inserts stay close to sequential (unlike v4). Safe to expose in URLs (unlike sequential ints). Known before save, so it can be used in `equals`/`hashCode` and in history rows | `BIGSERIAL` (guessable ids). UUID v4 (random inserts fragment the index). Hibernate `@UuidGenerator` (the brief asks for Java-side generation with uuid-creator). Postgres 18 `uuidv7()` (we're on 17) |
| `Persistable` on `BaseEntity` | `isNew()` is tracked with a transient flag | With a pre-assigned id, Spring Data treats every entity as existing and calls `merge` (an extra SELECT before each INSERT). `Persistable` makes `save()` call `persist` | A `@Version` column (also fixes this and adds optimistic locking, but changes the schema) |
| Entity equality | `equals`/`hashCode` on id, proxy-aware via `Hibernate.getClass` | The id never changes, so the hash stays stable inside `Set`s. Lombok's `@EqualsAndHashCode` would touch lazy associations | Leaving identity equality in place (breaks when comparing detached entities) |
| Enums in DB | `VARCHAR` + `CHECK` constraint, `@Enumerated(STRING)` | Readable in SQL, and safe to reorder in Java | Postgres native `ENUM` (adding values needs `ALTER TYPE` and extra Hibernate mapping). `ORDINAL` (breaks silently on reorder) |
| Timestamps | `TIMESTAMPTZ` + `Instant`, Hibernate `time_zone=UTC` | Stores an absolute instant, so it doesn't depend on the server's time zone | `TIMESTAMP` without zone + `LocalDateTime` (ambiguous) |
| Response shape | `ResponseUtil` + `ResponseEntity` | The brief requires one shape. The HTTP status stays the only status code | RFC 7807 `ProblemDetail` (Spring's default for errors, but a different shape from success responses) |
| Error handling | One advice extending `ResponseEntityExceptionHandler` | Spring MVC errors (unknown URL, wrong method, malformed JSON, type mismatch) keep their correct 404/405/400 instead of falling into the generic 500. We only override how the body is built | A plain `@RestControllerAdvice` (would need a handler for each of ~15 Spring exceptions or they become 500s) |
| 500 responses | Generic message, full stack trace only in the server log | Never leak internals to clients | Returning `ex.getMessage()` (leaks SQL, class names) |
| Logging aspect | `@Around` on `@within(@Service)` public methods. Logs method name and ms, not arguments | One place to see what ran and how long it took. Skipping arguments means passwords and tokens never reach the logs | Spring Boot Actuator/Micrometer `@Timed` (metrics, not log lines). A logging line in each service (repetitive) |
| Health endpoint | Custom controller → `HealthService` → `DataSource.isValid` | The brief asks for it in the `ResponseUtil` shape. It also exercises the layering and the aspect | Spring Boot Actuator `/actuator/health` (better for ops, but its own JSON shape. Can be added later for infrastructure probes) |
| Local DB | docker-compose with Postgres 17, `.env` for secrets | One command to get the same DB version as tests | Spring Boot's `spring-boot-docker-compose` auto-start (more magic, ties app startup to Docker) |
| Test DB | Testcontainers `@ServiceConnection` with `postgres:17-alpine` | Tests run against the same engine and migrations as production | H2 (different SQL dialect, hides Postgres-specific bugs) |
| Package layout | By feature (`user`, `task`, `health`) + `common` | Code that changes together sits together | By layer (`controller/`, `service/`, ...) (spreads one feature across many folders) |
| MapStruct config | `defaultComponentModel=spring`, `unmappedTargetPolicy=ERROR`, Lombok ordered first via `lombok-mapstruct-binding` | Mappers can be injected. A new field that nobody maps fails the build instead of silently being null | `WARN` policy (easy to miss) |
