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

> **Revised:** the token moved from a Bearer header to an HttpOnly cookie, and CSRF protection was added.
> See "Slice 2 revision" below. Rows marked *(replaced)* describe the first version.

### What we built
- `POST /api/auth/register`: validates the request, normalizes the email (trim + lowercase), returns 409 if
  it's already taken, hashes the password with BCrypt, and returns 201 with the user (no hash).
- `POST /api/auth/login`: checks credentials through Spring Security's `AuthenticationManager` and returns
  `{accessToken, tokenType: "Bearer", expiresIn}` *(replaced: the token is now a cookie)*.
- `GET /api/users/me`: the logged-in user. It's the simplest proof that a token works end to end.
- `SecurityConfig`: stateless, CSRF off *(replaced: CSRF is now on)*, no form login or basic auth. Public routes are register, login,
  health and Swagger. Everything else needs a token.
- `JwtTokenProvider` (JJWT, HS256): subject = user id, plus `email` and `iss` claims, 1h expiry by default.
  The key comes from `JWT_SECRET`. The app refuses to start if the key is missing, not Base64, or under 256 bits.
- `JwtAuthenticationFilter`: reads `Authorization: Bearer ...` *(replaced: reads the cookie)* and fills the security context.
  No database call per request.
- `RestAuthenticationEntryPoint` (401) and `RestAccessDeniedHandler` (403) write `ResponseUtil` JSON.
  The 401 message says why: "Authentication required", "Invalid token" or "Token has expired".
- `GlobalExceptionHandler` now maps `AuthenticationException` to 401 and `AccessDeniedException` to 403
  when they're thrown inside a controller (e.g. wrong password at login).

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Token type *(transport replaced, see revision)* | Stateless JWT, HS256 with one shared secret | One backend signs and verifies, so a symmetric key is enough. No session store, and it scales horizontally | Server sessions + cookie (needs CSRF protection and sticky or shared sessions). RS256 key pair (only useful when other services verify tokens) |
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
- No refresh tokens or server-side revocation (logout was added in the revision, but it only clears the cookie). A token is valid until it expires (1h). Revocation would need a
  denylist or short-lived access tokens plus refresh tokens.
- No CORS config. The Angular dev server can use a proxy to `/api`. If the frontend calls the API from another
  origin, we'll add `CorsConfigurationSource` with an allowed-origins env var.
- Swagger has no "Authorize" (bearer) button yet. That's planned for slice 6.

---

## Slice 2 revision: JWT in an HttpOnly cookie + CSRF tokens

### What changed
- Login no longer returns the token. It sets an `access_token` cookie (`HttpOnly; Secure; SameSite=Strict;
  Path=/api; Max-Age=<JWT expiry>`) and returns `{user, expiresIn}`.
- `JwtAuthenticationFilter` reads that cookie. Bearer headers are no longer accepted.
- CSRF protection is on for every POST/PUT/PATCH/DELETE, including register and login. It uses Spring Security's
  `csrf.spa()`: an `XSRF-TOKEN` cookie readable by JS, echoed back in the `X-XSRF-TOKEN` header.
- `GET /api/auth/csrf` gives a client its first CSRF token. `CsrfCookieFilter` also sets the cookie on any
  response that doesn't have one yet.
- `POST /api/auth/logout` clears the cookie (JS can't delete an HttpOnly cookie). It's public, so a user with an
  expired token can still log out, but it's CSRF-protected.
- The CSRF token is rotated on login and logout.
- A CSRF failure returns 403 "Invalid or missing CSRF token". Swagger UI is set to send the CSRF header.

### Flow for the Angular app
1. On start-up: `GET /api/auth/csrf`. The browser stores `XSRF-TOKEN`.
2. `POST /api/auth/login`. Angular's `HttpClient` adds `X-XSRF-TOKEN` automatically (for same-origin relative URLs).
3. Later requests: the browser sends `access_token` on its own, and Angular adds the CSRF header to unsafe methods.
4. `POST /api/auth/logout`.

This relies on the API being same-origin with the app. In development that means the Angular dev-server proxy
to `/api`. In production, serve both behind one host. Angular doesn't attach the XSRF header to absolute
cross-origin URLs.

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Where the JWT lives | HttpOnly cookie | JavaScript can't read it, so an XSS bug can't steal the token and use it elsewhere. (XSS can still make requests while the page is open. CSP and output encoding remain the real XSS defence) | `Authorization` header + `localStorage` (simple, no CSRF risk, but any XSS can read the token). Token in memory only (lost on refresh) |
| CSRF defence | Spring's double-submit cookie (`csrf.spa()`) | It matches Angular's built-in `XSRF-TOKEN` → `X-XSRF-TOKEN` behaviour, so the frontend needs no extra code. It's stateless and fits the JWT design | Synchronizer token in a server session (needs sessions). `SameSite` cookies alone (defence in depth, not a full fix: same-site subdomains and older browsers) |
| `SameSite` | `Strict` on both cookies | The cookies are only needed for the SPA's own API calls, never on top-level navigation from another site, so `Strict` costs nothing | `Lax` (also sends the cookie on top-level GET navigation from other sites) |
| Cookie scope | `access_token` on `Path=/api`. `XSRF-TOKEN` on `Path=/` | The JWT goes only to the API. The CSRF cookie must be readable by the SPA on any route | Both on `/` |
| `Secure` flag | On by default (`COOKIE_SECURE`) | HTTPS-only cookies in production. Browsers count `http://localhost` as secure, so dev still works | Off by default (easy to ship to prod by mistake) |
| CSRF on login/register | Protected | Blocks login CSRF, where an attacker signs the victim into the attacker's account | Exempting them (common, but leaves that hole open) |
| CSRF rotation | Only on login and logout. Spring's per-authentication rotation is turned off with `NullAuthenticatedSessionStrategy` | Spring treated every JWT-authenticated request as a "new login" and reissued the token on each one. We saw this in testing: every `GET /me` returned new `XSRF-TOKEN` cookies, which would cause random 403s on parallel requests | Keeping the default (breaks the SPA). Never rotating |
| Eager CSRF cookie | `CsrfCookieFilter` reads the lazy token on each request | Spring creates the token lazily, so without this a plain GET never sets the cookie and the first POST fails | Only `GET /api/auth/csrf` (breaks if the cookie disappears mid-session) |
| Bearer header | Removed | One auth mechanism. A header-based path would also need its own CSRF exemption | Accepting both (more surface, two code paths to keep secure) |
| Login body | `{user, expiresIn}` | The SPA can't read the cookie, so it gets the profile and expiry it needs to show the user and plan re-login | Empty body + `GET /me` (one more round trip) |

### Trade-offs to remember
- **Non-browser clients** (curl, Postman, mobile apps) now need a cookie jar and must send `X-XSRF-TOKEN` taken
  from the `XSRF-TOKEN` cookie. If a mobile app is added later, it may want a separate Bearer-token flow.
- Logout clears the cookie but doesn't revoke the JWT. A copied token stays valid until it expires. That's
  acceptable because the cookie is HttpOnly, but a denylist would be needed for "log out everywhere".
