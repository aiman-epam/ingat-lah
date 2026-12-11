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
| Primary keys | UUID v7 from `uuid-creator`, set in the entity's field initializer | Time-ordered, so B-tree inserts stay close to sequential (unlike v4). Safe to expose in URLs (unlike sequential ints). Known before save, so it can be used in `equals`/`hashCode` and for foreign keys before the first flush | `BIGSERIAL` (guessable ids). UUID v4 (random inserts fragment the index). Hibernate `@UuidGenerator` (the brief asks for Java-side generation with uuid-creator). Postgres 18 `uuidv7()` (we're on 17) |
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

---

## Slice 1 revision: review fixes

### What changed
- **Response `timestamp` is Malaysia time** (`Asia/Kuala_Lumpur`, UTC+8), in the same `yyyy-MM-dd HH:mm:ss` format. It no
  longer depends on the server's time zone. Checked by running the app with the JVM forced to UTC.
- **The health check answers 503 in about 3 s** when the database is down (it took about 30 s). `hikari.connection-timeout`
  is now 3000 ms.
- **Postgres is published on `127.0.0.1` only** in `docker-compose.yml`.
- **`DataIntegrityViolationException` is split.** A unique-key violation (SQLState `23505`) returns 409. Any other
  integrity error (NOT NULL, CHECK, foreign key) returns 500. The unique-violation log line has the constraint name,
  not the database message, which contains the conflicting value (for example an email address).
- A `@WebMvcTest` (`GlobalExceptionHandlerTest`) now covers the status and body shape of every mapping.

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Timestamp zone | Fixed `Asia/Kuala_Lumpur` in `ResponseUtil` | The people using the app are in Malaysia, and "what time is it" in a response should match their clock. Fixing the zone in code means a container running in UTC gives the same answer as a laptop | The server's default zone (changes between machines). UTC (unambiguous, but not what was asked for) |
| Timestamp vs data fields | Only the envelope `timestamp` is Malaysia time. Data fields such as `createdAt` stay UTC ISO-8601 instants (`...Z`), and the database stays UTC | An instant with a `Z` is unambiguous and the browser can show it in any local zone. The envelope field is a plain string for people reading logs or responses | Malaysia time everywhere (loses the offset in the data, and every consumer must know the zone). A zone-aware format for the envelope (`+08:00`) would be clearer, but the brief fixed the format |
| Health check wait | `hikari.connection-timeout: 3000` | A probe should get an answer, not hold a request thread for 30 s. The `isValid(2)` call only starts after a connection is obtained, so it cannot bound the wait | A separate short-timeout connection just for health (more code). Leaving the default |
| Compose port | `127.0.0.1:${DB_PORT}:5432` | `.env.example` ships a placeholder password. Anyone who copies it unchanged would otherwise expose a database on every network interface | Leaving it open and documenting it |
| Integrity errors | Unique violation is 409, everything else is 500 | A conflict is something the client can fix. A NOT NULL or CHECK failure means our validation missed it, so hiding it behind a 409 would send people looking in the wrong place | Mapping all of them to 409 (the first version). Mapping them to 400 (blames the client for a server bug) |

### Trade-offs to remember
- With `connection-timeout` at 3 s, a request that waits for a connection when the pool is exhausted also fails after 3 s
  instead of 30 s. That is the intended behaviour for an API, but raise it if you see spurious failures under load.
- Two time formats are now in responses (Malaysia envelope time and UTC data instants). Frontend code should format the
  data fields, and treat `timestamp` as display-only.

### Known limits (deferred)
- The logging aspect writes an INFO line per service call, so a health probe every few seconds adds noise, and an expected
  business exception is logged twice (aspect and handler).
- `HandlerMethodValidationException` returns one message per parameter, not per field. No endpoint uses it yet.
- Email uniqueness is case-sensitive in the database. Emails are lowercased in the entity (slice 2), but a
  `lower(email)` unique index would enforce it in the database.
- `BaseEntity` creates a UUID every time Hibernate instantiates an entity, including when loading rows. It is cheap,
  and generating ids in Java before the first save is the requirement.
