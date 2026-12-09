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

---

## Slice 2: Auth

### What we built
- `POST /api/auth/register`: validates the request, normalizes the email (trim + lowercase), returns 409 if
  it's already taken, hashes the password with BCrypt, and returns 201 with the user (no hash).
- `POST /api/auth/login`: checks credentials through Spring Security's `AuthenticationManager` and returns
  `{accessToken, tokenType: "Bearer", expiresIn}`.
- `GET /api/users/me`: the logged-in user. It's the simplest proof that a token works end to end.
- `SecurityConfig`: stateless, CSRF off, no form login or basic auth. Public routes are register, login,
  health and Swagger. Everything else needs a token.
- `JwtTokenProvider` (JJWT, HS256): subject = user id, plus `email` and `iss` claims, 1h expiry by default.
  The key comes from `JWT_SECRET`. The app refuses to start if the key is missing, not Base64, or under 256 bits.
- `JwtAuthenticationFilter`: reads `Authorization: Bearer ...` and fills the security context.
  No database call per request.
- `RestAuthenticationEntryPoint` (401) and `RestAccessDeniedHandler` (403) write `ResponseUtil` JSON.
  The 401 message says why: "Authentication required", "Invalid token" or "Token has expired".
- `GlobalExceptionHandler` now maps `AuthenticationException` to 401 and `AccessDeniedException` to 403
  when they're thrown inside a controller (e.g. wrong password at login).

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Token type | Stateless JWT, HS256 with one shared secret | One backend signs and verifies, so a symmetric key is enough. No session store, and it scales horizontally | Server sessions + cookie (needs CSRF protection and sticky or shared sessions). RS256 key pair (only useful when other services verify tokens) |
| What's in the token | `sub` = user id, `email`, `iss`, `iat`, `exp`. No roles | The id is all the services need for owner/assignee checks. Fewer claims means less stale data | Putting the full profile in the token (goes stale, makes tokens bigger) |
| Per-request user lookup | None. The principal is rebuilt from the claims | No DB call on every request | Loading the user on every request (catches deleted users immediately, but costs a query per request) |
| Login check | `AuthenticationManager` + `DaoAuthenticationProvider` + `UserDetailsService` | Spring's provider compares against a dummy hash when the email doesn't exist, so response time doesn't reveal which emails are registered. "Unknown email" and "wrong password" both return the same 401 | Manual `findByEmail` + `matches` (easy to leak timing and which emails exist) |
| Password hashing | BCrypt, cost 10 (the Spring default) | Slow on purpose, salted, the standard in Spring Security | Argon2 (stronger, needs Bouncy Castle). PBKDF2 |
| 72-byte limit | `@Size(max = 72)` plus a byte-length check in the service | BCrypt rejects input over 72 bytes. `@Size` counts characters, so a password with multi-byte characters could pass validation and then fail with a 500 | Pre-hashing the password with SHA-256 (works, but non-standard) |
| Bad token on a public route | The filter records the reason and lets the request continue | A stale token in the browser shouldn't block login. Protected routes still get a 401 with the reason | Rejecting in the filter (would break login/register for clients with a stale token) |
| JWT JSON library | `jjwt-gson` | Boot 4 is Jackson 3 only. `jjwt-jackson` would pull in Jackson 2, and the IDE would then suggest the wrong `ObjectMapper` | `jjwt-jackson` (two Jackson versions on the classpath). `jjwt-orgjson` (works too, less common) |
| Filter registration | Created with `new` inside `SecurityConfig`, not a bean | Spring Boot also registers every `Filter` bean as a servlet filter, so it would run twice, once outside the security chain | `@Component` + `FilterRegistrationBean` with registration turned off (more code) |
| `@Component` vs `@Service` | Business logic (`AuthServiceImpl`, `UserServiceImpl`) is `@Service`. Security plumbing (`JwtTokenProvider`, `AuthUserDetailsService`) is `@Component` | The logging aspect targets `@Service`. Token parsing runs on every request and would flood the log | Logging everything |
| Email uniqueness | Stored trimmed and lowercased (in `User.setEmail`), plain `UNIQUE` | `Bob@x.com` and `bob@x.com` are the same account. Normalizing in the entity setter means no code path can skip it | `citext` extension, or a unique index on `lower(email)` (both make every query remember to lowercase) |
| Register response | 201 + user, no token. The client logs in next | Matches the register → login flow in the brief, and keeps the two endpoints single-purpose | Auto-login on register (one less call, two jobs in one endpoint) |
| Test secret | A random key generated per test run with `DynamicPropertyRegistrar` | No secret committed, not even a test one | A fixed key in test properties |
| Secrets in logs | Records with passwords override `toString()`. `AuthUser.toString()` hides the hash. The aspect never logs arguments | Defense in depth: one careless `log.info("{}", request)` shouldn't leak a password | Relying on "nobody will log that" |

### Not done yet (on purpose)
- No refresh tokens or logout/revocation. A token is valid until it expires (1h). Revocation would need a
  denylist or short-lived access tokens plus refresh tokens.
- No CORS config. The Angular dev server can use a proxy to `/api`. If the frontend calls the API from another
  origin, we'll add `CorsConfigurationSource` with an allowed-origins env var.
- Swagger has no "Authorize" (bearer) button yet. That's planned for slice 6.
