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
- No refresh tokens or server-side revocation *(done later: see "Slice 2 refresh tokens")*. Revocation would need a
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
- Logout clears the cookie but doesn't revoke the JWT *(later: logout now revokes the refresh token, and the access token lives 15 min)*. A copied token stays valid until it expires. That's
  acceptable because the cookie is HttpOnly, but a denylist would be needed for "log out everywhere".

---

## Slice 2 refresh tokens

### What we built
- The access token (JWT, `access_token` cookie) now lasts **15 minutes** instead of 1 hour.
- **Refresh token:** 32 random bytes from `SecureRandom`, base64url-encoded, in an HttpOnly `refresh_token`
  cookie with `Path=/api/auth`, so the browser only sends it to the auth endpoints. Lifetime is **7 days**,
  and each refresh issues a new 7-day token, so active users stay logged in.
- Migration **V2** adds the `refresh_tokens` table. It stores only the SHA-256 hash, plus `family_id`,
  `expires_at`, `revoked_at` and `revoked_reason`.
- `POST /api/auth/refresh` (public, CSRF-protected) swaps the refresh token for a new access token and a new
  refresh token. On failure it returns 401 and clears both cookies.
- **Rotation:** every refresh token works once. Using it revokes it (`ROTATED`) and creates the next one in the
  same family.
- **Reuse detection:** if a rotated token comes back after the grace window, the whole family is revoked
  (`REUSE_DETECTED`) and a warning is logged. The legitimate user then has to log in again.
- **Grace window (10s):** a token rotated less than 10s ago is still accepted once more, as long as its
  family is still alive. That way two tabs or parallel 401s refreshing together don't trigger reuse detection.
- `POST /api/auth/logout` now revokes the family (`LOGOUT`) on the server as well as clearing the cookies.
- A nightly job (`RefreshTokenCleanupJob`, 03:00) deletes expired rows.
- New `UnauthorizedException` → 401, alongside the four custom exceptions from the brief.

### Flow for the Angular app
- **On any 401** from a normal API call: call `POST /api/auth/refresh` **once**, then retry the original request.
  Don't rely on the 401 message. The access cookie's lifetime matches the token's, so after expiry the browser
  stops sending it and the message is "Authentication required", not "Token has expired".
- **Run only one refresh at a time** in the interceptor (one shared promise). The grace window covers races
  between tabs, not a client that keeps retrying.
- **If refresh returns 401**, send the user to the login page.

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Token format | Opaque random value, not a JWT | Revocation, rotation and reuse detection all need a server-side record, which cancels out the JWT's "no lookup" advantage. Same approach as Google, Auth0, Okta and Spring Authorization Server | JWT refresh token (can't be revoked unless it's also stored, at which point the signature adds nothing) |
| Storage | SHA-256 hex hash | A DB leak doesn't reveal usable tokens. A fast hash is safe because the input is 256 random bits, not a guessable password, and it lets us look a token up by its hash | BCrypt (needless cost, and its random salt rules out lookup by hash). Plain text (a DB leak becomes a session leak) |
| Rotation + families | Single use. Reusing a rotated token revokes the family | This is the OAuth 2.0 Security BCP (RFC 9700) recommendation for browser clients. Whichever side refreshes second (attacker or victim) exposes the theft | Reusable refresh tokens (a stolen one works silently for 7 days) |
| Grace window | 10s, only while the family has an active token | Without it, two tabs whose access tokens expire together would log the user out (we reproduced this: parallel refreshes now both return 200). The "family still active" check stops a replay from undoing a logout | No grace (logs users out at random). A longer window (gives an attacker more room) |
| Concurrency | `PESSIMISTIC_WRITE` lock on the token row | Two refreshes with the same token run one after the other, so the second sees the first one's rotation instead of both "winning" | Optimistic locking (needs a `version` column plus retry logic) |
| Revocation survives the error | `rotate()` uses `@Transactional(noRollbackFor = UnauthorizedException.class)` | Reuse detection revokes the family and then throws. A normal rollback would undo the revocation | Revoking in a separate `REQUIRES_NEW` transaction (more moving parts) |
| Lifetimes | Access 15 min, refresh 7 days, renewed on each refresh | A stolen access token is useful for at most 15 minutes. The refresh token can be revoked, so it can live longer | A fixed 7-day maximum regardless of activity (forces a weekly re-login. Could be added later as a family `max_expires_at`) |
| Refresh cookie path | `/api/auth` | Sent only to refresh and logout, not to every API call. Less exposure in logs and proxies | `/api` (sent with every request for no reason) |
| CSRF on refresh | Protected, and the CSRF token isn't rotated on refresh | A cross-site refresh would only replace the victim's cookies, but protecting it is consistent. Rotation stays tied to login and logout | Exempting `/refresh` |
| Cleanup | Daily `@Scheduled` DELETE of expired rows | Expired tokens are useless, even for reuse detection (they're rejected as expired anyway). Safe to run on several instances | No cleanup (the table grows forever). A DB-side job (`pg_cron`) |

### Not done (on purpose)
- **"Log out everywhere"** (revoke all of a user's families). The table supports it; it would be one repository
  method plus an endpoint.
- **A device/session list for the user** (needs a user-agent or label column).
- **An absolute session limit** (e.g. re-login after 30 days even if active).

---

## Slice 2 review fixes

An independent code review of the auth PR found real problems, mostly in the refresh-token code. Each fix below has a test
that fails without it (checked by breaking the fix on purpose and watching the test fail).

### What changed
- **A rotated token can be re-issued once in the grace window, not on every replay.** Migration `V4` adds
  `refresh_tokens.parent_id` (the token this one replaced). A rotated token may have at most two successors: the normal
  one and one grace-window re-issue.
- **Expiry is checked before the revoked checks.** An expired token is just rejected. Before, a token that had expired
  seconds ago but was rotated inside the grace window could still mint a fresh 7-day token.
- **Logout locks the whole session before revoking it.** `findAllByFamilyIdOrderById` takes row locks (in id order), then
  the bulk revoke runs as a new statement. Before, a logout racing with a refresh could miss the token that refresh created,
  and the session stayed alive for 7 days.
- **Login ends the previous session.** The `refresh_token` cookie the browser sends to `/api/auth/login` is revoked, so a
  second login (or a login as another user) does not leave the old session alive.
- **BCrypt runs outside database transactions** in `login` and `register`.
- **`expiration()` is no longer a `@Service` method**, so the logging aspect stops logging it on every login and refresh.
- **A signed token without a `sub` claim is rejected** (401) instead of throwing a `NullPointerException` (500).
- The refresh endpoint's javadoc said to refresh on "Token has expired". That message never arrives, because the browser
  drops the expired cookie. Clients must refresh on any 401.
- Tests: 50 in the branch, up from 1 (see below).

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Capping grace re-issues | `parent_id` on each token, allow a replay while the token has fewer than 2 successors | Exact: each rotated token gets one extra token at most, however many times it is replayed. The row lock on the replayed token makes the count safe | Allow a replay while the session has fewer than 2 live tokens (rejected: the unused token from the first race stays live for 7 days, so the next harmless race would log the user out). A boolean `grace_used` column (works, but `parent_id` also records lineage for debugging). Returning the already issued successor (impossible: only hashes are stored) |
| Expiry before revoked | Expired is checked first | An expired token must never produce a new token, and an expired replay is not evidence of theft, so it does not revoke the session | Keeping the old order |
| Logout race | Lock all rows of the session, then revoke in a second statement | The revoke runs with a fresh snapshot after the lock is granted, so it sees a token created by a refresh that committed while it waited. Consistent with how rotation already works (row locks) | `SERIALIZABLE` isolation (retries, wider impact). A per-session advisory lock (also works, but a new mechanism next to row locks). A `version` column (more schema for the same result) |
| Login revokes the cookie's session | `revoke(previous)` before `issue(user)` | One browser holds one session. Otherwise every login leaves a live 7-day session behind | Leaving it to expiry |
| BCrypt and transactions | No `@Transactional` on `login` and `register` | A 100 ms hash would hold a pooled connection each. A burst of logins could exhaust the pool. `saveAndFlush`, `issue` and `revoke` still run in their own short transactions | Keeping one transaction for atomicity (`register` is protected by the unique key, `login` by revoke-then-issue order) |
| Testing refresh tokens | Integration tests on a real PostgreSQL | Rotation, row locks, snapshots and bulk updates behave differently on a real database, so mocks would prove nothing about them | Mocking the repository |

### Testing notes worth remembering
- **A logout race is hard to test by chance.** A test that starts two threads at the same time passed even without the fix.
  The test that works holds a refresh transaction open on purpose, starts the logout while it is open, and then commits.
- **Do not use `csrf()` from spring-security-test in tests that check cookies.** It replaces the CSRF repository on the
  shared filter chain, and the replacement leaks into later tests in the same context. The controller tests send a real
  cookie and header pair instead.
- **`MockMvc` does not render `SameSite` on servlet cookies.** The `SameSite=Strict` of the `XSRF-TOKEN` cookie is verified
  by hand against Tomcat, not in `MockMvc` tests.

### Trade-offs to remember
- `V4` lives on this branch and `V3` on `feat/task-crud`. A fresh database applies `V1` to `V4` in order whichever PR merges
  first. A development database that already has `V3` needs to be reset to run this branch alone.
- A rotated token is replayable once more for 10 s. Someone holding a stolen, just-rotated token has that one window. The
  second replay is detected and revokes the session.

### Known limits (deferred, tracked in a follow-up issue)
- No rate limiting or lockout on `POST /api/auth/login` and `/register`. An attacker can guess passwords as fast as BCrypt
  allows. `register` also reveals which emails exist through its 409.
- A token for a user who no longer exists stays valid for up to 15 minutes, and `GET /api/users/me` then answers 404. No
  endpoint deletes users yet.
- Two live tokens can exist for one session after a grace re-issue. Both die with the session on logout or reuse detection.

---

## Slice 3: Task CRUD (personal tasks)

### What we built
- Endpoints, all behind the JWT cookie and CSRF:
  - `POST /api/tasks` (201)
  - `GET /api/tasks/{id}`
  - `PUT /api/tasks/{id}`
  - `PATCH /api/tasks/{id}/complete`
  - `DELETE /api/tasks/{id}` (soft delete)
- Migration **V3**:
  - adds `deleted_at`
  - makes `assignee_id` `NOT NULL`, backfilling it from `owner_id`. The FK is recreated without V1's `ON DELETE SET NULL`, which contradicted `NOT NULL`
  - limits `description` to `VARCHAR(2000)`, matching the API
  - adds indexes on `status`, `priority` and `deleted_at`

  The status/priority CHECKs and the `owner_id`/`assignee_id` indexes already existed in V1.
- On create, the owner comes from the JWT and the assignee is set to the owner. The request has no owner, assignee or
  status fields, so unknown JSON fields like `"assigneeId"` are simply ignored.
- `Task` changes status, completion and deletion only through `changeStatus`, `markDeleted` and `isCompleted`.
  `completedAt` is set when a task becomes `DONE` (via `PUT` or `/complete`) and cleared when it leaves `DONE`.
  `/complete` on a task that is already done returns 200 and changes nothing.
- `TaskResponse` shows the owner and assignee as `UserSummary {id, fullName}`. No email, no password hash.
- Bad enum or wrongly typed values in a body (e.g. `"priority": "URGENT"`) now return 400 with a field error in
  `data` (`"must be one of [LOW, MEDIUM, HIGH]"`), the same shape as validation errors. Malformed JSON stays a plain 400.
- Tests: 8 service unit tests (Mockito, real MapStruct mapper) and 11 `@WebMvcTest` controller tests. The
  controller tests run the app's real security chain (`WebMvcSecurityTestConfig`), so 401/403/CSRF behave as in
  production.

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| **Personal tasks first** | Only the owner can see or change a task. Teams come in a later slice | The smallest useful product: one user, their own list. It gets the core model, the access check and soft delete right before sharing adds membership, invites and roles. Personal tasks also stay private after teams arrive, so this mode never goes away | Building teams now (more schema and rules before anything works end to end). An "everyone sees everything" demo mode (would have to be removed later) |
| **One access check** | `TaskServiceImpl.findAccessibleTask(taskId, userId)` is the only way a service method loads a task. It calls the only owner-filtered query (`findByIdAndOwnerId`) | When teams arrive, "owner, or member of the task's team" changes one method and one query, not every endpoint. Nothing else in the code compares `owner_id` | Checking `task.getOwner().getId().equals(userId)` in each method (easy to forget on a new endpoint). `@PreAuthorize` with SpEL (the rule moves into annotation strings, harder to test and change) |
| **404 instead of 403** | Someone else's task, an unknown id and a deleted task all return the same 404 "Task not found" | A 403 confirms the id exists, which lets someone probe for other users' task ids. With 404, a caller can't tell "not yours" from "doesn't exist". GitHub does the same for private repositories | 403 for "exists but not yours" (more precise, but leaks existence. Was in the original issue text) |
| **Soft delete** | `deleted_at` timestamp. Hibernate `@SQLRestriction("deleted_at IS NULL")` hides deleted rows from every entity query, including `findById`. `@SQLDelete` turns an accidental `repository.delete()` into a soft delete too | A delete can be undone and nothing is lost: the row stays, and a restore or a purge job can be added later. (The personal history list hides deleted tasks on purpose, see ADR-0002. Team history keeps its own rows.) | Hard delete (a mistaken delete could not be undone, and team history rows would point at nothing). An `is_deleted` boolean (loses *when*). Hibernate 7 `@SoftDelete(strategy = TIMESTAMP)` (does the same, but hides the column from the entity, so code can't read `deletedAt`) |
| **`assignee_id` as a column on `tasks`** | One `NOT NULL` FK to `users`, set to the owner for now | A task has exactly one assignee, so a column is the simplest correct model: one join, easy to index and filter ("assigned to me" in slice 4). In team mode the rule becomes "assignee must be the owner or a team member". That's a check in the service, not a schema change | A `task_assignees` join table (only needed for several assignees per task, which isn't a requirement). Leaving it `NULL` until teams (every reader would need null handling for a value that is always the owner today) |
| Assignee `NOT NULL` now | V3 sets `NOT NULL` and removes `ON DELETE SET NULL` | The brief says the assignee is always set. The teams migration may relax this later if "unassigned" becomes a real state | Keeping V1's nullable column |
| `PUT` for update | Full replacement of title, description, status, priority and due date. Omitting description or due date clears it | No ambiguity about whether `null` means "unchanged" or "clear". Status is in `PUT` so a task can move `TODO → IN_PROGRESS` | `PATCH` with partial fields (needs a way to tell "absent" from "null", e.g. `JsonNullable`) |
| Status and completion rules | Live in the entity (`changeStatus`). Status has no setter | `PUT` and `/complete` can't disagree about `completedAt`, and MapStruct can't overwrite status by accident | Setting `completedAt` in each service method |
| Response user fields | `UserSummary {id, fullName}` | Enough for a task card. Email stays private, which matters once team members see each other's tasks | Reusing `UserResponse` (would expose email) |

### Kept from V1 (review)
- `completed_at` stays, though it isn't in the slice 3 field list. It answers "when was this finished" without
  a history table, and the personal history list (#5) sorts by it. Dropping it would need a new migration.

### Known limits
- (Dropped in V6, see "Dropping the unused task indexes" below.) `status` and `priority` each have their own index, as asked. On their own they help little (few distinct
  values). Slice 4 should check real query plans, and may replace them with a partial composite index such as
  `(owner_id, status) WHERE deleted_at IS NULL`.
- Soft-deleted tasks can't be restored through the API, and nothing purges them.

---

## Slice 3 review fixes

### What changed
- **A stale edit can no longer undelete a task.** `Task` is now `@DynamicUpdate`, so an update writes only the columns that
  changed. Before, Hibernate wrote every column. A request that loaded a task before it was deleted and saved after the delete
  wrote `deleted_at = NULL`, and the task came back. `TaskPersistenceTest` reproduces this on a real PostgreSQL with two
  persistence contexts: it failed before the fix and passes after.
- **Bad request bodies name the field.** A wrongly typed value always reports a field name (`body` when the path has only
  array positions), and a bad date says `must be a date like 2026-12-31`.
- Fixed the history wording in this file: soft delete is no longer justified by "history must stay readable" (personal history
  is a list of finished tasks, see ADR-0002).

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Stale edit vs delete | `@DynamicUpdate` | No schema change, and it fixes the actual failure (a column overwritten with an old value). Edits and deletes touch different columns, so they no longer collide | `@Version` optimistic locking: also detects two edits of the same field and answers 409, but adds a column and a retry story, and clients would have to send the version back. Worth adding if conflicting edits matter (for example in team mode). Locking the row on every update (a lock per edit for a rare race) |
| Error for unparseable values | Field name plus a format hint for dates | The client can show the message next to the field | The generic `has an invalid value` for everything |

### Reviewed and left as they are
- **Three single-column indexes (`status`, `priority`, `deleted_at`).** (Dropped in V6, see "Dropping the unused task indexes" below.) They were requested. On their own they help little,
  because each column has few distinct values. They should be replaced by an index that matches the real list query, for
  example `(owner_id, status) WHERE deleted_at IS NULL`, once the search slice (#4) exists and query plans can be checked.
- **V3 shrinks `description` to 2000 characters.** It would fail on a database that already holds a longer description. No
  such database exists (nothing is deployed), and V3 is applied on development databases, so it is not edited.
- **`@SQLDelete` uses the database clock and leaves `updated_at` alone**, while `markDeleted` uses the application clock. Only
  an accidental `repository.delete()` takes that path. Minor: left as it is.
- **No injected `Clock`.** Tests only assert that `completedAt` is set. Add one when a test needs to pin the time.

### Known limits
- Two edits of the same field at the same moment are last-write-wins (see `@Version` above).

---

## Slice 4: Task search (filter, sort, paginate)

### What we built
- `GET /api/tasks` lists the current user's tasks. Optional parameters: `status`, `priority`, `page` (from 0), `size`
  (default 20, capped at 100) and `sort=field,asc|desc`. The default is newest first. The page is returned in `data` as
  `{content, page, size, totalElements, totalPages}`.
- **Visibility is one Specification.** `TaskSpecifications.visibleTo(userId)` is the only place that says which tasks a user
  sees in a list. In personal mode that is "tasks I own". Teams (#8) will extend this one method. `hasStatus` and `hasPriority`
  are combined with it. Deleted tasks never match, because `@SQLRestriction` applies to every query.
- **Sort whitelist.** `TaskSortPolicy` accepts `createdAt`, `dueDate`, `completedAt`, `title`, `priority` and `status`. Any other
  field (including internal ones like `owner.passwordHash`) is a 400 that lists the allowed names.
- **Natural order for enums.** `priority` and `status` are stored as text, so a plain sort gives HIGH, LOW, MEDIUM. Two
  read-only `@Formula` columns turn them into ranks, so "priority descending" means HIGH first and "status ascending" follows
  the workflow (TODO, IN_PROGRESS, DONE).
- **Nulls last, in both directions,** for `dueDate` and `completedAt`: tasks without a value never push the real ones away.
- **Stable pages.** The task id is always added as the final sort key.
- **No N+1.** The page query joins owner and assignee, so a page costs two queries (the page and the count), however many
  tasks it holds. A test asserts it.
- **Bad values.** A wrong `status`, `priority` or a non-UUID id returns 400 with a field error in `data`, for example
  `{"status": "must be one of [TODO, IN_PROGRESS, DONE]"}`. Before, Spring's message named Java classes.
- 26 new tests (99 in total). Each rule below was checked by breaking it on purpose and watching a test fail.

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Filtering | Spring Data `Specification` | Each filter is a small named piece (`hasStatus`, `hasPriority`) that is added only when the parameter is present. A new filter is one more method. Typed and checked at compile time | One derived query per filter combination (`findByOwnerIdAndStatusAndPriority`, and every other mix). A single `@Query` with `(:status is null or ...)` (hard to read, and Postgres can plan it badly). Query by Example (no sorting rules, no OR, weak for ranges). QueryDSL (an extra code generator for a few filters) |
| Visibility | One `visibleTo` Specification | When teams arrive, the list and the single-task check change in one place each, and no other code compares `owner` with the user | An owner check in every query |
| Sorting | A whitelist of public names mapped to entity properties, anything else is a 400 | A client can no longer sort by `passwordHash`, or crash the query with an unknown property (which would be a 500). The public names can stay the same when the entity changes | Passing `sort` straight through to Spring Data (leaks the entity model, and bad names fail as 500). Ignoring unknown fields silently (hides client bugs) |
| Enum order | `@Formula` rank columns | Correct order with no schema change, and it sorts in the database, so paging still works | `@Enumerated(ORDINAL)` (breaks silently when someone reorders the enum). A PostgreSQL enum type (a migration and extra mapping, and enum order then follows declaration order). A `CASE` built into each query (more code per query). Sorting in Java (cannot page) |
| Page shape | Our own `PageResponse` record | The JSON is ours and stays the same across library upgrades. It carries only what the client needs | Returning Spring's `Page` (its JSON is not a stable contract, and Spring Data warns against serializing `PageImpl`) |
| Paging style | Offset paging (`page`, `size`) | What the issue asks for, and simple for a UI with page numbers. Personal task lists are small | Keyset (cursor) paging: faster for very deep pages, but no page numbers and more complex |
| Size and page values | Spring's default: page 0 is the first, size capped at 100, a negative page or a size below 1 falls back to the defaults. A page number whose offset would pass 2.1 billion rows is a 400 | One request cannot ask for the whole table. A negative page or a size below 1 is not worth an error. Spring caps the size but not the page, and a huge page overflows the integer offset, which used to be a 500 | A 400 for every bad page or size. Returning an empty page for a huge page number (would need an extra count query for a request nobody makes) |
| Indexes | **No new index.** The three single-column indexes from V3 stayed then, and were dropped in V6 (#27) | Measured on 150,000 tasks (500 for the heaviest user): the page query ran in 0.3 to 1.2 ms and the count in 0.15 ms, using the existing `idx_tasks_owner_id` and then a top-N sort of one user's rows. A composite index would add write cost for no gain at this size. The `status`, `priority` and `deleted_at` indexes were requested, so they stayed then (dropped in V6, see below). The list query does not use them | A partial composite index `(owner_id, created_at DESC) WHERE deleted_at IS NULL`: worth revisiting if a single user can have tens of thousands of tasks |

### Known limits
- The page query loads the full owner and assignee users, so password hashes were read into memory. They are never serialized
  (`TaskResponse` only has `id` and `fullName`). **Fixed by the credentials split (below): the hash is no longer on `users`.**
- If more than one parameter has a bad value, only the first is reported (Spring stops at the first conversion error).
- Offset paging gets slower for very deep pages. Not a concern for personal lists.
- The id tie-breaker is checked by a unit test. A database test cannot make PostgreSQL reorder tied rows on a small table.
- Not included: text search, date range filters, team visibility (#8), and the history list (#5), which will reuse these Specifications.

### Review fixes (slice 4)
An independent code review of the PR found four points: three fixed, one left as it is.
- **A huge page number was a 500.** `?page=50000000&size=100` overflows the integer offset. It is now a 400 ("Page number is too
  large"). Spring only caps the size.
- **`sort=title,asc,ignorecase` was silently case-sensitive.** The sort whitelist rebuilt each order and dropped the flag. It is
  kept now (it applies to text fields, and is ignored for the rank columns).
- **The default sort lived in two places** (the controller annotation and `TaskSortPolicy`). The policy now owns it, and the
  controller only sets the page size.
- **Left as it is: the rank columns are selected on every task load, not only in the list.** `@Formula` columns are part of the
  entity's select, so `findById`, update and delete also compute two `CASE` expressions per row. The cost is negligible. The
  alternatives (a stored generated column, or building the order from a `CASE` expression in each list query) are more code and,
  for the generated column, a migration. Revisit if a task table ever gets wide enough for this to show up.
- The tests that cover these were checked by removing each fix and confirming a failure.

---

## CI for the backend

### What we built
- `.github/workflows/ci.yml`: the CI workflow for the whole repository. For now it has one job, named `backend`. It runs on every pull request to `main`, on every push to `main`
  (so a broken `main` is noticed), and by hand (`workflow_dispatch`).
- It checks out the code, sets up Temurin Java 21 with the Maven cache, and runs `./mvnw -B -ntp verify` in `backend/`.
  `verify` compiles, runs all tests (on a real PostgreSQL through Testcontainers) and builds the runnable jar.
- It writes the test totals to the job summary, and on failure uploads the surefire reports for 7 days.
- Measured locally: the full `verify` takes about 27 s with all 102 tests, plus a 60 MB jar.

### Why these choices

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| File layout | One `ci.yml` for the checks of the whole repo, one job per app (`backend` now, `frontend` later, issue #17). A job that needs write access lives in its own workflow file (`dependency-graph.yml`) | One place for the shared setup (permissions, concurrency, runner pin) and one "CI" name. A required check matches the **job** name, so adding a job or renaming the file never breaks the ruleset. We run every job on every PR (no path filters), so separate files would not buy different triggers | One file per app (`backend.yml`, `frontend.yml`): fine, but the shared settings are repeated. CI and CD stay in separate files on purpose: CD has secrets and deploy rights and must never run on a PR |
| Maven goal | `verify`, not `test` | It also builds the jar, which catches failures that only appear at packaging time (plugin configuration, the Lombok exclusion). The jar is what will be deployed. There are no integration-test plugins, so the extra step is only the packaging | `test` alone (faster by the packaging step, but a broken jar would be found at deploy time) |
| When it runs | Every PR and every push to `main`, no path filters | A required check that is skipped never reports, so a docs-only PR would be stuck. Running on `main` after a merge shows a broken merge immediately | Path filters (a stuck docs PR), PRs only (a bad squash merge goes unnoticed) |
| Runner | `ubuntu-24.04`, not `ubuntu-latest` | `latest` changes under us without a commit, and a new image can break a build for no reason in our code. Bump it on purpose | `ubuntu-latest` |
| Actions | GitHub's own actions on major tags (`actions/checkout@v7`, `setup-java@v6`, `cache@v6`, `upload-artifact@v7`). **Any other publisher's action on a full commit hash** (`advanced-security/maven-dependency-submission-action@a64327a... # v6.0.1`) | A major tag takes safe fixes automatically, and GitHub itself maintains these. A tag on someone else's repository can be moved, but a commit hash cannot. SonarCloud enforces it: rule `githubactions:S7637` failed the dependabot PR until the third-party action was pinned | Pinning every action to a hash (stricter, more upkeep: Dependabot's Actions updates would then bump every hash) |
| Permissions | `contents: read`, and `pull_request`, not `pull_request_target` | The job reads the repository and nothing else. It uses no secrets, so a PR from a fork cannot reach anything | Default token permissions (broader than needed) |
| Concurrency | A new push to a PR cancels that PR's older run, `main` runs are never cancelled | Saves runner time without hiding a failure on `main` | No cancelling |
| Timeout | 15 minutes | A hung Testcontainers pull must not run for 6 hours (the default) | The default |

### What the first runs on GitHub showed (2026-12-13)
- **The very first run failed, and not because of our code.** The step `Test and package` stopped at the Maven wrapper:
  `wget: Failed to fetch .../apache-maven-3.10.2-bin.zip`. The URL is valid (HTTP 200 from elsewhere), and a plain re-run of the same
  job passed. The wrapper downloads Maven from Maven Central whenever nothing is cached, with no retry, so one network blip fails the job.
  The fix is two steps: cache `~/.m2/wrapper`, and fetch Maven up front with 3 attempts (waiting 10 s, then 20 s) before the build.
- **Timings on `ubuntu-24.04`:** 48 to 51 s per run for compile, 102 tests on a real PostgreSQL, and the jar. A run that restored
  both caches (51 s) was not faster than a cold one (48 to 49 s), because the tests dominate. The caches are there for resilience,
  not speed.
- **Cache scope.** A cache saved by a pull-request run is visible only to that pull request, and a manual run on the branch cannot
  see it. After a merge, the run on `main` saves a cache that every later PR can read. That is one more reason for the `push` to
  `main` trigger.
- **SonarCloud** was added by the repository owner as a separate check (`SonarCloud Code Analysis`, reported by the SonarCloud app,
  not by our workflow). On PR #15 it finished in 14 s.

### How it is turned into a gate
**Done on 2026-12-13:** `protect-main` now requires `backend` and `SonarCloud Code Analysis`, with "up to date" left off. I checked it
through the API, and pull request #15 was the first one under the rule. What follows is how to do it by hand.

The workflow alone does not stop a merge. In the repository settings, add the rule: Settings, Rules, Rulesets, `protect-main`,
Edit, tick "Require status checks to pass", "Add checks", choose `backend` (and `SonarCloud Code Analysis`), save. The check only appears in the list after the
workflow has run once. "Require branches to be up to date" is left off, because with squash merges it forces an update before every merge.

### Verified: a failing test blocks the merge (2026-12-13)
A throwaway pull request (#20) added one test that fails on purpose. The `backend` check failed (48 s), SonarCloud passed, and
GitHub reported `mergeStateStatus: BLOCKED` for a PR with no conflicts, not a draft, and no approvals required. So the failed
required check was the only blocker. The PR was closed without merging and its branch deleted.

### Not included yet
- A frontend job: the Angular scaffold has no lint script, so it waits until frontend work starts.
- Dependency scanning: decided, see "Dependency scanning: Dependabot, not OWASP Dependency-Check" below.
- Static analysis (for example CodeQL): not decided.
- Deployment.

---

## Dependency scanning: Dependabot, not OWASP Dependency-Check

### What we did and decided
- On 2026-12-13 we turned on **Dependabot alerts** and **Dependabot security updates** for the repository (two API calls, no code
  change). Turning on alerts also builds GitHub's dependency graph. Secret scanning and push protection were already on.
- **Decision: use Dependabot. Do not add OWASP Dependency-Check now.**
- Built in the follow-up PR (see "What the follow-up built" below): `.github/dependabot.yml` for version updates, a **Maven
  dependency submission** job in CI because of the gap below, and a **dependency review** job on pull requests.

### What GitHub sees today (measured right after enabling it)

| Part | Detected | Note |
|---|---|---|
| Frontend (`package-lock.json`) | 469 packages | The lock file lists the whole tree, so the frontend is fully covered |
| Backend (`pom.xml`) | 25 packages | Only what the pom declares. **19 of the 25 have no version** (Spring Boot's parent sets it), and the parent itself is not listed |
| Backend, resolved by Maven | 109 runtime libraries | **Tomcat, Jackson, Hibernate, Spring Framework and Logback are not in GitHub's graph.** These carry most of the historical CVEs |

GitHub reads `pom.xml` as text and cannot resolve the Boot parent's versions. So today Dependabot alerts cover the frontend well,
but for the backend only the 6 libraries that have an explicit version. The fix is the Maven dependency submission step: CI
reports the resolved tree to GitHub, which then matches alerts against all 109 libraries.

### Why Dependabot, not OWASP Dependency-Check

| | Dependabot | OWASP Dependency-Check |
|---|---|---|
| Setup | Two settings, plus one config file | A Maven plugin or CLI in CI, plus a suppression file |
| Cost in CI | None: it runs on GitHub, not in our job | Adds minutes to a job. Its vulnerability database has to be downloaded and refreshed, and in practice it needs an NVD API key |
| Data | GitHub Advisory Database: curated, matched on the exact package and version | NVD, matched by CPE names (fuzzy: it guesses which library a CVE refers to) |
| False positives | Few | Common: needs suppressions that someone has to maintain |
| What you get | An alert, and a **pull request that fixes it** | A report. Fixing is manual |
| Backend coverage | Direct dependencies out of the box, the full tree after the submission step | The full resolved tree out of the box |
| Gate | Alerts and PRs. It does not fail a build by itself | Can fail the build above a severity |
| Cost | Free for public repos | Free, but the upkeep is real |

**Why Dependabot:** it is already inside GitHub, costs no CI time, needs no keys, produces fewer false alarms, and gives us the fix
as a PR that our 102 tests then check. OWASP's one real advantage is that it scans the full resolved tree with no extra step, and
we can get that for Dependabot with the submission step. Dependabot also covers the whole frontend, which OWASP would not.

**When to reconsider OWASP:** if we need a hard "fail the build above CVSS N" gate, a compliance report, or scanning with no
connection to GitHub. If we add it, run it as a weekly scheduled job, not on every pull request.

### What the follow-up built
- **`.github/dependabot.yml`**, checked against GitHub's published schema (and the check was shown to reject a misspelled key):

  | Ecosystem | Where | Open PRs at most | Grouping | Not updated by the bot |
  |---|---|---|---|---|
  | Maven | `backend/` | 4 | all `org.springframework*` together, everything else minor and patch together | Spring Boot parent **major** versions (a migration, not a bot PR) |
  | npm | `frontend/` | 4 | `@angular/*` and `@angular-devkit/*` together, everything else minor and patch together | Angular **major** versions (they come with `ng update` migrations) |
  | GitHub Actions | `/` | 2 | all together | nothing |

  All run weekly on Monday 07:00 Malaysia time, with the commit prefix `chore`. Expect a first batch of PRs right after merging,
  fewer than the caps because of the grouping, and each one runs the normal checks.
- **`dependency-submission` job**, in its own workflow `dependency-graph.yml` (see "Making the graph job dependable" below): runs
  `advanced-security/maven-dependency-submission-action` and reports the resolved tree to GitHub. It needs `contents: write`, so
  it has its own file and `ci.yml` stays read-only. It runs on pushes to `main`, weekly, and by hand, never for a pull request
  (pinned to a full commit hash, see "Actions" in the CI table). It uses the runner's own Maven, since it only reads the tree.
  **Tested by hand on the first branch: success in 18 s, and the
  snapshot held 164 distinct Maven packages with exact versions** (Tomcat 11.0.27, Jackson 3.1.8, Hibernate 7.4.15, Spring Security 7.2.0,
  Logback 1.6.6 and so on), compared with 25 packages, 19 of them without a version, before. 164 is more than the 109 runtime
  libraries because it includes test and build-time dependencies.
- **`dependency-review` job**: on pull requests, fails when the PR adds or changes a dependency with a known vulnerability of high
  severity or worse. It is **not** a required check yet: that is the owner's choice in the ruleset settings. The action has no
  floating `v5` tag, so it is pinned to `v5.0.1`, and Dependabot's GitHub Actions updates keep that current.
- GitHub's graph only follows the default branch, so it still showed 25 packages after the test run on the branch. It changes after
  the first push to `main`.

### Known limits
- The Flyway dependency declares two extra Maven repositories that answer 401 to anonymous requests. Maven prints warnings about them
  during the submission job. They do not affect the result.
- Dependabot only knows published advisories, so it does not replace reviewing what we add.
- Version-update PRs add noise, including big Spring Boot upgrades. Weekly grouping and a limit on open PRs keep it manageable,
  and the test suite checks each one.

### Making the graph job dependable (2026-12-14)
**What happened.** The first run on `main`, right after the merge, failed in 48 s: Maven Central answered **HTTP 429 (too many requests)**
when the job tried to download `depgraph-maven-plugin`, a tool only this job uses. Maven retried four times (5, 10, 15 s) and gave up.
The same download had worked on the branch, and a re-run of the job passed with no 429, so the cause was a rate limit, not our setup.
After that re-run GitHub's graph held the full tree (Tomcat, Jackson, Hibernate, Spring Security and Logback were all in it).

**Why it could happen again.** The job shared one cache entry with the `backend` job. That entry is restored with an exact key match
and, as far as I know, is not saved again after an exact match, so the plugin was never cached and every run depended on Maven Central.

**What changed**

| Change | Why |
|---|---|
| Its own workflow file, `dependency-graph.yml` | It needs write access, which `ci.yml` must not have. A hiccup here no longer turns the CI run on `main` red |
| Its own cache entry (`maven-graph-<hash of pom.xml>`) | After one success the plugin is cached and Maven Central is not asked again |
| Three attempts, waiting 45 s and then 90 s, with plain `outcome` checks | Rides out a 429 without a third-party "retry" action. If all three fail, the job fails and we hear about it |
| A weekly run (Sunday 22:30 UTC, Monday 06:30 Malaysia time, before Dependabot's 07:00) | The graph refreshes even when a run on a push failed |

**Checked on a scratch branch** (a new workflow cannot be started by hand until it is on `main`, so the scratch branch carried the same file with
one extra trigger line, and was deleted afterwards):
- First run: attempt 1 passed, attempts 2 and 3 were skipped, the cache was missing and a 6 MB entry was saved (21 s).
- Second run: **cache hit, 12 s, zero downloads from Maven Central.**
- Attempt 1 broken on purpose (a directory that does not exist): the error showed, the 45 s wait ran, attempt 2 passed, attempt 3 was
  skipped, and the job succeeded (66 s).

**Known limits.** If the teams request fails, the badge reads "Team". GitHub disables scheduled workflows in a public repository after 60 days without repository activity, as far as I know. The
push and manual triggers are unaffected. If all three attempts fail, the job still fails, which is the intent.

**What the first run on `main` showed (2026-12-14).** The run triggered by the merge of this very change failed: Maven Central
answered 429 from the first request, and all three attempts failed (16:48 to 16:53 UTC). A re-run of the failed job, on a new runner, passed on
attempt 1 in 22 s and saved the cache on `main`. Two things follow:
- **The three attempts do not help against this kind of 429.** All attempts run on the same runner, and the limit seems to follow the
  runner's address, so waiting 45 and 90 seconds changes nothing. They only cover a short blip. The fix that worked was a new runner (a re-run).
- **The first run on `main` always starts cold.** A cache saved on a scratch branch is not visible to `main`, so my branch tests said
  nothing about it. From now on the cache exists on `main`, and a run only asks Maven Central for what changed in `pom.xml`.

Not built: a second job on a fresh runner (`needs` the first, runs only if it failed), or a Maven mirror. Either would make a failure
less likely, at the price of more workflow to maintain (or trusting a mirror that runs code with `contents: write`). Revisit if it fails
again with a warm cache.

### Dependabot's first batch (2026-12-13) and what it taught us
Dependabot opened three PRs about a minute after the config merged: #22 (Maven 3.10.2 to 3.10.3, the wrapper's Maven), #23 (ten npm
minor and patch updates) and #24 (**TypeScript 6.0.3 to 7.0.2**). All three showed green checks, but only because nothing builds the
frontend yet: the `backend` check does not touch it. Angular's compiler-cli declares the TypeScript range `>=6.0 <6.1`, so 7.0.2 would
break the Angular build and nothing would have noticed. So:
- `typescript` minor and major updates are now ignored in `dependabot.yml` (patch updates only), and Dependabot closes the PR it already opened.
- **Do not merge frontend Dependabot PRs until the frontend CI job exists (#17).** A green check on them means nothing today.

---

## Credentials split: the password hash in its own table (#26)

### What we built
- Migration **V5** creates `user_credentials` (`user_id` primary key and foreign key to `users` with `ON DELETE CASCADE`,
  `password_hash`, timestamps), copies every existing hash, then drops `users.password_hash`.
- `UserCredential` entity and `UserCredentialRepository`. `User` no longer has a `passwordHash` field, so no query for a user can read it.
- **Login** looks the user up by email, then reads the credential by user id (`AuthUserDetailsService`). That is the only read of the hash.
  A user without a credential is treated as unknown (401).
- **Register** hashes the password first (still outside any transaction), then `UserService.create` saves the user and the credential in one
  short transaction. A duplicate email is still a unique-key violation and a 409.
- `AuthUser.forLogin(user, hash)` is the only way to build a principal that carries the hash. `AuthUser.from(user)` has none.

### Why
Every load of a `User` used to read the hash: `GET /api/users/me`, creating a task (it loads the owner), and every task list and
single task (they load owner and assignee). A page of 20 tasks read up to 40 hashes into memory, and none was used. Nothing leaked,
because no response or log prints it. This is defence in depth: a future mapper that copies every field, a log line that prints an
entity, or a heap dump cannot expose what was never loaded. It is cheapest before teams (#8), which load many more users.

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Where the hash lives | A separate table, primary key = user id | No query for a user can read it. One row per user, so the key is the user's id, and the copy in V5 needs no new ids (ids are UUID v7 from the application, and SQL cannot make one) | A lazy-loaded column (`@Basic(fetch = LAZY)`): needs Hibernate bytecode enhancement, and silently loads the column when the enhancement is off. Selecting only `{id, fullName}` for task owners: fixes the task list, but `me` and task create still read it. Leaving it: nothing leaks today, but every new query for teams would read it too |
| Entity | `UserCredential` does not extend `BaseEntity`, has no association to `User`, and implements `Persistable` | `BaseEntity` would add a second, unrelated id. With no `@OneToOne`, a join cannot pull the hash in by accident. `Persistable` keeps `save()` to one INSERT | Extending `BaseEntity` with its own id and a unique `user_id` (an extra column, and a v4 id for the migrated rows) |
| Login queries | Two: the user, then the credential | Simple, and each repository does one thing | One join query with a projection (one round trip, but a special query type just for login) |
| Register transaction | `UserService.create` (user and credential, one transaction). BCrypt stays outside | Both rows or neither, and the 100 ms hash does not hold a pooled connection | A `TransactionTemplate` inside `AuthServiceImpl` (works, but the repository work belongs in the user service) |

### How it is tested
- `PasswordHashAccessTest` drives the whole API like a browser against a real PostgreSQL (CSRF cookie, register, login, `me`, create, list,
  get, update, complete and delete a task, refresh, logout) and records every SQL statement Hibernate sends. Register must send exactly one
  statement that mentions `password_hash` (the insert into `user_credentials`), login exactly one (the select from it), and every other call none.
  **Checked by breaking it on purpose:** with `GET /api/users/me` also reading the credential, the test failed and printed the statement.
- `UserCredentialsMigrationTest` migrates a database to V4, adds two users with hashes, applies the rest, and checks that both hashes arrived
  unchanged, the column is gone, and deleting a user deletes the credential. **Checked by removing the copy step from V5:** it failed.
- 104 tests pass (102 before).

### Trade-offs to remember
- Login does one more query, and register one more insert.
- V5 cannot be undone by a migration: the column is dropped, and the hashes live only in `user_credentials`.
- A future "change password" updates only `user_credentials`.
- `PasswordHashAccessTest` sees what Hibernate sends. A raw JDBC query would not be recorded. The application has none today.

### Review of this PR (an independent `/code-review`: no bugs, six low findings)
Fixed:
- **`UserCredential` had identity equality.** It now compares by `userId`, like `BaseEntity`. It still repeats `Persistable` and the new-entity flag instead
  of sharing a base class, because `BaseEntity` is built around its own generated id.
- **`AuthUser.from(user)` was a trap:** a principal with no hash cannot log anyone in. It is now `withoutPassword(user)`, which says so.
- **A user without a credential had no test.** `AuthUserDetailsServiceTest` covers it (unknown user, 401), next to the known-user and unknown-email cases.
- **The migration test did not check the timestamps** that V5 copies. It does now (**checked by dropping them from the copy: it failed**), and a dead `order by` is gone.

Left as it is, on purpose:
- **V5 copies and drops the column in one step**, so the previous app version cannot run on the migrated schema (a rolling deploy, or rolling the image back,
  would break). A two-step "expand, then contract" would avoid that. Nothing is deployed, and the plan is one instance on a training cluster (#18), so the
  extra migration would be cost without a reader. **Revisit it before anything runs with more than one replica**, or with data that must survive a rollback.
- **Login loads the user three times** (by email, the credential, then `findById`). The last one was already there before this change (two reads then): the
  service needs the `User` entity for the refresh token and the response, and the principal only has its id and email. A login is one request that already pays for
  BCrypt (about 100 ms), so one more primary-key read is not worth a second read model.

---

## Slice 5: Task history (personal tasks, #5)

### What we built
- `GET /api/tasks/history`: the current user's finished tasks (status `DONE`), most recently finished first, paged. The page comes back
  in `data` as `{content, page, size, totalElements, totalPages}`, and items are the normal `TaskResponse` (it already has `completedAt`).
- It reuses slice 4: the same `visibleTo` Specification, `hasStatus(DONE)`, paging, the size cap of 100 and the sort whitelist. Only the default sort
  differs (`completedAt` descending, then the id), and `TaskSortPolicy` owns it next to the list's default.
- `TaskServiceImpl` has one private `page(...)` method for the list and the history, so the overflow guard (a huge page number is a 400) and
  the id tie-breaker apply to both.
- No new table, no new column, no migration. Completing, updating and deleting a task did not change: history is what the `tasks` table already says.
- 16 new tests: 9 on a real PostgreSQL through the service, 5 controller tests and 2 for the sort policy. **Checked by breaking the rules on purpose:** without the `DONE` filter 4 tests failed, and with the list's default sort 1 failed. 123 tests pass in total (with the 3 added by the credentials review fix).

### Why these choices
It follows ADR-0002: personal history is a list to look at, not an audit log, and the `task_history` table only comes back for team tasks (#8).

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Source | The `tasks` table, `status = DONE` | A task is in the history exactly while it is done. No second copy to keep in step with `PUT` and `/complete`, so the two cannot disagree | A `task_history` table written on completion (the first brief): more writes and a way to drift, for a list nobody edits. It is kept for team performance (#8) |
| Path | `/api/tasks/history`, a literal path | Spring picks a literal path over `/{id}`, so it is never read as a task id (a test would catch a 400 or 404 there) | `/api/history`, or `GET /api/tasks?status=DONE` (the list already does that, but without the default sort and the intent) |
| Filters | None: paging and sort only | The issue fixes the status. Priority filters can be added as a Specification when someone needs them | Copying the list's `status` and `priority` parameters (`status=TODO` on a history would be a contradiction) |
| Default sort | `completedAt` descending | "What did I finish lately" is the point of the list. `Task.changeStatus` sets `completedAt` whenever a task becomes `DONE`, so nulls do not matter here (the database does not enforce it: see the limits) | `createdAt` (the list's default, which answers a different question) |
| Deleted tasks | Hidden (decided in ADR-0002) | `@SQLRestriction` hides them, as everywhere | Showing deleted finished tasks |
| Index | **None** | Measured on 150,000 tasks, 500 for the heaviest user (201 finished): the page took 0.94 ms and the count 0.58 ms, using `idx_tasks_owner_id`, then a filter and a top-N sort of that user's rows. A partial index on `(owner_id, completed_at DESC) WHERE status = 'DONE'` would save the sort of about 200 rows | The partial index. Revisit it if one user can have tens of thousands of finished tasks |

### Known limits
- History means the tasks that are `DONE` **now**. A reopened task leaves it, and nothing records that it was once finished. Re-completing a task sets a new `completedAt`.
- When teams exist (#8) the list must be limited to personal tasks (`team_id IS NULL`), so a leader's team work does not show in a member's personal history. That is one more
  Specification next to `visibleTo`.
- Offset paging gets slower for very deep pages (the same limit as the list).
- `completed_at` is nullable and no `CHECK` ties it to `status = 'DONE'`. Only `Task.changeStatus` keeps them together. A row set to `DONE` by hand in SQL would sort last in the history. A `ck_` constraint on the pair would close that, and needs its own migration.
- The history accepts the list's whole sort whitelist, including `status`. Sorting finished tasks by status changes nothing, but one whitelist is one rule to keep, and the call is harmless.
- The plan was measured on a throwaway PostgreSQL 17 with generated data, not a copy of real data (there is none yet).

---

## Dropping the unused task indexes (#27)

### What we built
- Migration **V6** drops `idx_tasks_status`, `idx_tasks_priority` and `idx_tasks_deleted_at`. `idx_tasks_owner_id` and `idx_tasks_assignee_id` stay.
- No code change. The indexes were never mapped on the entity, so nothing else refers to them.

### Why
V3 added them because status, priority and the deletion state are filterable. Slice 4 had already shown that the list query uses only `idx_tasks_owner_id`.
This slice measured it for every filter and sort the API offers, and for the history query.

**How it was measured.** A throwaway PostgreSQL 17 (Docker) with V1 to V5 applied and generated data: 170,000 tasks over 301 users. 300 users have 500 tasks each
and one has 20,000. Statuses and priorities are random (about 40% DONE, 15% IN_PROGRESS, 45% TODO; priorities evenly spread; about 2% soft-deleted).
The queries are written by hand to match what Hibernate sends (owner and assignee joined, the rank `CASE` for priority). Each query ran 7 times with `EXPLAIN (ANALYZE)`; the table shows the median.
The same script then applied the real V6 file and ran everything again.

| Query | 500-task user, with indexes | after the drop | 20,000-task user, with | after |
|---|---|---|---|---|
| list, newest first | 0.45 ms | 0.43 ms | 8.34 ms | 8.32 ms |
| list, `status=TODO` | 0.38 ms | 0.34 ms | 4.98 ms | 4.95 ms |
| list, `priority=HIGH` | **1.28 ms** (used `idx_tasks_priority`) | **0.31 ms** | 4.29 ms | 4.26 ms |
| list, TODO and HIGH | **1.27 ms** (used `idx_tasks_priority`) | **0.29 ms** | 3.10 ms | 3.10 ms |
| list, sort by priority | 0.47 ms | 0.45 ms | 9.31 ms | 9.42 ms |
| list, sort by due date | 0.43 ms | 0.41 ms | 8.14 ms | 8.21 ms |
| history page | 0.35 ms | 0.33 ms | 4.73 ms | 4.73 ms |
| history count | 0.14 ms | 0.15 ms | 2.18 ms | 2.20 ms |

- The read side is the stronger argument: nothing gets faster from these indexes, and one query gets slower. The write side is a smaller bonus. Only one index of the three was ever picked: `idx_tasks_priority`, for the two priority filters on a 500-task user. That plan was about **4 times slower** than the plan without it.
  The other queries, and every query for the 20,000-task user, used `idx_tasks_owner_id` alone, before and after.
- **Write cost.** A first single run (2.66 s against 1.01 s for 100,000 inserts) was biased: the run with indexes went first, on a colder cache. The code review
  caught it, so I measured again with the order alternated, 3 rounds each, on a table of 150,000 tasks. Median with the three indexes against without:
  inserting 100,000 rows 3.11 s against 2.46 s (about 1.3 times), updating the status of 50,000 rows 0.88 s against 0.79 s (1.1 times), soft-deleting 50,000 rows
  0.88 s against 0.70 s (1.3 times). The runs are noisy (single inserts ranged from 1.9 s to 5.5 s), so the honest reading is "about 10 to 30% more work per write",
  not a precise ratio. It is real but small.

| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| The three single-column indexes | Drop them | Every task query starts from `owner_id`, so Postgres reads that user's rows and filters them. `status` and `priority` have three values each, and `deleted_at` is `NULL` for almost every row, so none of them can narrow a search. Each one adds work to every write (about 10 to 30% on bulk inserts, status updates and soft deletes, measured below) and takes disk space | Keep them, since filtering and sorting on those fields is supported (the query planner does not need them to do that) |
| A replacement | None | At 500 tasks a page takes under half a millisecond, and at 20,000 tasks for one user it takes 3 to 9 ms with no extra index | A partial composite such as `(owner_id, status) WHERE deleted_at IS NULL`, or `(owner_id, created_at DESC) WHERE deleted_at IS NULL`. Revisit them if one user can have far more than 20,000 tasks, or when team boards (#8) need queries that start from another column |
| `idx_tasks_assignee_id` | Keep | No query reads it today (the assignee is always the owner), but teams add "assigned to me", and it backs the foreign key to `users` | Dropping it now and adding it back in #8 |

### How it is tested
- `./mvnw verify`: 123 tests pass on a database migrated from V1 to V6.
- V6 was also applied, by the measurement script, to a database at V5 holding 170,000 tasks.
- Not covered: no test asserts that the indexes are gone. A schema test for that would only repeat the migration.

### Trade-offs to remember
- V6 is easy to undo with a later migration if a real query plan asks for one of these. Dropping an index loses no data.
- The numbers come from a local Docker container with generated data and hand-written queries. They show which index the planner uses and the relative size of the effect, not production timings.
- `idx_refresh_tokens_user_id` is not read by any query either. It stays: it would serve "log out everywhere" or a user delete, and neither exists yet.

---

## Slice 6, part 1: the main-flow test and the test gaps (#6)

Issue #6 is split in two PRs. This one is the tests. Part 2 is Swagger and `docs/api.md`, and it closes #6.

### What we built
- **`MainFlowIntegrationTest`** (5 tests, a real PostgreSQL, the real security chain). It acts like the Angular app: one `BrowserSession` per user keeps the cookies and
  sends the `X-XSRF-TOKEN` header.
  - Register, login, create a task, complete it, and see it in the history. Logout then ends access.
  - A write without the CSRF header is a 403 and changes nothing.
  - After the access token has expired, a call returns 401, `POST /api/auth/refresh` returns a new one, and the retry works. Tested twice: with an expired token in the cookie ("Token has expired"),
    and with the cookie gone, which is what a browser does after `Max-Age` ("Authentication required").
  - Another user gets the same 404 "Task not found" for read, update, complete and delete, sees nothing in their list or history, and the task is unchanged afterwards.
- **`HealthControllerTest`** (200 and 503, in the `ResponseUtil` shape, no token needed) and **`HealthServiceImplTest`** (a valid connection is UP and is closed, an invalid one is DOWN, no connection at all is DOWN).
- **`TaskRepositoryTest`** (`@DataJpaTest` on a real PostgreSQL) for `findByIdAndOwnerId`, the query behind every single-task read and write: the owner finds it, with owner and assignee already loaded;
  someone else, a soft-deleted task and an unknown id find nothing.
- **`BrowserSession`**, a small test helper taken out of `PasswordHashAccessTest`, which now uses it. 14 new tests, 137 in total.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| How the test talks to the app | `MockMvc` with a cookie jar and the CSRF header (`BrowserSession`) | The whole security chain runs, and the test fits in one JVM, so it stays quick. The helper copies what Angular does. Real `csrf()` helpers leak between tests (see the Slice 2 review notes) | `TestRestTemplate` against a running server (it would also check `SameSite` and `Path`, but is slower and needs its own cookie code. Not tried) |
| An expired access token | A real, correctly signed JWT that expired 60 seconds ago, made by a second `JwtTokenProvider` with a negative lifetime | The server really parses it and answers "Token has expired". No sleeping, no flaky timing, and the other tests keep a normal token lifetime | A test property with a 1 second lifetime plus a sleep (slow and risky for the rest of the class). Only dropping the cookie (kept as the second test) |
| Health 503 | Tested with a mocked service and a mocked `DataSource` | It is the mapping and the `try` and `catch` that can break, and both are covered cheaply | Stopping the Testcontainers database inside a test (shared with other tests in the same context, and slow) |
| The repository test | `@DataJpaTest` with `entityManager.clear()` before each query | Without `clear()` the entities are still in memory from the setup, and "owner and assignee are loaded" would be true for any query | `@SpringBootTest` like `TaskPersistenceTest` (works, but starts the whole app for one repository) |

### How it is tested
Each new rule was broken on purpose, and a test failed every time (eleven breaks, all caught, see the review notes below): the entity graph removed; the owner ignored by the query; `@SQLRestriction` removed;
the 200 and 503 mapping swapped; a database error read as UP; anyone able to read any task; CSRF switched off; refresh not setting its cookies; and `complete` doing nothing.

### Known limits
- `MockMvc` ignores `Path`, `SameSite` and `Secure`. The test sends every cookie on every request, so it does not prove that the refresh cookie (`Path=/api/auth`) is kept away from other URLs, or that `SameSite=Strict` is set.
  Those were checked by hand against Tomcat in slice 2.
- Health 503 with a really stopped database is not tested. The service logic and the mapping are.
- The main-flow test does not check the refresh-token rules (rotation, reuse detection, the grace window). `RefreshTokenServiceImplTest` does.

### Review of part 1 (a `low` `/code-review`: no wrong test, five findings)
Fixed in a follow-up PR (#36), because #35 had already merged:
- **The entity-graph check could not see a graph that dropped only one side.** The test used the same user as owner and assignee, so loading one side made the other look loaded. The task now has a different assignee,
  and a new break (a graph with only the owner) makes the test fail.
- **Logout was only checked from the browser's side.** The test cleared the cookies and saw a 401, which would also happen if the server never revoked the token. It now sends the old refresh cookie again after logout and expects 401.
  Checked by making logout skip the revoke: the test failed.
- **Only the tests that need a second user create one.** `@BeforeEach` registered "Aiman" for every test, with a BCrypt hash each time.
- **`BrowserSession.json` checks its arguments and escapes quotes and backslashes.** A title with a quote used to produce invalid JSON, and an odd number of arguments threw an index error.
- STATUS.md still said the skills were in an open PR.

---

## Slice 6, part 2: Swagger and the API guide (#6)

### What we built
- **Swagger UI** at `/swagger-ui.html` and the description at `/v3/api-docs`, both public. All 14 endpoints have a summary, a tag, the right login requirement, and the real response:
  the `ResponseUtil` envelope with the actual type of `data` inside, the real success status (201 for the creates), and the error responses each endpoint can give (400, 401, 403, 404, plus 409 on register, 401 on login and refresh, 503 on health).
- **Cookie security scheme.** `cookieAuth` is an API key in the `access_token` cookie. It applies to every endpoint, and the six public ones opt out with an empty `@SecurityRequirements`.
- **Examples** on every field of every request and response record (`@Schema(example = ...)`), so Swagger's "Example Value" is a real body.
- **Paged lists** show `page`, `size` and `sort` as separate parameters (`@ParameterObject`) instead of one required `pageable` object. The description of `sort` lists the allowed fields, read from `TaskSortPolicy`, and `size` states the cap, read from the paging setting.
- **`docs/api.md`**: the client flow (get the CSRF cookie, log in, call with cookies, refresh on 401, log out), the cookies, the endpoints, the error table, paging and sorting, and how to use Swagger UI with cookies.
- 11 new tests, 148 in total.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| The response envelope | A small annotation, `@ApiData(type)`, on each controller method. One class, `ApiEnvelopeCustomizer`, wraps that type in the envelope and adds the error responses | Every method returns `ResponseEntity<ResponseUtil>` with `data` as `Object`, so Swagger cannot know the real type. The annotation keeps the answer next to the code, costs one short line, and a test fails for a method that lacks it | `@ApiResponse` with a full example body on every method (3 to 4 times more annotation in the controllers, and it documents the inner type, not the envelope). A table of endpoints in the config class (controllers stay untouched, but a new endpoint is easy to forget to add there) |
| Error responses | Added by rules from what the endpoint takes: a body or a query or path parameter means 400, a login means 401, anything but GET means 403 (the CSRF header), a `{id}` path means 404. Specific ones (409, 503, the 401 on login and refresh) are `@ApiResponse` with a description | They are the same rules the security chain and the exception handler follow, so they hold for a new endpoint without extra work | Declaring every error on every method by hand |
| Login in Swagger UI | No attempt to make **Authorize** work. The API description says: call `GET /api/auth/csrf`, then `POST /api/auth/login`, and the browser keeps the cookies | An API key in a cookie is only a description: a page cannot set a `Cookie` header. The login call already stores the cookie and the browser sends it on every later call from the same page, and springdoc's `csrf.enabled` setting makes the page copy `XSRF-TOKEN` into `X-XSRF-TOKEN` | A bearer token for Swagger only (a second way in, which slice 2 removed on purpose) |
| What lists the sort fields | `TaskApiDocs` reads them from `TaskSortPolicy` | There is one whitelist, so the documentation cannot say something the API refuses | Typing the fields into the annotation (a copy that drifts) |
| Where the client flow lives | `docs/api.md`, linked from the API description | The order of calls, cookies and failures is not something Swagger can show. The root README is a later PR | A section in a new root README |

### How it is tested
- `OpenApiDocsTest` reads the real `/v3/api-docs` and checks: the exact set of 14 endpoints; a summary, a tag and an envelope with `result`, `msg`, `timestamp` and (where it makes sense) `data` for each; 201 for creates; the error envelope on every 4xx and 5xx; the cookie scheme; the six public endpoints opted out and the rest not;
  an example on every DTO field; no `Pageable` blob; the Swagger page public with the CSRF helper in its script. `TaskApiDocsTest` checks the `sort` and `size` descriptions against the policy and the setting.
- **Checked by breaking each rule on purpose** (eight breaks, all caught): login without its public opt-out, an endpoint without `@ApiData`, a DTO field without an example, the Swagger CSRF helper switched off, sort fields typed by hand, `@ParameterObject` removed,
  a new undocumented endpoint, and declared errors left with Swagger's generic body.
- **Checked on the running app** (a throwaway PostgreSQL, real Tomcat): with a cookie jar, the first page load sets `XSRF-TOKEN`, register and login work with the header, a POST with the cookie but without the header is a 403, and the same POST with the header is a 201.
- **Checked in a real browser** (headless Chromium driven by Playwright, from a scratch folder that is not part of the repository): Swagger UI loads 14 operations in four groups with no console errors. Through its own "Try it out", `GET /api/auth/csrf` returns 200 and the page now holds `XSRF-TOKEN`;
  `POST /api/auth/register` returns 201; `POST /api/auth/login` returns 200 and the browser holds both HttpOnly token cookies; `POST /api/tasks` with the example body returns 201, which means the page's own script copied the cookie into the header; `GET /api/tasks` returns it; `POST /api/auth/refresh` returns 200.

### Known limits
- The browser run above is a one-off. It is not a test in the build, because it would add a browser download to every CI run. If the frontend gets end-to-end tests later, this flow is a good first one.
- The **Authorize** button appears (it comes with an API-key scheme) and does nothing useful. The API description says so.
- The 401 and 403 rules assume what `SecurityConfig` does today. If a public endpoint is added there, it needs `@SecurityRequirements` too. The test lists the public ones by hand, so it will not notice by itself.
- Swagger UI and `/v3/api-docs` are public. Protect or switch them off before the API is on the internet (#13).

### Review of part 2 (a `low` `/code-review`: no bug, eight findings)
Fixed in the same PR:
- **The 404 rule was tied to `{id}` and to the word "task".** It now applies to any endpoint with a path parameter, with a neutral text, so teams (#8) endpoints will get it too.
- **The shared error description was wrong for the health check's 503**, whose `data` is `{status, database}`. The description now says so. Errors are found by number, so a `default` response is no longer treated as one.
- **The documented success status was not checked** beyond "there is a 2xx". The test now expects exactly one success status per endpoint (201 for the two creates, 200 for the rest).
- **The docs now have to agree with the real server.** A test calls every endpoint with nobody logged in and checks that "the server asks for a login" matches "the docs show a lock". Checked by making the server ask for a login on `/api/health`: the test failed. This replaces the hand-copied list as the guard against a new public endpoint missing its opt-out.
- **The 400 message for a bad sort field and the Swagger text now call the same method** (`TaskSortPolicy.sortableFields()`).
- **`No tests for plain getters or mappers` is a rule for all tests again** (I had folded it into the service bullet to save a line in CLAUDE.md).
- **The example check no longer fails with a null error** on a schema that has no properties.
- Also: Swagger lists operations by path, so `GET /api/auth/csrf`, the first call, comes first.

Left as it is:
- **The docs tests start the whole application with a PostgreSQL container**, although they only read JSON. The context is the same one `MainFlowIntegrationTest` uses, so Spring reuses it and there is no extra startup. A slimmer test would need springdoc set up by hand in a web-layer test.

---

## Frontend CI (CI 2.0, #17)

### What we built
- A `frontend` job in `.github/workflows/ci.yml`, next to `backend`. On every pull request and every push to `main` it runs, in `frontend/`: `npm ci`, `npm run format:check`, `npm run build` and `npm test -- --watch=false`. It runs at the same time as `backend`, on `ubuntu-24.04`, with a 10 minute limit.
- `frontend/.nvmrc` with `24`. The job reads it through `actions/setup-node@v7` (`node-version-file`), and the npm cache is keyed on `package-lock.json`.
- Two npm scripts, `format` (rewrites files) and `format:check` (the check CI runs).
- One formatting commit: the check failed on 10 scaffold files, so Prettier rewrote them once (64 lines added, 71 removed, formatting only, mostly the default welcome page).

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Node version | `24`, the major version, in `frontend/.nvmrc` | One place that developers (`nvm use`) and CI both read. A major version still gets security patches, and `package-lock.json` pins every package | An exact `24.19.0` (more repeatable, but someone must bump it on purpose). An `engines` field (npm only warns about it) |
| Lint | `prettier --check` | Prettier is already configured (`.prettierrc`) and costs nothing to add. There is no real code to lint yet | `angular-eslint` and `ng lint`: worth adding when the first real components exist (FE 2.0 onward). A bigger setup for an empty scaffold |
| Install | `npm ci --ignore-scripts` | `npm ci` installs exactly what the lock file says, and fails if `package.json` and the lock file disagree. `--ignore-scripts` skips install scripts, which are code from the npm registry that would run on the CI machine | `npm install` (can change the lock file). Relying on npm's default block (see "What we found") |
| Dependabot for npm | No change | It has been configured since #21 | |
| Required check | The owner adds `frontend` by hand after its first run | A required check only appears in the list after it has run once, and repository settings are the owner's to change | Doing it through the API |

### What we found
- **Install scripts.** `npm ci` (npm 11.17) warns that four packages have install scripts it did not run: `@parcel/watcher` (builds from source), `esbuild` (postinstall), `lmdb` and `msgpackr-extract` (both look for a prebuilt binary). The lock file lists a fifth, `fsevents`, which is macOS only. With none of them run, the build passes, the 2 tests pass, and `ng serve` starts and answers 200. So nothing here needs them, and approving `@parcel/watcher` would only add a native compile step. If a package ever really needs a script, the build will fail loudly, and approving that one package is the fix.
- **SonarCloud caught a gap.** The first run of this job failed the SonarCloud gate: rule `githubactions:S6505` says `npm ci` without `--ignore-scripts` lets install scripts run. In practice they did not run, because npm (11.17 locally, and the one in Node 24.22.3 on the runner) blocks them by default and prints a warning. But that is npm's default, not our setting. The flag makes it ours, so an older npm or a changed default cannot start running them.
- **Formatting.** Before this change `prettier --check .` failed on 10 files, because the scaffold was not formatted with the project's own `.prettierrc`.
- **The frontend Dependabot PR (#23)** was green only because nothing built the frontend. From now on its checks mean something, and a TypeScript version that Angular cannot build with fails the `Build` step.

### Verified (2026-12-15)
- **Timings on `ubuntu-24.04`:** the first run of the job took 27 s, and the run with `--ignore-scripts` and a warm npm cache took 19 s. `backend` takes about a minute, so the frontend never sets the pace.
- **Each step fails the check.** A throwaway draft PR (#54, closed without merging) broke three things in turn, and the `frontend` job failed at the matching step each time: a wrong test expectation failed `Test`, a TypeScript error failed `Build`, and an unformatted file failed `Check formatting`.
- **It does not block a merge yet.** While the check was failing, GitHub showed the PR as `UNSTABLE`, not `BLOCKED`, because `frontend` is not a required check. It blocks only after the owner adds it, as described below.

### How it becomes a gate (for the owner)
The job alone does not block a merge. In the repository, open Settings, Rules, Rulesets, `protect-main`, Edit. Under "Require status checks to pass", choose "Add checks", pick `frontend`, and save. Leave "Require branches to be up to date" off, as for `backend`. The check shows in the list once it has run on a pull request.

### Known limits
- Only Prettier checks style. There is no ESLint, so mistakes that a linter would catch are not caught yet.
- CI does not start the dev server or open a browser. Real browser tests are a later decision (FE 7.0).
- The `24` pin takes the latest 24.x each run. A bad Node patch release could break the job with no change in this repository.

---

## The task status endpoint (BE 3.2, #43)

### What we built
- `PATCH /api/tasks/{id}/status` with the body `{"status": "IN_PROGRESS"}`. It returns the task. Only the owner can use it (anyone else, and a deleted task, get the same 404), it needs the CSRF header, and a missing or unknown status is a 400 with a field error (`"must not be null"`, or `"must be one of [TODO, IN_PROGRESS, DONE]"`).
- `TaskService.changeStatus` does the work, through `findAccessibleTask` and `Task.changeStatus`, so `completedAt` is set when a task becomes DONE and cleared when it leaves DONE. Asking for the status the task already has writes nothing and returns it.
- `PATCH /api/tasks/{id}/complete` stays, and now calls `changeStatus(DONE)`, so its behaviour is the same. `Task.isCompleted()` had no other user and is gone.
- 10 new tests, 158 in total.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| A separate endpoint | `PATCH /{id}/status` with only the status | `PUT` replaces every field, so a Start button using it must send the whole task, and a stale copy then erases a description or due date the user changed somewhere else. `/complete` only reaches DONE | `PATCH /{id}` with any subset of fields (needs a way to tell "absent" from "null", for example `JsonNullable`). One endpoint per action (`/start`, `/reopen`): more endpoints for the same thing |
| The same status twice | No write, the task is returned unchanged | The same rule `complete` already had. No extra `UPDATE` and no change to `updatedAt` | Treating it as an error (409): a double click should not fail |
| `/complete` | Kept, and it calls the new method | No second client exists, but removing it now would change tests and docs for no gain. The frontend (FE 5.0) will use `/status` for everything, and then we can decide | Removing it in this PR |
| Where teams hook in | `changeStatus` is the one place a status changes | In team mode (#8) every status change must write a `task_history` row, in the same transaction. One method means one place to add it. `PUT` can still change the status too, and will need the same hook | Writing history rows from the controller |

### How it is tested
- Service: each transition, `completedAt` set and cleared, the same status writes nothing (no flush), every other field is untouched, and another user's task is a 404.
- Controller: 200, the 400 for a missing and for an unknown status (neither reaches the service), 401, and 403 without the CSRF header.
- Main flow on a real PostgreSQL: start, finish and reopen a task, the history follows (finished shows, reopened leaves), and the title, description, priority and due date are exactly as created. A bad status is a 400 and changes nothing. Another user gets a 404.
- **Checked by breaking each rule on purpose** (six breaks, all caught): the endpoint doing nothing, the same status still writing, the body not validated, `completedAt` not cleared when leaving DONE, anyone able to change any task's status, and the endpoint left out of the API description.

### Known limits
- Two requests that change the same task's status at the same moment are last-write-wins. `@Version` on tasks (the next backend step) will detect that.
- `PUT /api/tasks/{id}` can still change the status, and must get the same history hook when teams arrive.

## Optimistic locking on tasks (BE 2.2, #58)

### What we built
- Migration V7: `tasks.version BIGINT NOT NULL DEFAULT 0`, and `@Version` on `Task`. Every change to a task adds 1.
- `TaskResponse` now has `version`. `PUT /api/tasks/{id}` needs `version` in the body (a missing one is a 400). If it is not the task's current version, the answer is 409 and nothing is written.
- If two requests still race past that check, Hibernate's own version check fails the later write, and `GlobalExceptionHandler` turns `ObjectOptimisticLockingFailureException` into the same 409.
- `PATCH /status`, `PATCH /complete` and `DELETE` take no version. They are still protected against a truly concurrent write by `@Version`.
- The 409 for a stale edit says "Reload it and try again". It never shows the entity or its id.
- 9 new tests, 167 in total. Four existing tests changed because `PUT` now needs a `version`, and the "stale edit does not undelete" test now expects the edit to fail.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Does the client send the version? | Yes, on `PUT` only | The real risk is a stale screen: someone opens a task, a teammate edits it, and the first person saves the old copy over it. Only a version from the client catches that. A team board makes it likely | Server-only `@Version`: it catches only two requests that overlap in time, not a stale screen |
| Body field or `If-Match` header | A `version` field in the body | The API already uses one JSON envelope, Swagger and Angular forms handle a body field easily, and the 409 keeps the same error shape | `ETag` and `If-Match` (412): more standard HTTP, but headers are harder to show in Swagger and to test |
| Status, complete and delete | No version | They send one field, so there is no stale copy to overwrite. Requiring a version would make a Start click fail whenever the card changed elsewhere | A version on every write: safer on paper, worse for the user |
| Explicit check plus `@Version` | Both | The explicit compare gives the stale-screen 409 with a clear message. `@Version` closes the gap between the compare and the commit | Setting the client's version on the entity and letting Hibernate compare: one fewer line, but the failure then only shows at flush time |
| Delete versus edit | A delete bumps the version, so an edit loaded before it fails | `@DynamicUpdate` only stopped the edit from undeleting the task. Now the edit is rejected as well | None |

### Review findings (medium)
- **Fixed:** `@SQLDelete` had one placeholder, but a versioned entity binds the id and the version, so an accidental `repository.delete()` failed. The SQL now ends `WHERE id = ? AND version = ?` and adds 1 to `version`. Test: `anAccidentalRepositoryDelete_stillSoftDeletesAVersionedTask` (it failed with "column index is out of range" before the fix).
- **Fixed:** the global 409 message said "The task", but other entities will get a `@Version` with teams. It now says "It was changed at the same time".

### Known limits
- `PUT` now requires `version`. That breaks any client that does not send it. No client exists yet (the frontend is not built).
- A status change that races a `PUT` can fail with the generic 409 message, and the client must reload.
- Rolling back: the previous app version can run on the V7 schema, because the column has a default. It would not bump `version`, so do not mix old and new instances.

### How it is tested
- Service: a stale version is rejected and changes nothing.
- Controller: a missing version is a 400, and a conflict is a 409 in the `ResponseUtil` shape.
- Exception handler: a lost lock race is a 409 and shows no entity details.
- Real PostgreSQL: two edits from the same version (the second fails and the first survives), every change adds 1, and an edit saved after a delete now fails and the task stays deleted.
- Main flow: edit with version 0 gives 200 and version 1, a second edit with version 0 gives 409, and the first edit is kept.
- Migration: tasks that exist before V7 start at version 0 and keep their data.
- **Checked by breaking each rule on purpose** (four breaks, all caught): no version compare in the service, no `@Version` on the entity, no handler for the lock failure, and the column without a default.

## Case-insensitive email uniqueness (BE 2.3, #59)

### What we built
- `V8__unique_lower_email.sql`: a unique index `uk_users_email_lower` on `lower(email)`. The migration first looks for emails that already collide after lowercasing and stops with their names, so no row is changed or dropped silently.
- No Java change. `User.normalizeEmail` already lowercases, and a duplicate register is still a 409 (the existing check and the unique-violation handler).

### Why these choices
| Decision | Reason |
|---|---|
| Unique index on `lower(email)` | The rule lives in the database, so a row written by hand or by another client cannot break it. Teams (#8) will look users up by email |
| Keep `uk_users_email` | Dropping it saves one index but would make the old app version run without its constraint. It can go in a later slice |
| Stop on duplicates, do not merge them | Choosing which account survives is the owner's call, and the app never produced such rows |
| Not `citext` | It needs an extension, changes the column type and the entity, and the index does the same job |

### Known limits
- The previous app version runs on the new schema (the index only adds a stricter check). Rolling back needs no migration.
- The index is not tied to a query plan. It exists as a constraint, so it is not measured.

### How it is tested
- A V7 database with users is migrated to V8. Then `a@x.com` is inserted and `A@x.com` is refused by `uk_users_email_lower`.
- A V7 database with `Dup@` and `dup@` stops the migration and names the email.
- Checked by breaking it on purpose: with the `CREATE UNIQUE INDEX` line replaced, the first test fails.

## Teams design session (BE 7.0, #8)

Design only, no code. The full rules are in [ADR-0003](decisions/0003-teams-design.md).

### What was decided
- Teams have a leader (the creator) and members. A task has an optional `team_id`, set at creation. A personal task stays owner-only.
- Access: a team task is visible to every current member, and it still goes only through `findAccessibleTask` and `visibleTo`. Others get 404.
- Every member can change any field of a team task. The owner or the leader can delete it.
- One invite link per team, hashed in the database, many uses, 7 days, revocable. Joining is a `POST`.
- A leaver's tasks stay and their assignments become unassigned. The leader can remove members and hand over. Deleting a team is a soft delete.
- Every member sees the whole timeline and its durations, through an info icon on each board card.

### Why these choices
| Choice | Why | Alternatives |
|---|---|---|
| Open timeline for all members | The board shows an icon on every card, and hidden tracking feels like surveillance | Leader-only view |
| Any member edits any field | A kanban board is changed all day, and the timeline shows who did what | Owner and assignee only |
| One reusable link, hashed | No email sending, and a leaked database holds no usable links | One invite per person |
| Unassigned when a member leaves | It shows the gap and does not pile work on one person | Reassign to the leader, delete the tasks |
| Soft delete of a team | Matches tasks, and keeps the log intact | Hard delete |

### Known limits
- Confirmed after the session: Malaysia time for "on time", a deleted task's timeline is a 404, and a personal task cannot move into a team in this slice.
- Nothing is built. The issues for BE 7.0 to BE 7.3 are written after review of this PR.

## Teams and members (BE 7.0, #8)

### What we built
- `V9__create_teams.sql`: `teams` (soft delete with `deleted_at`) and `team_members` (`role` `LEADER` or `MEMBER`). `uk_team_members_team_user` stops a double membership, and the partial unique index `uk_team_members_one_leader` allows one leader per team. A new table only, so the previous app version runs on the new schema.
- Package `team`: `Team`, `TeamMember`, `TeamServiceImpl`, `TeamController`, a MapStruct mapper and the request and response records.
- Endpoints under `/api/teams`: create (201, the creator is the leader), my teams, one team, its members, leave (`DELETE .../members/me`), remove a member, hand over the leadership (`PUT .../leader`) and delete the team.
- `findMembership(teamId, userId)` is the only way to reach a team. A non-member, a removed member and a deleted team all get the same 404.

### Why these choices
| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Not a member | 404, as for tasks | A 403 would confirm that a team id exists | 403 |
| A member who is not the leader tries a leader action | 403 | The member already knows the team exists, and the message says what is missing | 404 |
| The leader tries to leave | 409 | The request is fine, the team's state forbids it | 400 |
| One leader | A partial unique index, and the service demotes the old leader and flushes before it promotes the new one | The database holds the rule, so two requests at once cannot make two leaders. A loser would hit the existing 409 for unique violations (the race itself is not tested) | Check in the service only |
| `joined_at` | Not a column: `created_at` of the membership row | The row is created when the user joins, so a second column would say the same thing | A `joined_at` column |
| Leaving or removal | The membership row is deleted | No membership history is asked for, and `task_history` (BE 7.3) records task changes | A `left_at` column |
| Deleting a team | Soft delete, members stay in the table | Matches tasks, and BE 7.3 keeps `task_history` rows | Hard delete |
| Lists | Paged, in one fixed order. A `sort` parameter is a 400 | The response contract says pages use `PageResponse`. Teams by name, members by join time, the id last | A plain list, or a sort whitelist |
| Two changes at once | Every change to the members locks the team row first (`PESSIMISTIC_WRITE`), then reads the role | A leader who just handed over must not act as the leader on a stale read. The lock makes the second request wait and read the new role | `@Version` on `TeamMember` (a 409 and a retry for the client) |
| Team name | 1 to 100 characters, not unique | Two groups may call themselves the same | A unique name |

### Known limits
- A leaver's tasks are not touched. Tasks do not know about teams until BE 7.2, which also unassigns a leaver's tasks.
- A user in a team of 10,000 members is paged, but there is no search by name.
- A deleted team cannot be restored through the API.
- Changes to one team's members run one at a time, which is fine for the size of a team. Reads take no lock.

### How it is tested
- Service unit tests (Mockito, real mapper), controller tests with the real security chain, and repository and service tests on PostgreSQL through Testcontainers.
- `TeamsMigrationTest` migrates a V8 database that has a user and a task to V9 and checks that both are unchanged.
- Checked by breaking it on purpose:
  - Promote the new leader before demoting the old one: the database test fails on the one-leader index, and the unit test fails on the call order.
  - Remove the leader check in `removeMember`: `removeMember_asAMember_isForbidden` fails.
  - Delete the `CREATE UNIQUE INDEX` line: `aSecondLeader_isRejectedByTheDatabase` fails.
  - Remove `@SQLRestriction` from `Team`: three tests about a deleted team fail.
  - Remove the team lock: `TeamConcurrencyTest` fails (a delete after a hand-over went through, or it did not wait) and two unit tests fail.
  - Remove the `sort` check: `listMine_withASortParameter_isABadRequest` fails.

### Review findings (`/code-review medium`, PR #75)
| Finding | Verdict | What we did |
|---|---|---|
| A leader's role was read without a lock, so a leader who handed over could still delete the team | Real, medium | Fixed with the team lock above and `TeamConcurrencyTest`, which holds a hand-over open while a delete starts |
| `sort` was silently ignored, unlike the task lists | Fair, low | A `sort` parameter is now a 400 |
- `OpenApiDocsTest` lists the new endpoints, so an undocumented one fails it.

## Team invite links (BE 7.1, #71)

### What we built
- `V10__create_team_invites.sql`: `team_invites` with the token's SHA-256 hash (unique), `expires_at`, `revoked_at` and `created_by`. The partial unique index `uk_team_invites_one_active` allows one link that is not revoked per team. A new table only, so the previous app version runs on the new schema.
- `POST /api/teams/{id}/invite` makes a link (leader only, 201 with `{token, expiresAt}`). The old link is revoked and flushed first. `DELETE /api/teams/{id}/invite` revokes it. `POST /api/teams/join` takes `{token}` and returns the team.
- `app.team-invite.ttl` is `P7D`. Many people can use one link until it expires or is revoked.
- Join is a no-op for someone who is already a member, so the second call returns the same team and keeps their role (a leader who opens their own link stays the leader).
- `OpaqueTokens` (random 256 bits, SHA-256 hash) is now shared by refresh tokens and invites. `TeamAccess` holds the team access rules (member, locked member, leader) that `TeamServiceImpl` used to keep to itself.

### Why these choices
| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Where the token goes | In the join request body | A token in a URL ends up in access logs and browser history. The client builds the link, for example `/join/<token>`, because the backend does not know the frontend address | A path variable such as `POST /api/teams/join/{token}` |
| Bad tokens | Unknown, expired, revoked and deleted-team tokens all give the same 404 | A valid token cannot be probed | 410 for an expired token |
| One active link | A partial unique index, and the service revokes the old one first | The database holds the rule, like the one-leader rule | Check in the service only |
| Join and revoke at once | Join finds the team, locks it, then checks the token again. Revoke holds the same lock | A leader who revoked a moment ago must not see a join go through. The check returns an id, so the second look reads the database and not a cached row | Check once |
| Token helper | One shared class for refresh and invite tokens | The same 12 lines would exist twice, and one place decides how a secret is made and hashed | Copy it into the invite service |
| No "is there a link" endpoint | Only make and revoke | #71 does not ask for it. It can come with the frontend screen | A `GET` that shows the expiry |
| TTL | A property with a default of 7 days | The leader cannot choose it yet, and tests can set it | A constant |

### Known limits
- The link is a bearer secret: anyone who has it can join until it expires or is revoked.
- The token is shown once. If the leader loses it, they make a new link, which kills the old one.
- Two requests for a new link run one after another under the team lock, and the later link wins.
- There is no cap on how many people use a link, and no rate limit on join (see #60 for login and register).
- An expired link stays in the table as a row. A purge job like the one for refresh tokens is not built.

### How it is tested
- Service unit tests, controller tests, and repository and service tests on PostgreSQL through Testcontainers. `TeamInvitesMigrationTest` migrates a V9 database that has a team and a member to V10 and checks they are unchanged. `TeamInviteConcurrencyTest` holds a revoke open while a join starts.
- The refresh token tests pass unchanged after the move to `OpaqueTokens`.
- Checked by breaking it on purpose:
  - Skip the second token check after the lock: the concurrency test and a unit test fail.
  - Join without the team lock: the concurrency test fails, because the join no longer waits.
  - Leave the old link unrevoked: the regenerate test fails on the one-active index.
  - Store the raw token: the hash test fails.
  - Ignore `expires_at`: the repository and service tests for expired links fail.

## Team tasks and the board list (BE 7.2, #72)

### What we built
- `V11__add_team_to_tasks.sql`: `tasks.team_id` (nullable, foreign key to `teams`, set at creation and never changed), `assignee_id` becomes nullable, and a partial index `idx_tasks_team_id`.
- `TaskSpecifications.visibleTo` is now "a personal task I own, or any task of a live team I belong to". `findAccessibleTask` uses the same specification (`TaskRepository.findOne`), so the list and a single task cannot follow different rules. `findByIdAndOwnerId` is gone.
- `POST /api/tasks` takes an optional `teamId` (the caller must be a member, else 404). `GET /api/tasks` takes an optional `teamId`. `PUT /api/tasks/{id}/assignee` assigns a task. `TaskResponse` has `teamId`, and `assignee` can be null.
- Any member can change a team task. Only its owner or the team leader can delete it.
- The finished-task list (`/api/tasks/history`) shows personal tasks only.
- `leave` and `removeMember` unassign that person's tasks in the team, with one update that also adds 1 to `version`.

### Why these choices
| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| One rule for a list and a single task | `findAccessibleTask` calls `visibleTo` | The rule is written once, so a team change cannot reach one and miss the other | Keep a separate repository query for one task |
| `teamId` on `Task` | A plain `UUID` column, not a relation | Nothing reads the team through the task, the foreign key is in the database, and membership is checked by the service. No lazy loading to manage | A `@ManyToOne Team` |
| A member who may not delete | 403, not 404 | The task is on their board, so "not found" would be wrong. A task you cannot see is still 404. `CLAUDE.md` now says this | 404 for every refusal |
| Assignee | A current member for a team task (so not an owner who left), only the owner for a personal task, anything else is 400 | A team task's assignee is a member or empty. ADR-0003 said "the owner or a member", and the review showed that lets an owner who left be assigned and unable to see the task. The request must name someone, so a task is unassigned only when its assignee leaves | Allow `null` to unassign, allow the owner |
| `teamId` on create | Only `teamId`, and the assignee is the creator | #72 asks for assignment through its own endpoint | An `assigneeId` on create |
| Foreign team in `?teamId=` | An empty page, not a 404 | A list filter, not a lookup. It does not say whether the team exists | 404 |
| Unassign on leave | One `UPDATE`, with `version` and `updated_at` set by hand | It touches every task of that person in one statement. Hibernate skips `@Version` on bulk updates, so the bump is done in the query | Load and change each task |
| Adding to a board, and assigning | Lock the team row first, then check the membership | A member who is being removed holds the same lock, so an assign or a new task waits and then sees them gone. Without it, a removed user could still end up as assignee | Check without a lock |
| Owner who left | Cannot see their team task any more | A team task is for the team's members. Their personal tasks are untouched | Keep owners' access |

### Measured (150,000 tasks, 50,000 in 200 teams, PostgreSQL 17, a user in 2 teams with 50 personal tasks)
| Query | Before the index | With `idx_tasks_team_id` |
|---|---|---|
| Board: one team's tasks, newest first | 10.3 ms, sequential scan | 1.2 ms, bitmap index scan |
| List: personal tasks plus my teams' tasks | 13.5 ms, sequential scan | 13.8 ms, still a sequential scan |
| List before teams existed (owner only) | 0.16 ms | |

### Known limits
- The main list (personal plus teams) is a sequential scan: the planner cannot use an index through the `OR` with the team sub-select. It is 13.5 ms at 150,000 tasks and grows with the number of tasks, not with the user's. Looking up the user's team ids first and passing them as a list gave 1.1 ms (a bitmap OR of `idx_tasks_owner_id` and `idx_tasks_team_id`), at the price of one extra query and a longer specification. Not built: it waits until the list is slow in practice.
- The owner of a team task who has left can no longer open it, and cannot be assigned to it. The leader can still delete it.
- Creating a team task and assigning one take the team lock, so they run one at a time per team, for the length of one short transaction.
- Nothing records who changed a team task until BE 7.3 (`task_history`).
- A task is unassigned only by the assignee leaving. There is no endpoint to clear the assignee.
- The previous app version cannot run on this schema once a team task has lost its assignee, because it expects every task to have one.

### How it is tested
- `TeamTasksTest` (PostgreSQL through the services): who sees what, search and the `teamId` filter, who may change, assign and delete, history, leave and remove, an owner who left, and a deleted team.
- `MainFlowIntegrationTest` has one more flow through the real security chain: create a team, invite, join, share a task, assign, a refusal, leave.
- `TeamTasksMigrationTest` migrates a V10 database that has a task to V11: the task stays personal, and the assignee may now be null.
- `AuthControllerTest` (1 more, from the review): an email over 255 characters is a 400. Broken by removing the `@Size`, and the test failed.
- Checked by breaking it on purpose, each time with a test that failed:
  - Remove the team clause from `visibleTo`: six tests fail.
  - Let the personal clause ignore `team_id`: the left-owner and deleted-team tests fail.
  - Remove the delete rule: the delete test fails.
  - Let anyone be assigned: the assign test fails.
  - Drop `isPersonal()` from the history: the history test fails.
  - Skip the unassign on leave: both unassign tests fail.
  - Take out the team lock in create and assign: `TeamTaskConcurrencyTest` (an assign and a new task while a member is being removed) and three unit tests fail.
  - Let the owner be assigned without being a member: the two owner-who-left tests fail.
  - Remove `@SQLRestriction` from `Team`: the deleted-team test fails. (The explicit join to `Team` in the sub-select is not what hides it: without the join the test still passes. The join stays for clarity.)

### Review findings (`/code-review medium`, PR #77)
| Finding | Verdict | What we did |
|---|---|---|
| A task could be assigned to its owner after the owner left the team | Real, minor | The assignee of a team task must be a current member. Tests above |
| `assign` and `create` read the membership without the team lock, so they could race with `leave` or `removeMember` | Real, minor | Both lock the team row first. `TeamTaskConcurrencyTest` holds a removal open while an assign and a create start |

## The team task timeline (BE 7.3, #73)

### What we built
- `V12__create_task_history.sql`: `task_history` (`task_id`, `team_id`, `changed_by`, `action`, `field`, `old_value`, `new_value`, `created_at`) with foreign keys, a `CHECK` on the action and `idx_task_history_task_id`. A new table only, so the previous app version runs on the new schema.
- `TaskHistoryRecorder` is the one place that writes rows. `TaskServiceImpl` calls it in the same transaction as each change:
  - `CREATED` when a team task is made.
  - `STATUS_CHANGED` for a move to `TODO` or `IN_PROGRESS`, and `COMPLETED` for a move to `DONE`.
  - `ASSIGNED` for an assignment, with the old and new user ids as text.
  - `UPDATED`, one row for each changed field (title, description, priority, due date).
  - `DELETED` when the task is deleted.
- A personal task writes nothing, and a change that changes nothing writes nothing.
- `TeamTaskUnassigner` (called by the team service on leave and remove) writes one `ASSIGNED` row per task of the person who is gone, naming who acted, then clears the assignees with the bulk update.
- `GET /api/tasks/{id}/history` returns `{entries, durations}`. The entries are oldest first with `changedBy` as `{id, fullName}`. The durations are `timeToStartSeconds`, `timeToFinishSeconds`, `leadTimeSeconds`, `finishedOnTime` and `heldByUserId`. Every member can read it. A personal task, a task you cannot see and a deleted task are all 404.
- The rules for the durations are in `TimelineCalculator`, from ADR-0002 and ADR-0003.

### Why these choices
| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Rows are never updated or deleted | `@Immutable` on the entity, no setters, and a repository that is not a `JpaRepository`: only `save`, `saveAll` and one query | The rule is kept by the shape of the code, and a test checks the repository has no delete or update method | A database trigger. It also stops our own test cleanup, so it is left for later |
| Same transaction | The recorder is called by the service, with no transaction of its own | A change that rolls back leaves no row. A test rolls back an outer transaction and counts the rows | An event after commit (it can lose a row) |
| Not a `BaseEntity` | Own entity with a time-ordered id and no `updated_at` | A row never changes, so `updated_at` would always lie | `BaseEntity` with an unused column |
| `task_id` and the foreign key | Foreign keys to `tasks`, `teams` and `users` | A soft delete keeps the task row, so the key still holds, and a stray id is refused | A plain id with no key |
| Ids in `ASSIGNED` rows | The user id as text, not the name | Names change. The frontend maps ids through the members list | Store the name |
| One row per changed field on `PUT` | `UPDATED` with the field name | The timeline says what changed. A change to the status inside a `PUT` is its own `STATUS_CHANGED` or `COMPLETED` row | One row with all fields |
| Durations | Seconds, null when they cannot be worked out | A plain number is easy for the frontend to show, and null is never zero or negative | An ISO duration string |
| Who held the task | The user in the latest `ASSIGNED` row before the last `COMPLETED`, or the person who created it | Follows ADR-0003. A task unassigned at completion has no holder | The current assignee |
| "On time" | The completion date in Malaysia time against the due date | One zone for the whole app (confirmed in ADR-0003). 2026-12-31 16:30 UTC is already 1 January in Malaysia | UTC, a zone for each team |
| No paging | The timeline is one list | One task has few changes. The list grows with every edit, so a very busy task makes a long response | `PageResponse` |

### Measured
- On 750,000 history rows (150,000 tasks with 5 rows each), the lookup of one task's rows was a parallel sequential scan, 26.5 ms in all. With `idx_task_history_task_id` it is a bitmap index scan, 6.1 ms in all, most of that the sub-select that picked the task id. Without the index every timeline would read the whole table.

### Known limits
- Nothing in the database stops an update or delete of a row. Only the code does. A trigger or restricted database rights would, and are not built.
- The timeline has no paging, and the `ASSIGNED` entries show ids, not names.
- For a reopened task the time to finish runs from the first move to `IN_PROGRESS` after the assignment to the last completion, so it includes the time the task was `DONE` in between. This is what ADR-0003 says.
- The history of a task whose team was deleted cannot be read through the API, because the task is hidden. The rows stay in the database.
- Creating a task writes `CREATED` and no `ASSIGNED` row. The creator is the first holder by definition.
- The list and board views do not show any history, only the timeline of one task.

### How it is tested
- `TimelineCalculatorTest`: a normal task, a task that was never completed, reassigned (twice), reopened, `TODO` straight to `DONE`, no assignments, unassigned at completion, the midnight edge in Malaysia time, times out of order, and no `CREATED` row.
- `TaskHistoryRecorderTest`: every action, a personal task, nothing changed, one row per changed field, the leaver rows, and that the repository has no delete or update method.
- `TeamTaskHistoryTest` on PostgreSQL: a whole life of a task row by row, a `PUT` that changes nothing, a personal task, a rollback, who can read the timeline, rows after a delete, leave and remove.
- `TaskHistoryMigrationTest` migrates a V11 database with a team task to V12. `MainFlowIntegrationTest` reads a timeline over HTTP through the real security chain.
- Checked by breaking it on purpose, each time with a test that failed:
  - Write rows for personal tasks: two tests fail.
  - Write `COMPLETED` as `STATUS_CHANGED`: four tests fail.
  - Write the row in its own transaction: `aChangeThatRollsBack_leavesNoRow` fails.
  - Give a personal task a timeline: the personal-task test fails.
  - Skip the leaver rows: both leave and remove tests fail.
  - Score the first completion: the reopened test fails.
  - Use UTC instead of Malaysia time: the on-time test fails.

### Review findings (`/code-review medium`, PR #78)
| Finding | Verdict | What we did |
|---|---|---|
| `TimelineCalculator` had its own copy of the Malaysia zone | Fair, nit | It uses `ResponseUtil.TIMESTAMP_ZONE`, so "on time" follows the zone of the response timestamp. With the zone changed to UTC the on-time test fails |
| The new timeline fields have no `@Schema(example)` | Partly fair, nit | The three fields have descriptions now. `entries` is a list of references and gets its examples from `TimelineEntry`, so `OpenApiDocsTest` accepts a list of references as documented. Not a single example for the list |

## App shell and API client (FE 2.0, #44)

### What we built
- TypeScript `strict` and Angular `strictTemplates` are on. `ng serve` sends `/api` to `localhost:8080` (`proxy.conf.json`), so the cookies stay on one origin.
- `core/api/`: the hand-written types (`api-types.ts`), `ApiClient`, `Connection` (what the banner shows) and the 401 `refreshInterceptor`.
- `core/session/`: `Session` (the user and a status: `unknown`, `anonymous`, `authenticated`) and `TokenRefresh` (one refresh at a time).
- `core/layout/`: the header (app name, and the user's name when logged in), the error banner and the not-found page. `app.routes.ts` has two empty lazy routes (`''` for auth, `tasks`) and a catch-all not-found.
- Start-up: `GET /api/auth/csrf` (the app waits for it), then `GET /api/users/me` (it does not wait).

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| API types | One file, `core/api/api-types.ts` | Features share them (`UserSummary`, `Task`), and one file is checked against `docs/api.md` | One `*.model.ts` per feature, the Angular skill's default |
| The envelope | Only `ApiClient` unwraps it. Every failure (an error envelope, a lost connection, a body that is not JSON, a 2xx that is not an envelope) becomes an `ApiError {status, message, fieldErrors}` | One place to read `result` and `msg`. Forms read `fieldErrors`, everything else reads `message` | `httpResource` (returns the raw envelope and an `HttpErrorResponse`). Unwrapping in an interceptor (changes the body type under `HttpClient`) |
| 401 | An interceptor refreshes once, shares that refresh between calls that fail together, and retries each call once. `/api/auth/*` is never refreshed. A 401 on the retry is passed on | A refresh rotates the token, and reusing a rotated one revokes the whole login (apart from a 10 s grace window). Three calls must not start three refreshes | One refresh per call. Retrying until it works |
| After a failed refresh | Only a 401 from the refresh ends the login: the session is cleared and the user goes to `/login`, once (`TokenRefresh` does it, not each waiting call). During the first check at start-up (`Session.checking`) it is only cleared. A lost connection or a 5xx keeps the session, and the caller gets that error | A refresh that cannot be reached says nothing about the refresh token. A visitor on `/register` would otherwise be sent to `/login`. The guards of FE 3.0 redirect with a return URL | Any failure ends the login, and guessing start-up from `status === 'unknown'` (both found wrong in review). Always redirect, as #44 words it |
| Start-up order | The app waits for the CSRF call only, for 5 seconds at most. The user check runs after it, without blocking | A slow or lost backend cannot stop the app from starting, and no redirect runs before the router's first navigation | Wait for `/api/users/me` before showing anything |
| Status after a lost connection or a 5xx | Stays `unknown`, not `anonymous` | We cannot tell if the person is logged in | `anonymous` |
| The banner | Shown for status 0 and 5xx. The next call that works clears it, and so does the Dismiss button. 4xx never show it | 4xx belong to forms and pages | A toast for every error |
| Code style | No role suffix (`session.ts` / `Session`), `@Service()`, OnPush (the default) | It is what the CLI generates in this version, and it matches the scaffold | Role suffixes |

### Known limits
- There are no pages. `/login` shows the not-found page until FE 3.0, and `/` and `/tasks` are blank.
- An anonymous visitor sees two browser console lines at start-up ("Failed to load resource ... 401"), for `/api/users/me` and the refresh. The browser writes them, not the app. A logged-in start-up logs nothing.
- Safari may not accept `Secure` cookies on `http://localhost`. The workaround is `COOKIE_SECURE=false` in the backend settings.
- The redirect to `/login` has no return URL yet. The guards of FE 3.0 add it.
- A write that gets a 401 is sent again after the refresh. That is safe, because a 401 means the backend did nothing.
- The interceptor cannot tell a 401 caused by a deleted user from an expired token (BE 2.5, #61).
- The redirect to `/login` for a person who was logged in is covered by a unit test only. No page makes an API call yet, so it was not seen in a browser.

### How it is tested
- 39 Vitest tests in five files: `ApiClient` (the envelope, field errors, a lost connection, a body that is not JSON, the banner, query parameters), the interceptor (one refresh for three calls, the retry, login not refreshed, a failed refresh, the start-up case), `Session`, the app start-up (CSRF first, and a write carries `X-XSRF-TOKEN` through the real app config) and the shell.
- Seen in a browser (headless Chromium, a throwaway PostgreSQL, the backend on 8080): an anonymous visit, a logged-in visit, an access cookie that is gone (one refresh, then the call repeated, and a new `access_token`), no cookies at all, and a lost connection (the banner shows, and Dismiss hides it).
- Checked by breaking it on purpose, each time with a test that failed:
  - Return the envelope instead of `data`: six tests fail.
  - Field errors always empty: one test fails.
  - Do not report failures to the banner: three tests fail.
  - Pass the `HttpErrorResponse` through unmapped: six tests fail.
  - Start one refresh per caller: the three-calls test fails.
  - Do not sign in with the refreshed user: one test fails.
  - Refresh for `/api/auth/*` calls too: five tests fail.
  - Send the retry through the refresh again: four tests fail.
  - A failed refresh keeps the session: two tests fail.
  - A failed refresh does not redirect: one test fails.
  - Redirect at start-up too: one test fails.
  - A 401 does not clear the session: one test fails.
  - Ask for the user before the CSRF cookie: one test fails.
  - Turn CSRF protection off in the app config: one test fails.
- Review fixes, broken on purpose too:
  - Any refresh failure ends the login: two tests fail.
  - Guess start-up from `status === 'unknown'`: one test fails.
  - Redirect twice: the "once for three calls" test fails.
  - Always hand back the original 401: two tests fail.
  - Check the auth path on the raw URL: the absolute-URL test fails (four more fail after it, because it leaves an open request and times out).
  - A late 401 clears whatever the status is: one test fails.
  - The checking flag is never reset: two tests fail.
  - No timeout on the CSRF call: one test fails.
  - Field errors all or nothing: one test fails.

### Review findings (`/code-review medium`, PR #83)
The reviewer does not rate findings. The severity is ours.
| # | Severity | Finding | Verdict |
|---|---|---|---|
| 1 | Major | A failed refresh logged the user out for any reason, including a lost connection or a 5xx | Fixed in `dfb5339`: only a 401 from the refresh ends the login. Otherwise the session stays and the caller gets the refresh's own error |
| 2 | Minor | Start-up was guessed from `status === 'unknown'`, which also matches after a failed start-up check | Fixed in `dfb5339`: `Session.checking` is true only while the first check runs |
| 3 | Nit | The clear and the redirect ran once per waiting call (three redirects for three calls) | Fixed in `dfb5339`: `TokenRefresh` does it once, on the shared refresh. The return URL is left to FE 3.0 on purpose |
| 4 | Nit | A late 401 from the start-up check could undo a sign-in | Fixed in `dfb5339`: it only clears while the status is still `unknown` |
| 5 | Minor | The CSRF call had no timeout, so a backend that never answers blocks start-up | Fixed in `dfb5339`: 5 seconds, then the app starts |
| 6 | Nit | One non-text value dropped every field error | Fixed in `dfb5339`: only the non-text values are dropped |
| 7 | Nit | The `/api/auth/` check worked for relative URLs only | Fixed in `dfb5339`: it compares the parsed path |

## Register, login and logout pages (FE 3.0, #45)

### What we built
- `core/session/auth.ts` (`Auth`): `login`, `register` (register, then login with the same credentials, because the backend does not log in on register) and `logout`.
- `core/session/guards.ts`: `authGuard` (to `/login?returnUrl=...`), `guestGuard` (a logged-in person goes to `/tasks`) and `safeReturnUrl`. Both guards wait for the first check at start-up (`Session.checking`).
- `features/auth/`: the `Login` and `Register` pages (signal forms) and `server-errors.ts`, the form mapper.
- `shared/field-errors.ts`: the messages of one field, shown once the field is touched or the form is submitted. Both pages use it.
- The header has a Log out button. `/` redirects to `/tasks`, and `/tasks` needs a login. `features/tasks/task-list.ts` is a placeholder so a login has somewhere to land. FE 4.0 (#46) replaces it.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Form mapper | `mapServerErrors(fields, fieldErrors)` takes a map from API field name to form field. A message for a known field becomes a `server` error on that field and goes back from `submit()`. A message for a name the form does not have is returned apart (`unmapped`) and shown on the form | A rename on either side is one line. Nothing the API says is dropped. `Object.hasOwn` stops a field called `toString` from matching | Match by the form's own key names. Drop unknown names |
| 409 on register | Becomes an `email` error on the email input in `Register`, not in the mapper | The 409 has no field map. Only register can get one, and for one reason | A general 409 rule in the mapper |
| Other errors | A 4xx without field errors (a wrong password, a 401) shows the API's `msg` on the form. Status 0 and 5xx show nothing in the page | The banner already shows those, and an error should not show twice | Show everything on the form |
| Password length | A custom validator counts bytes with `TextEncoder`: 8 to 72, as the backend does. `maxLength` is used only for the name (100) and email (255), which the backend counts in characters | BCrypt reads 72 bytes. A multibyte password of 25 letters is 75 bytes and would only fail on the server | `minLength` and `maxLength` (count characters) |
| Return URL | `safeReturnUrl` accepts a path that starts with `/` and not `//` or a backslash. Anything else is `/tasks` | A login must not become a redirect to another site. It also prepares for invite links (#8) | Accept any string |
| Guards and start-up | They wait for `Session.checking` to be false, then read the status. A failed first check (status `unknown`) counts as logged out for a private page and lets the guest pages show | A refresh of the page must not bounce a logged-in person. A lost connection must not lock the login page | Block until the status is known (hangs when the server is down) |
| Logout | Clears the session and goes to `/login` whatever the server answers | The person asked to leave. A failed call should not leave them looking at a private page | Stay logged in on error |
| Register then login fails | `Auth.register` throws `LoginAfterRegisterError`. The page says the account is ready and to log in with the same details | The account exists, so pressing Sign up again would be a 409 on the email, which is misleading (found in review) | Show the login error as a register error. Roll back, which the API cannot do |

### Known limits
- Password reset and "log out everywhere" do not exist in the backend, so they are not here.
- The first check can still be `unknown` after a 5xx. A private page then sends the person to `/login`, and the banner explains why.
- Checked against the real backend with `curl` (the 201, 409, 400 field map, 401, the cookies and the CSRF header, and logout). The pages were not run in a browser in this slice.
- The 403 on logout with a stale `X-XSRF-TOKEN` (the cookie changes at login) is not handled: Angular reads the cookie again on every request.

### How it is tested
- 83 Vitest tests in ten files, 44 of them new: the mapper, both pages (validation messages, byte counts, the 409 on the email field, API field errors on the right input, the API message for a wrong password, the return URL, a lost connection), `Auth` (register then login, no login after a failed register, logout), the guards (redirect with the return URL, the logged-in case, waiting for the first check, a failed check), `safeReturnUrl` and the header.
- Checked by breaking it on purpose, each time with a test that failed:
  - Count characters, not bytes, for the password: six tests fail.
  - Drop the 409 mapping: one test fails.
  - Accept `//` in the return URL: two tests fail.
  - Skip the login after register: three tests fail.
  - Guard does not wait for the first check: one test fails (the first version of the test did not catch it, so it now waits longer).
  - Guest guard lets everyone in: one test fails.
  - Logout does not clear the session: three tests fail.
  - Match inherited names in the mapper: one test fails.
  - Do not mark a login failure after register: one test fails.

### Review findings (`/code-review low`, PR #85)
The first run reviewed `main` by mistake and found nothing, so it was run again on the PR's worktree. The severity is ours.
| # | Severity | Finding | Verdict |
|---|---|---|---|
| 1 | Minor | A login that failed right after a good register was shown as a register error. Pressing Sign up again gave "email taken" for the address just registered | Fixed: `LoginAfterRegisterError`, and a message to log in. Test broken on purpose: it fails without the fix |

## The task list (FE 4.0, #46)

### What we built
- `features/tasks/task-list.ts` (`TaskList`) replaces the placeholder. Rows show the title, a priority badge, the status, the due date, and the owner and assignee only when they are not the logged-in user.
- `features/tasks/task-query.ts`: reads the URL values into a `TaskQuery` (`parseQuery`), writes one back (`toUrlParams`) and makes the API params (`toApiParams`).
- Status and priority filters, a sort select (11 choices from the six allowed fields) and Previous/Next. The default is newest first, 20 per page.
- `core/testing/api-fixtures.ts` has `aTask` and `aPage`.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Loading the list | `rxResource` over `ApiClient`. A spike test (`rx-resource.spec.ts`) showed that a change of params cancels the open request, and that the error is still the `ApiError` | It is the shortest code that cancels stale requests. `ApiClient` keeps unwrapping the envelope, so the page never sees it | `httpResource` (rejected in FE 2.0: it bypasses the client). A plain signal with `switchMap` (more code for the same result) |
| State in the URL | The URL query is the only state. Router input binding fills four inputs (`status`, `priority`, `sort`, `page`), and a change calls `router.navigate([], {queryParams})` | A refresh, the back button and a shared link all work, and there is no second copy of the state to keep in step | A signal that is synced to the URL |
| Bad URL values | `parseQuery` drops an unknown status or priority, a sort that is not on the whitelist, and a page that is not a whole number. The page then shows the default | A hand-edited link must not become a 400 and an error page | Send it and show the 400 |
| Clean URLs | The defaults (`sort=createdAt,desc`, page 0) are left out of the URL | `/tasks` stays `/tasks`. A shared link has only what the person chose | Always write every param |
| Page reset | A change of filter or sort goes to page 0. Next and Previous keep the filters | A filter can leave fewer pages than the page you were on | Keep the page and let the API answer 400 |
| Due date | `DatePipe` with `mediumDate` on the plain `yyyy-MM-dd` string. "Overdue" compares that string with today's local date, and a `DONE` task is never overdue | Angular reads a date-only string as a local date, so it is never shifted. Comparing strings avoids a time zone in the comparison | Parse it into a `Date` |
| Owner and assignee | Shown only when their id is not the logged-in user's | Personal tasks stay quiet and teams need no redesign (as the issue asks) | Always show them |
| Empty states | Two texts: "No tasks yet" and "No tasks match these filters" with a button that clears the filters. Both start with "Nothing here. Suspicious." | A person with a filter on needs a way out, a new person needs no button | One text |

### Known limits
- Not run in a browser, and not run against the real backend in this slice. The requests follow `docs/api.md`.
- There is no create, edit, status or delete button yet (FE 5.0, #47). The team filter and the board come with the teams screens.
- "Today" is the browser's date. A task due today is not overdue.

### How it is tested
- 100 Vitest tests (17 new): the query string into the request and back, the filter and sort writing the URL, the page reset, paging, loading, the error with retry, both empty states, the overdue highlight, `2026-12-31` staying 31 Dec, and the owner and assignee rule. The spike test is kept.
- Checked by breaking it on purpose, each time with a test that failed:
  - No page reset on a filter change: the reset test fails (and tests after it, because the open request is never answered).
  - Overdue ignores `DONE`: one test fails.
  - Owner always shown: one test fails.
  - No sort whitelist: the bad-values test fails (and later ones, for the same reason).
  - Shift the due date by a time zone: one test fails.
- A failing test leaves an open request, so `verify()` in `afterEach` fails the tests after it. Read the first failure only.

### Review findings (`/code-review low`, PR #87)
| # | Severity | Finding | Verdict |
|---|---|---|---|
| 1 | Minor | A `?page=` past the last page gave an empty list, which said "No tasks yet" and had no pager, so there was no way back | Fixed: when the page is empty but `totalElements` is above 0, the page says so and offers "Back to the first page". The test fails without the fix |

## The root redirect (FE 3.1, #90)

### What we built
- In `app.routes.ts` the `'' → tasks` redirect is now the first route. A new `app.routes.spec.ts` loads the real `routes` and checks `/` for a logged-out visitor (to `/login?returnUrl=%2Ftasks`) and a logged-in one (to `/tasks`).

### Why this choice
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Where the redirect goes | First in the list, with a comment | An empty-path route with `loadChildren` matches `/` with no child, so a redirect after it is never reached. Order is the only thing that fixes it | Give the auth routes a prefix (a URL change, and `/login` is already used). `pathMatch: 'full'` on the parent (it would still match `/`) |

### Known limits
- The page was checked in headless Chromium against the compose stack, and the test fails when the redirect is moved back. The rest of the app has still not had a full browser pass.

## The full stack in docker compose (CD 2.0, #88)

### What we built
- `backend/Dockerfile`: Maven build (tests skipped, CI runs them), then a JRE 21 image that runs as a non-root user.
- `frontend/Dockerfile` and `nginx.conf`: Node build, then `nginx-unprivileged`. It serves the app, falls back to `index.html` for Angular routes and sends `/api` to the backend.
- `backend` and `frontend` services in `docker-compose.yml`. Ports are on localhost only: the app on 4200 and the API with Swagger on 8080. `docker compose up -d postgres` still starts the database alone.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Same origin | nginx proxies `/api`, so the browser talks to one origin | Cookies (`Path=/api`), `SameSite` and the CSRF header work as in `ng serve`. No CORS to configure | Publish the backend and call it from the page (needs CORS and breaks the cookies) |
| Frontend image | `nginxinc/nginx-unprivileged`, port 8080 inside, and `npm ci --ignore-scripts` | SonarCloud failed PR #89 on S6471 (nginx as root) and S6505 (install scripts). It also matches the rule that npm install scripts stay blocked | Suppress the two findings |
| Tests in the image build | `-DskipTests` | The tests need Docker and CI already runs them. A compose build should not need Docker inside Docker | Run them in the build |
| Always on | The two services have no profile, so `docker compose up` starts all three | The owner asked for one command. The database alone is `docker compose up -d postgres` | A profile for the app |

### Known limits
- nginx exits with "host not found in upstream backend" when the backend container does not exist. Inside compose, `depends_on` prevents it.
- The `container_name` values are fixed, so two copies of the stack cannot run at once. A test of the images needs its own network (that is how this slice was checked).
- Only a local setup: no TLS, no production settings, no CI job for it. Deployment is CD 1.0 (#18).

### How it is tested
- Both images were built and run on a throwaway network and database. Through nginx: `/api/health`, the CSRF cookie, register 201, login 200 and `GET /api/tasks` 200, and the deep link `/tasks`. After the Sonar fix, the new frontend image was run with a stand-in backend: it runs as the `nginx` user, and `/` goes to `/login?returnUrl=%2Ftasks`. `docker compose up` itself was run by the owner, not in this slice.
- Running it in a browser found the white screen of FE 3.1 (#90).

## Create, edit, status and delete (FE 5.0, #47)

### What we built
- `/tasks/new` and `/tasks/:id/edit` are child routes of the list. `TaskDialog` shows them in a native `<dialog>` over it. The filters stay in the URL.
- `task-form.ts`: the form model, its rules and the two request builders.
- Row buttons: Start, Done and Reopen (`PATCH .../status`), Edit, and Delete with a confirmation (`DeleteTask`).
- `shared/modal.ts`: the `<dialog>` used by both pop-outs. `TaskChanges` tells the list to reload and what to say.
- `server-errors.ts` moved from `features/auth/` to `shared/`, because the task form uses it too.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Dialog | Native `<dialog>` with `showModal()` in one `Modal` component. Escape only asks (`cancel` is prevented), the router removes the dialog, and focus goes back to the opener | The browser traps focus and makes the list inert, with no library. The URL and the dialog cannot get out of step | A component library (a dependency for one element). A `div` with our own focus trap |
| Stale version (409) | Load the task again, fill the form with the latest values and say so. What was typed is lost | It is what the issue asks, and nothing is overwritten without the person seeing it | Keep the edited fields and refresh the others (more code) |
| Buttons by status | TODO: Start, Done. IN_PROGRESS: Done. DONE: Reopen, which goes to TODO | Only the moves that make sense are offered | Reopen to IN_PROGRESS |
| Delete on team tasks | Delete shows on every row. A 403 is shown in the confirmation | The list does not say who leads the team | Load the members to hide the button (waits for FE 8.0) |
| Reload after a change | The list marks itself stale and calls `reload()` when no load is running | `reload()` does nothing during a load, and that load may predate the change | Call `reload()` directly (the list could stay stale). A counter in the params (the list blinks to "Loading") |
| Errors in a dialog | Every failure of a dialog call is shown in the dialog, and the shell banner is cleared | The banner is behind the backdrop and cannot be used | Leave 5xx to the banner, as the other forms do |
| Busy buttons | `aria-disabled` and a guard, not `disabled` | A focused button that becomes `disabled` loses focus | `disabled` |
| Dialog tests | `core/testing/dialog-shim.ts` adds `showModal()` and `close()` to jsdom | jsdom does not have them | A real browser for component tests (later, #49) |

### Known limits
- Escape and Cancel drop unsaved input without asking. Closing while a save is running does not cancel it.
- After Start, Done or Reopen the clicked button goes away, and keyboard focus goes back to the start of the page.
- A task that no longer matches the filters leaves the list, and only the success message says what happened.
- New tasks are personal. The team and assignee fields come with FE 8.0.
- A half-typed due date was not tried. Firefox, Safari and a screen reader were not tried.
- No end-to-end test in CI (#49).

### How it is tested
- 128 Vitest tests (26 new), in `task-actions.spec.ts`, against the real task routes.
- By hand, in headless Chromium against the real backend and a throwaway database: register, create by keyboard, Start, Done, Reopen, edit by URL, a 409 from a second tab, unknown ids, delete, the Back button and a 380 px screen. Focus stayed out of the list after 12 tabs. The cleared description and due date were checked in the database.
- Checked by breaking it on purpose, each time with a test that failed: empty fields sent, the version not sent, no reload on 409, a blank title allowed, no title limit, server field errors dropped, 404 not special (on load and on save), the whole task in a status change, no double-click guard, `reload()` without waiting, delete without asking, a refused delete closing, no focus on the heading, no focus return, Escape not prevented, filters dropped on close, the banner also showing, and the title not focused on edit. For the review fix: a closed delete or save losing its failure, the banner cleared, a 5xx shown twice, and the list ignoring the error.

### Review findings (`/code-review low`, PR #93)
| # | Severity | Finding | Verdict |
|---|---|---|---|
| 1 | Major | A dialog closed while its save or delete was running lost a later failure: the error went to the closed dialog and the shell banner was cleared, so nothing was shown | Fixed: the dialog hands a 4xx to the list, with the task's title, and leaves a 5xx or lost connection to the banner. Blocking Escape was not chosen, because a slow request would trap the person in the dialog. Three tests fail without the fix |

## History page (FE 6.0, #48)

### What we built
- `/history`, behind `authGuard`: the finished tasks from `GET /api/tasks/history`, with the title, priority, finish time and a Reopen button. Sort and page are kept in the URL.
- "Tasks" and "History" links in the header.
- Parts moved out of the list so both pages use them: `TaskRow`, `Pager`, `LoadError`, `statusChanger` (one status request per task at a time) and `reloadAfterChange`.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Where the page lives | `features/tasks/` | It shares the row, pager, query parsing and status call with the list | `features/history/`, which would import from another feature |
| Sort options | Finished, created, due date, priority and title. A status sort in the URL falls back to the default | Every row is Done, so sorting by status does nothing | Offer every field the API allows |
| Finish time | `Intl.DateTimeFormat` with the browser's locale | The issue asks for the browser's locale | `DatePipe`, which uses the app's `en-US` unless locale data is registered |
| Row actions | Reopen only | The issue asks for it. A finished task is edited after reopening | Edit and Delete too |
| Focus after Reopen | To the page heading | The row and its button go away | Leave it, so focus returns to the start of the page |

### Known limits
- Team tasks are not in the history. The endpoint returns personal tasks only, and a deleted task does not show (ADR-0002).
- The list still shows dates as `en-US`. Only the history uses the browser's locale. (Fixed in FE 7.0, #49.)
- Reopen always goes to To do, and there is no undo other than Done on the list.
- Firefox, Safari and a screen reader were not tried. No end-to-end test in CI (#49).

### How it is tested
- 139 Vitest tests (11 new): `task-history.spec.ts`, one route guard test, and the header links.
- By hand, in headless Chromium (locale `ms-MY`) against the built images and a throwaway database: the login redirect, the empty state, 21 finished tasks over two pages, a refresh on page 2 and on a title sort, reopening the last row of a page, finding the reopened task on the list, and a 360 px screen. At 360 px the finish time squeezed the title onto two lines, so it now has its own line on a phone.
- Checked by breaking it on purpose, each time with a test that failed: the default sort, a status sort allowed, the page not sent, a new sort keeping the page, no reload after Reopen or after a 404, no focus move, no double-click guard, the two empty states swapped, a fixed locale, no route guard, header links shown when logged out, and `reload()` without waiting.

## Keyboard and screen reader polish (FE 7.0, #49)

### What we built
- Each page has its own title, "<page> · Ingat-lah", set by one `TitleStrategy` (`PageTitle`). The title in `index.html` was "Frontend".
- A "Skip to the content" link, the first stop of the Tab key. It is visible only while focused.
- A short announcement for a screen reader on the list and the history ("12 tasks, page 2 of 3", "Loading your tasks…"), in place of a live region around the whole list.
- The list shows due dates in the browser's locale, like the history (`formatDay`).

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Skip link | A click handler that focuses `main`, not `href="#main"` | With `<base href="/">` a plain `#main` link goes to `/#main` and leaves the page | A router fragment link |
| Live region | A one-line `aria-live="polite"` text, with the list outside it | A live region around the rows reads every row again on each change | Keep it, or move focus to the list after each load |
| Due date | `Intl.DateTimeFormat` read as UTC | A due date has no time zone, so it must be the same day everywhere | `DatePipe`, which is `en-US`. Reading it in local time shifts a day west of UTC |
| 375 px, phone width | Not done. Moved to a later slice | The owner does not plan to use the app on a phone yet | Do it now |
| End-to-end tests | Not built now | See below | A CI job now, or a script run by hand |

### End-to-end tests: not now
- **Cost, estimated, not measured:** a CI job needs both images built, the stack started, and Chromium downloaded. That is about 3 to 5 minutes against 100 s for the longest job today (`backend`, 82 to 100 s on `main`). It runs in parallel, so a PR would wait 3 to 5 minutes instead of 100 s.
- **Benefit today:** low. There are 147 unit tests, no users and no deployment. The one bug it would have caught (the FE 3.0 white screen) is covered by the rule in `STATUS.md`: open the app in a browser before closing a frontend slice.
- **Revisit** after FE 8.0 (the teams screens, so the flow covers teams) or before CD 1.0 (#18), whichever comes first. The first version would be one flow (register, log in, create, finish, see it in the history), a job that is not a required check, and a cached browser.

### Known limits
- Phone width was not checked. `STATUS.md` notes the header wraps at 360 px, and the list rows were not looked at.
- Focus does not move to the page on navigation. A screen reader gets the new title, and the skip link covers the keyboard.
- Colour contrast was not measured. A screen reader, Firefox and Safari were not tried.
- The announcement says "tasks" on the history too.

### How it is tested
- 147 Vitest tests (8 new): the skip link, the title strategy, the announcement, and the list having no live region around its rows.
- By hand, in headless Chromium against `ng serve`: the login title, the skip link as the first Tab stop, Enter moving focus to `main` without leaving `/login`, and the 404 title.
- Checked by breaking it on purpose, each time with a test that failed: no `preventDefault` on the skip link, no app name in the title, the singular count, and a live region around the list.

## The In review status (BE 7.4, #95)

### What we built
- `TaskStatus.IN_REVIEW`, between `IN_PROGRESS` and `DONE`, for team tasks only.
- V13: `ck_tasks_status` now lists four statuses, and `ck_tasks_in_review_team` says `IN_REVIEW` needs a `team_id`.
- `PATCH /status` and `PUT` on a personal task with `IN_REVIEW` are a 400 (`TaskServiceImpl.requireStatusAllowed`).
- The status sort rank is now TODO 1, IN_PROGRESS 2, IN_REVIEW 3, DONE 4. The `?status=` filter and the timeline needed no code: moves in and out are `STATUS_CHANGED` rows.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Personal tasks | Refused in the service (400) and by a check constraint | A clear message for the client, and the database stays right if code forgets | Service only |
| Finished | `completedAt` is set only by `DONE` (unchanged `Task.changeStatus`) | Review is not finished, and a reopen from `DONE` clears it | A separate review timestamp |
| Move into review | Any status to any status, by any member | The access rules stay as they are (out of scope: reviewer role) | Only from `IN_PROGRESS` |
| Existing rows | The new check only widens the old one | No data moves, so no upgrade test with data | Rewriting rows |

### Known limits
- The previous app version cannot read an `IN_REVIEW` row (unknown enum value). It runs on the new schema until a task is put in review.
- The timeline has no review duration (out of scope). A task moved to a personal one is not possible, so the constraint cannot be hit by moving.
- Flyway has no down migration. To undo, set the `IN_REVIEW` rows to another status, then restore the old checks.

### How it is tested
- `InReviewStatusTest` (5, real PostgreSQL): in and out with timeline rows, `completedAt`, the 400 by PATCH and PUT, the constraint, the filter and the sort order.
- Checked by breaking it on purpose: no service guard and no constraint each failed a test.

## The teams page and invite links (FE 8.1, #103)

The first of four slices of the teams screens (#50): #103 to #106.

### What we built
- `/teams`, behind the login, with a "Teams" link in the header: your teams and your role in each, paged, with the page in the URL.
- A create form. The API's field error lands on the name input.
- For the leader, "Make invite link": `<origin>/join#<code>`, its expiry, and a Copy button.
- `Pager`, `LoadError`, `reloadAfterChange` and `announcement` moved to `shared/`, because two features now use them. `shared/paging.ts` holds the page size, `parsePage` and the words a list counts, so the pager says "1 team" (and "1 task", which was "1 tasks").

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Code in the link | After `#` | The browser does not send that part to a server, so it stays out of access logs (ADR-0003) | A path or query parameter |
| The made link | Kept in the page's memory only, until you leave the page | It is shown once, and the server keeps a hash | `sessionStorage`, which would leave a live secret on disk |
| Replacing a link | A line above the list says a new link stops the old one | The API does not say whether a link exists, so a confirmation would show even on the first link | A confirmation dialog |
| Two clicks | One request at a time for each team | A second link kills the first, and replies can arrive out of order, showing a dead link | Disable the button, which drops keyboard focus |
| Copy fails | Select the link and say so | The clipboard API is missing outside https and localhost, and can be refused | Hide the button |
| After create | Focus the heading, then reset the form | Leaving the emptied input marked it touched and showed "Give the team a name." next to the success message. Found in the browser, not by the tests | Keep focus in the input |

### Known limits
- A link opens "Page not found" until the join page exists (#104).
- No screens to list members, leave, remove, hand over, delete a team, or revoke a link without making a new one. Left out by the owner's choice.
- Teams are sorted by name, so with more than 20 a new one can land on another page. The message still names it.
- Phone width, a screen reader, Firefox and Safari were not tried.

### How it is tested
- 165 Vitest tests (18 new, `team-list.spec.ts`).
- By hand, in headless Chromium against `ng serve`, the backend and a throwaway PostgreSQL: register, create a team with the keyboard, make a link, copy it (the clipboard matched), the code in no request URL, and the link gone after a reload.
- Checked by breaking it on purpose, each time with a test that failed: the invite button for members, the code in the path, no one-request guard, no trim, no blank check, no length limit, no field error mapping, no reload after create or after a 403, the link panel shown to a member, no focus on a new link, no selection when copying fails, the wrong word in the pager, and no focus move after create.
- The `medium` review of #107 found five small things, all fixed: a lost connection or 5xx shown twice, a lost link hidden but kept after a 403, a name typed during a create erased, the Create button dropping keyboard focus, and two stale lines in `STATUS.md`. Each code fix was broken again and a test failed.

## The join page (FE 8.2, #104)

### What we built
- `/join#<code>`, behind the login, with a Join button. Opening the link joins nothing.
- The code goes to `POST /api/teams/join` in the body. Success names the team and links to "Teams".
- A code that is missing, unknown, expired or revoked shows one plain message.
- The login redirect keeps the code after `#`: `/login?returnUrl=%2Fjoin#<code>`. The links between log in and sign up keep it, and both pages return to `/join#<code>`.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Code during login | After `#` in the login URL | It survives a reload, never reaches the server, and needs no storage | In memory (lost on a reload). `sessionStorage` (a live secret on disk). In `returnUrl` (reaches the server on a reload) |
| Which routes | `authGuard` moves anything after `#` out of `returnUrl`, for every page | One rule, and no page puts a secret in a query string by mistake | A second guard for `/join` only |
| Success | Stay on the page and name the team | Teams are sorted by name, so the new one may not be on the first page | Go to `/teams` |
| Second invite in one tab | The page starts over, and drops the answer for the old code | Only the `#` part changes, so Angular keeps the component | Reload the page |

### Known limits
- If the session ends while the join page is open, Join sends you to `/login` without the code. Open the link again.
- The code stays in the address bar and the browser history. It expires, and the leader can replace it.
- The page cannot name the team before you join: the API has no preview.
- A screen reader, Firefox and Safari were not tried.

### How it is tested
- 183 Vitest tests (18 new): `join-team.spec.ts`, the real `/join` route, and the way back through log in and sign up.
- By hand, in headless Chromium against `ng serve`, the backend and a throwaway PostgreSQL: a logged-out person signing up, another logging in (both after a reload of `/login`), a bad code and then a good one in one tab, and 332 requests with the code in no URL and no `Referer`.
- Checked by breaking it on purpose, each time with a test that failed: the code left in `returnUrl`, dropped by the redirect or after login, sign up ignoring `returnUrl`, each of the two links losing it, `/join` without a login, joining on open, two requests at once, a 400 not treated as a bad link, a lost connection shown twice, a stale answer (success and failure), no reset for a new code, and no focus move (success and bad link).
- The `medium` review of #108 found three nits. Two were fixed, each broken again to see its test fail: a `#` on a login with no valid `returnUrl` was kept (`/login#x` went to `/tasks#x`), and a 401 on Join showed a message while the app was already going to `/login`. The third (the Join button not looking disabled) was already handled by `aria-disabled:opacity-50` on `btn-primary` since #107.

## The team board (FE 8.3, #105)

The third of the teams screens (#50). FE 8.5 (#109) adds and assigns tasks on it, and FE 8.4 (#106) adds the timeline.

### What we built
- `/teams/:id/board`, linked from each team on `/teams` ("Open board"): the columns To do, In progress, In review and Done.
- Each column asks for its own tasks (`teamId`, `status`, the sort, 100 at a time). "Show more" adds a page.
- Sort by priority (high first) or due date, in the URL. A card shows the title, priority, due date (overdue in red) and assignee, or "Unassigned".
- A move is a drag to another column, or the Move choice and button on the card. The result is read out ("Moved “Plan” to In review."), the two columns load again, and focus goes to the column's heading.
- In review: the status type, the labels, the list's quick actions and the dialog's status choice. A team task in progress gets a Review button, one in review gets Back to work and Done. A personal task never gets either, and its dialog does not list In review.
- `isOverdue` and `PRIORITY_STYLES` are shared with the list now.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Columns | One request for each status | The API pages a list at 100, so one request for the whole board would cut the last columns off. A column that fails shows its own retry and the rest stays | One request, split in the browser |
| Show more | Asks for every loaded page again on a reload | A move shifts what is on each page, so keeping the old pages could show a card twice or lose one | Append the next page and keep the rest |
| Keyboard move | A select and a Move button | A closed select fires `change` on each arrow key in Chrome, so a select alone would move the card while the person is only looking through the choices | A select that moves at once. Previous and next buttons only (cannot jump) |
| Drag and drop | The browser's own, no library | The project has no component library, and a drop target only needs `dragover` cancelled. It is mouse only, so the Move choice is the way for keyboards and screen readers | Angular CDK |
| After a move | Wait for the server, then load the two columns again | The answer can be a refusal, and the other columns may have changed | Move the card first and undo on a failure |
| Order in a column | Only the sort | The board stores no order (ADR-0003), so a card lands where its sort puts it | A stored position |
| Focus after a move | The heading of the column it went to | The card and the pressed button are about to move, and focus on `body` loses the keyboard user | Keep focus on the card |
| Review button on the list | For a team task in progress only | The API refuses In review on a personal task (BE 7.4), and a button that always fails is worse than none | Show it and show the 400 |

### Known limits
- Cards cannot be dragged with a finger. Phone width was not looked at.
- A board with more than 100 tasks in a column needs Show more. The counts in the headings come from the API.
- Adding, editing and assigning tasks are not on the board yet (#109).
- A screen reader, Firefox and Safari were not tried.

### How it is tested
- 214 Vitest tests (31 new): `team-board.spec.ts`, the Teams link, and In review in the list and the dialog.
- By hand, in headless Chromium against `ng serve`, the backend and a throwaway PostgreSQL: the four columns and counts, the sort, a move with the keyboard alone (focus ended on the column), a real mouse drag, a drop on its own column, In review in the list and the dialog, the API refusing a personal task in review, and a stranger on the board. It also showed the layout at 1280 px.
- Checked by breaking it on purpose, each time with a test that failed: the sort, team and status filters, the page size, Show more losing page 0, no reload of the source or the target column, no focus move, a drop on the own column, a drop with no card, no highlight, no reload after a 404, a 400 not treated as gone, a same-column move, the column header reading a failed column, and for In review: Review on a personal task, no Review for a team task, and the dialog offering In review to everyone or no one.
- The column test for a failed column found a real bug: the header read `value()` of a resource in an error state, which throws. It uses `hasValue()` now.
- A guard against a double move was dead code (`statusChanger` has it), so it was removed. Breaking it in `statusChanger` fails "moves one card at a time".

## Add, edit and assign on the team board (FE 8.5, #109)

The fourth of the teams screens (#50), after the board (#105) and before the timeline (#106), which changes the same cards.

### What we built
- The board has child routes, `/teams/:teamId/board/new` and `/teams/:teamId/board/:id/edit`, so it stays on screen under the dialog, as the task list does. The board has a New task button, and each card has an Edit link. Both keep the sort.
- The task dialog is the one the list uses. It closes to the page it was opened on, with that page's query (`navigate(['.'], { relativeTo: route.parent })`), instead of always to `/tasks`.
- A new task from the board sends the `teamId` of the board's route. It lands in To do, and the API makes its creator the assignee.
- The edit dialog of a team task has "Assigned to": the team's members (the first 100), with the current assignee chosen. A task whose assignee left shows "Unassigned" too.
- The board listens to the dialog (`TaskChanges`, the same service the list uses): all four columns load again and the notice shows.
- The route parameter of the board is `teamId` now, so it cannot be mistaken for a task's `id`.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Save order | Save the task, then assign | Assigning changes the task's `version`, so a save after it is refused as stale. A save first, with the version it read, works | Assign first, then save with the version from the answer |
| The two requests | The assignment is part of Save | One button, as for every other field. It is only sent when the choice changed | A separate Assign button with its own request |
| The assignment fails | The dialog stays open, says "Saved, but the assignee was not changed: …", loads the task again and tells the board | The save did go through, so the board must show it, and the form must hold the new version | Close and show a message on the board. Undo the save |
| Closed during the assignment | The board shows the failure, as it does for a failed save | The dialog is gone, so it cannot say it | Ignore it |
| Close target | Route-relative, from the dialog's parent route | One rule for the list and the board. `..` goes up one URL segment, not one route, so it breaks on `:id/edit` | A `returnTo` query parameter (an address to validate) |
| Team of a new task | From the board's route parameter `teamId` | The dialog has no team of its own, and the list's route has no such parameter, so a new task there stays personal | A new input on the dialog |
| Members | Loaded when the edit dialog of a team task opens | Most edits do not assign, and a personal task never asks | Load them with the board |
| Assign on a new task | No control | The API sets the assignee to the creator when a task is made. Edit it afterwards to hand it on | Create, then assign in the same dialog |
| Unassign | Not possible | `PUT /assignee` needs a member's id. A task nobody holds shows "Unassigned" and stays so unless someone picks | |

### Known limits
- Only the first 100 members can be chosen.
- The dialog cannot leave a task unassigned once it has an assignee. The API cannot either.
- A save that works and an assignment that fails are two requests, so a lost connection between them leaves the first done. The dialog says so.
- Deleting a task from the board is not built.
- A screen reader, Firefox and Safari were not tried.

### How it is tested
- 226 Vitest tests (12 new): `team-board-tasks.spec.ts` on the real routes, and the personal task in `task-actions.spec.ts`.
- By hand, in headless Chromium against `ng serve`, the backend and a throwaway PostgreSQL: a new task with the keyboard alone, Escape keeping the sort and giving focus back, an edit and assign to a second member, a second save straight after (no 409), the second member reassigning, and a personal task with no assign control that closes to `/tasks`.
- Checked by breaking it on purpose, each time with a test that failed: no `teamId` on create, the close going to `/tasks` or dropping the sort, an assignment sent when unchanged or never, the dialog closing after a failed assignment, no reload of the task or the board after it, members loaded for a personal task, the assign control shown to everyone, no Unassigned choice, the board ignoring changes or showing no notice, no outlet, a New link to the wrong page, and an Edit link dropping the sort.
- Two checks I wrote were dead: one only repeated "unchanged", and one on `teamId` could not differ for a personal task. Both were removed. A test that looked for the select alone passed for a personal task by accident (it shows "Loading the members…"), so it looks for the label and that text too.

## The team task timeline (FE 8.4, #106)

The last of the teams screens (#50). Every card on the team board has a small clock icon. It opens the task's timeline in a dialog.

### What we built
- A clock button on each card, named "History: <title>" for a screen reader. It opens a native `<dialog>` (the shared `Modal`): Escape or Close shuts it, and focus goes back to the icon.
- The dialog asks for `GET /api/tasks/{id}/history` and the team's first 100 members when it opens, and not before. The board never asks for a timeline.
- "How it went": time to start, time to finish, from creation to done, on time, and who held it. A value the API sends as `null` reads "Unknown", never 0. A task that was never finished shows all five as Unknown.
- "Changes", oldest first, one line each with who and when ("Bob moved it from To do to In progress"). An assignment holds user ids, so the members give them names. An id that is not a member now reads "a former member".
- A description change says only that it changed, because a description can be long. A rename shows both titles. Priority and due date show both values.
- The card's action row wraps, so the Move choice keeps a readable width next to the new icon.

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Where it shows | A dialog, opened by an icon | Same pattern as the task dialog, the keyboard is trapped and Escape works, and the columns do not jump | An expanding card. A page of its own |
| When it loads | On open, every time | The timeline changes with each move, and a cached one would be stale. The board stays one request per column | Load with the board. Keep it after the first open |
| Names of an assignment | The members list, fetched with the timeline | The API sends ids for assignments. The names of a changer come with the entry | An extra field in the API. Only the card's assignee |
| Members fail to load | The timeline still shows, with "a former member" | Names are a nicety, the changes are the point | Block the dialog on both |
| Durations | The API's seconds as the two biggest units ("1 d 5 h") | Short and readable. Under a minute reads "under a minute" | Exact seconds. A library |
| A 404 or 400 | "This task's history isn't available" | The task may be deleted, or the id is not an id. The same wording for both | The shell banner |

### Known limits
- Only the first 100 members give names.
- No live update: close and open it again to see a new change.
- The dialog is not a route, so a link cannot open it.
- A screen reader, Firefox and Safari were not tried.

### How it is tested
- 236 Vitest tests (10 new, in `team-board-timeline.spec.ts`).
- By hand, in headless Chromium against `ng serve`, the backend and a throwaway PostgreSQL: no history request when the board loads, Tab to the icon and Enter, one request, the dialog holds focus, Escape closes it and focus returns to the icon. A leader and a member made a task, assigned it, moved it and finished it, and the timeline showed all four changes with names.
- Checked by breaking it on purpose, each time with a test that failed: a null shown as a duration, a former member shown as an id, an unknown "on time" shown as No, and a 404 not handled.

## Rate limiting for login and register (BE 2.4, #60)

Two layers. Per email: 5 login attempts in 15 minutes. Per client address: 60 logins and 60 registrations in 15 minutes, counted apart. A successful login gives one attempt back. Over a limit the answer is a 429 with a `Retry-After` header and the message "Too many attempts, try again later".

### What we built
- `KeyedRateLimiter`: one Bucket4j bucket per key (`refillIntervally`, all attempts come back together at the end of the window) in a bounded Caffeine cache. `LoginRateLimiter` (key: the email, trimmed and lower-cased) and `AddressRateLimiter` (key: endpoint and address) are built on it.
- `AuthServiceImpl.login` takes an email attempt before it checks the password. A successful login clears the email's count.
- `AuthController` takes an address attempt first on `login` and `register`, so a blocked address does not use up the attempts of the email it is guessing. After a successful login it gives that one attempt back (`addTokens(1)`, never above the limit). Nothing clears an address, and registering is never refunded.
- The 429 is the same message for an email with an account and one without, and for both layers. The limits run before any database lookup.
- An IPv4 address is counted whole. An IPv6 address is counted by its /64 (the first 64 bits), however it is written, and an IPv4 address inside IPv6 counts as the IPv4 one.
- The client address is `request.getRemoteAddr()`. `X-Forwarded-For` is believed only from a proxy in `TRUSTED_PROXIES`, through Tomcat's remote IP valve (`server.forward-headers-strategy: native`). The default trusts this machine only. In `docker-compose.yml` the frontend's nginx has a fixed address (172.30.0.10) and is the only trusted proxy.
- A blocked key is logged once per window, not once per request: a fingerprint for an email, the address for an address. No email, no password. The 429 handler does not log.
- The login and register pages show the API's message. No countdown.
- Settings: `app.login-rate-limit` (`attempts`, `ip-attempts`, `window`, `max-cache-size`).

### Why these choices
| Topic | Choice | Why | Alternatives considered |
|---|---|---|---|
| Library | Bucket4j (local, in memory) with Caffeine | The refill and concurrency maths is already tested, and the same buckets can move to Redis or JDBC if there are several replicas | A hand-written counter map |
| Email limit | In the login service, before the password check, 5 per 15 minutes | The email is in the body, and the service knows the outcome, so it can clear the count on success. A guess must not cost a BCrypt run once the limit is hit. The take is atomic, so parallel guesses cannot go past 5 | A filter. Count after a failure |
| Address limit | In the controller, 60 per 15 minutes for each of login and register | See "The number" below | A filter. A shared count for both endpoints |
| The number | 60 per 15 minutes, 12 times the email limit | One address can be a whole office, a campus or a phone network, and a login is rare for each person. 60 lets about 15 people behind one address each mistype a few times. One machine is held to 240 attempts an hour, so spraying one password over many emails reaches about 5,700 emails a day, not millions. A person at a keyboard never meets it | 20 (a busy office is blocked). 200 (one machine reaches about 19,000 emails a day) |
| Refund one on success | A successful login gives back the one attempt it took. It does not clear the count | Honest logins must not use up the budget of an office, only failed ones should. A clear would let a script with one real account wipe its own failed guesses, and one token back cannot: the failed attempts stay counted | Count every login, success or not. Clear on success, as for an email |
| Login and register apart | Separate counts for each | A flood of sign-ups from one address must not block the logins of the people behind it | One shared count |
| IPv6 | Count the /64, not the whole address | One IPv6 client normally owns a whole /64 (2^64 addresses) and could use a new one for every request, so the limit would do nothing. IPv4 stays whole, because one address is one client or one NAT | The whole address. A /56 or /48 (a site with many people would share one count) |
| Trusting `X-Forwarded-For` | Only from `TRUSTED_PROXIES`, and the client is the last address in the header that is not a proxy | A client can send any header. Believing it would let an attacker choose a new address for every request. The nginx here adds the real address at the end, and what a client wrote before it is ignored | The first address in the header. Trust any private address (a pod next to the API could then invent one). Our own code instead of Tomcat's valve |
| Where the address check sits | The controller, with the email check in the service | The request is there, and the 429 goes through the one exception handler. A filter would need its own copy of the envelope | A filter before the controller |
| Refill | `refillIntervally` | Easy to say and to test: "5 per 15 minutes". A greedy refill would give one attempt every 3 minutes | `refillGreedy` |
| Key for an email | The normalized email, whether or not it exists | A 429 must not show which emails have an account | Only existing accounts |
| Cache bound | At most 10,000 emails and 10,000 addresses, dropped after at least 15 minutes without use | Keys come from the client, so an unbounded map is a memory attack. An entry is never dropped before its bucket has refilled, so dropping loses nothing. An email is at most 255 characters (`@Size`, from the review), so a key is small | No bound |
| Register's 409 | Kept | The form must say the email is taken, and hiding it needs an email confirmation flow, which the app does not have (follow-up). The address limit now bounds the probing to 60 a window for each address | A generic answer on register |
| Logging | Once per key per window. A fingerprint for an email, the address itself for an address | A flood of blocked requests must not become a flood of log lines. An address is also in the server's access log, and an email is not worth writing in a log | A line for each block. The email |

### Known limits (accepted)
- **Lock-out by someone else.** Anyone can send 5 wrong passwords for an email and block that person's login for up to 15 minutes. A correct password does not help while blocked. A short window keeps it small, and a lock-out email or a CAPTCHA is out of scope.
- **In memory and per instance.** After a restart every count is empty. With 3 replicas an email gets 15 attempts and an address 180. A shared store is needed before a second replica (follow-up).
- **A script with one real account can log in for free.** Its good logins cost the address nothing, so it can send them between guesses. Its wrong guesses still count, so it gets no more guesses.
- **Many addresses get around the address limit.** A botnet has many addresses. The email limit still holds each account at 5 attempts per window.
- **Many people behind one address share its 60.** A big office could block itself. The number is a setting. An IPv6 /64 is one count too, which is right for one client and wrong for a shared network that uses a /64 for many people (some mobile networks).
- **The proxy chain must be right.** If another proxy sits in front of nginx (for example a load balancer), nginx sees its address and every client looks the same, until that address is in the chain and trusted. This is for the deployment slice (#18) to set, with `TRUSTED_PROXIES`.
- **The compose network is fixed.** `docker-compose.yml` uses 172.30.0.0/24. A machine that already uses it needs another range, in both places.
- **A flood of keys can free a count.** Above 10,000 tracked keys Caffeine drops some. For emails that costs about 10,000 requests from addresses that are each held to 60 a window, so it takes many addresses.
- **The email can still be probed.** Register's 409 shows which emails exist, 60 times a window for each address.
- **A count can be lost to a race.** A successful login for the same email, or an eviction, can drop a bucket while another request has just taken an attempt from it. One extra guess at most, and only with the right password.
- **Every email attempt counts until one succeeds.** Four typos and then a correct password still works, and clears the count.
- **The log fingerprint is a plain 32-bit hash.** Someone who can read the logs can test a list of emails against it. They learn only that an email was blocked, and a keyed hash needs a new secret.
- **No countdown.** The pages show the message, and `Retry-After` is for other clients.

### How it is tested
- `LoginRateLimiterTest` (4, fake clock): refused with the time left, all 5 come back together, `reset`, bounded cache.
- `AddressRateLimiterTest` (16): refused with the time left, another address and the other endpoint are not affected, all attempts come back after the window, bounded cache, 200 parallel requests let exactly 60 through, a refund gives back one attempt, never above the limit, for that address and endpoint only, IPv6 shares a count inside its /64 (however it is written) and not outside it, IPv4 is counted whole, an IPv4 address in IPv6 is the same client, and text that is not an address is kept as it is.
- `RateLimitLoggingTest` (4): 13 blocks of an address give one line, and a new window gives another. Each address and each email is logged once. The log holds no email. A successful login starts the email's logging over.
- `AuthServiceImplTest` (5 new): 429 after five wrong passwords with the password checked only five times, case and spaces share a bucket, an email with no account is blocked the same way and the repository is never asked, another email is not affected, a success gives the attempts back, and 40 parallel wrong passwords let exactly 5 through.
- `AuthControllerTest` (9 new): the address is checked first and is the caller's, a good login refunds one attempt while a wrong password, an email block and a registration refund nothing, a blocked address on login and on register is a 429 with `Retry-After` and never reaches the service, and a login email over 255 characters is a 400.
- `TrustedProxyClientAddressTest` and `UntrustedProxyClientAddressTest` (7), against a real server and PostgreSQL, because only Tomcat reads `X-Forwarded-For`: from a trusted proxy each forwarded address has its own count, an address invented at the front of the header is ignored, 10 good logins from an address allowed 3 all pass and 3 wrong ones still pass but the fourth is refused, registrations are never refunded, and 20 parallel requests let exactly 3 through (limit 3 in the test). From an untrusted sender the header is ignored, so invented addresses do not give a fresh count.
- Vitest (2 new): the login and register pages show "Too many attempts, try again later" on a 429.
- `docker compose config -q` accepts the compose file. The compose run itself was not tried.
- Checked by breaking it on purpose, each time with tests that failed: no email `consume` (4), no `reset` (1), no normalization (1), email `consume` after the password check (4), no `@Size` on the login email (1), valve off (3), every sender trusted (1), no address check on login (4), a log line for every block (4), no refund (2), a refund that clears everything (1), a refund on registration (2), IPv6 counted whole (2), IPv4 grouped by /24 (10), a /48 instead of a /64 (2), and the pages' 4xx rule narrowed to below 429 (1 each).

## Less noise from the service aspect (BE 2.6, #62)

`ServiceLoggingAspect` wrote an INFO line for every service call and a WARN line for every exception. Two cases were noise.

| Decision | Reason | Alternative |
|---|---|---|
| A health probe logs at DEBUG, not INFO. It is found by its target (`instanceof HealthService`) | Probes run every few seconds and say nothing new. Nothing else changes for other services | Skipping the pointcut for the health package: it hides the line in DEBUG too |
| An expected business exception (404, 400, 401, 403, 409, 429) logs at DEBUG in the aspect, not WARN | `GlobalExceptionHandler` already logs "Request rejected" at WARN, and the rate limiter logs a block once. A second WARN said the same thing | Removing the handler's line: the handler is the one place that knows the HTTP status |
| Any other exception still logs WARN in the aspect | A 500 is logged at ERROR with a stack trace by the handler, and the aspect line is the one with the timing | |

Not covered: the handler's own line (`Request rejected`) and the rate limiter's are unchanged. The aspect does not log the arguments, as before.

**Checked by** putting the old aspect back: the health test and the business exception test fail. `ServiceLoggingAspectTest` uses a log appender and a proxy with the real aspect, and adds 4 tests.

## Small review findings (BE 2.7, #63)

Three findings from the first reviews, none with a user-visible bug yet.

| Decision | Reason | Alternative |
|---|---|---|
| `HandlerMethodValidationException` returns one entry per field. A validated object (`ParameterErrors`) gives `field -> message`, a plain parameter gives `name -> message`, and a parameter with no name gives `parameter` | It was one message per parameter, so a body with two bad fields showed one. Now it matches `MethodArgumentNotValidException`. It only happens on a method that also has a constraint on a plain parameter | Leaving it: a client that sends a bad `page` and a bad body would fix them one at a time |
| `@SQLDelete` on `Task` and `Team` also sets `updated_at`. **It uses the database clock (`now()`)**, not the application `Clock` | `@SQLDelete` is a fixed SQL string, so it cannot take the injected `Clock`. It only runs on an accidental `repository.delete()`. The normal path is `markDeleted(Instant)`, which uses the app clock. In one statement `deleted_at` and `updated_at` are the same instant. The two clocks can differ by the clock skew between the app and the database | Removing `@SQLDelete`: a stray `delete()` would then remove the row |
| One `Clock` bean (`ClockConfig`, `Clock.systemUTC()`), injected only into `TaskServiceImpl` and `TeamServiceImpl`. In those two classes every `Instant.now()` uses it. `leave` and `removeMember` take one instant and pass it to `TeamTaskUnassigner.unassignAll`, so the member row, the history rows and the unassign update of one call share one time | Tests can pin the time for completion, delete and the timeline. A class we did not change keeps `Instant.now()` | A `Clock` in every class (refresh tokens, invites, the JWT provider): a bigger diff with no test that needs it yet. Each takes the clock when it is next changed |

Not covered: the other `Instant.now()` calls (`RefreshTokenServiceImpl`, `TeamInviteServiceImpl`, `JwtTokenProvider`). `TeamTaskUnassigner` no longer reads a clock: the team service gives it the time.

**Known limit, name collision:** `data` is one `field -> message` map. If a plain parameter and a body field of the same method have the same name (a `title` parameter and a `title` field), `putIfAbsent` keeps the first message and the other is lost. No endpoint does this today. A prefix such as `body.title` would fix it but would differ from the other validation errors, so it waits until an endpoint needs it.

**Checked by** breaking each fix: removing `updated_at` from the `Task` or `Team` SQL fails its persistence test (the `Team` test moves `updated_at` back an hour first, because `@DataJpaTest` runs in one transaction and `now()` is its start), going back to `Instant.now()` fails the task and team service tests (including the one that checks `unassignAll` gets the same instant), and skipping the `ParameterErrors` branch fails the handler test.

## Due date reminder emails (BE 10.0, #123)

At 10:00 Malaysia time on the due date, the assignee of a task gets an email. The text is written by an AI and is funny and varied, and a fixed text is sent if the AI fails.

| Decision | Reason | Alternative |
|---|---|---|
| A job runs every 5 minutes (`@Scheduled`, zone `Asia/Kuala_Lumpur`) and does nothing before 10:00. It is not a once-a-day cron at 10:00 | A restart or a crash at 10:00 would lose the whole day. The next run after 10:00 sends what is left | One cron at `0 0 10 * * *` (simpler, loses a day when the app is down at 10:00) |
| Only tasks due **today** are reminded. A task that was due yesterday is never reminded late. At most 100 reminders per run (`app.reminder.batch-size`) | The owner decided it. A first run after a long stop must not flood the mail account or the AI bill. What is left goes out in the next run, the same day | Remind overdue tasks too (rejected by the owner) |
| `tasks.reminder_sent_at` (V14) marks a reminder. The task is claimed by one `UPDATE ... WHERE reminder_sent_at IS NULL AND due_date = today AND status <> 'DONE'` before the mail is built. Only a result of 1 sends | Two instances, or two overlapping runs, cannot both send. The UPDATE checks the task again, so a task finished or moved a moment ago is skipped. It does not change `version` or `updated_at`, so it never fails someone's open edit | A scheduler lock (ShedLock) as well: not needed while the claim is atomic. A separate `reminders` table: more rows for one flag |
| If the mail fails, the claim is given back (`releaseReminder`) and `reminder_failures` goes up. The next run tries again the same day. After 3 failures the task is left out. A release that itself fails is logged and does not stop the run | A mail outage must not lose the reminder, and a bad address must not fill the 100 of every run for the whole day (found in the review). Only tasks due today are looked at, so a retry ends with the day | Keep the claim and lose the reminder. A retry queue (out of scope) |
| The claim also checks the assignee that was read, and that the task is not deleted and its team still exists | The job reads a task and claims it a moment later. A member removed in between must not get a mail about a team task (found in the review) | Reload the task after the claim (one more query) |
| `Task.setDueDate` clears `reminder_sent_at` when the date changes. The same date saved again keeps it | A new date needs its own reminder, and an edit of the title must not send a second one | Clear it in the service: another code path could forget |
| The recipient is the task's assignee. A personal task's assignee is its owner. A team task with no assignee gets nothing, and a team task of a deleted team is skipped | The owner decided "assignee only". The same rule as the board: a deleted team hides its tasks | Mail every team member (rejected) |
| The AI gets only the title and the priority, plus a random tone from a list of 10. It never gets the description, the name or the email. The greeting ("Hi <name>") is added by us | Less personal data goes to a third party, and a tone list keeps the messages varied | Send the whole task for richer text (more data out, little gain) |
| The AI call uses the official Anthropic Java SDK, model `claude-haiku-5-5` (`AI_MODEL`), effort low, 10 s timeout, no retry. **On any failure the fixed template is sent. There is no second AI path** | The owner decided it. Haiku 5.5 is the cheapest current model ($0.10 and $0.50 per million tokens). A reminder never waits for a slow AI | `RestClient` by hand (rejected by the owner), Spring AI (a large layer for one call), a Python service (a second deployment) |
| The title is typed by a user, and on a team board by someone else than the reader, so it can try to steer the AI. It is passed as data between `<task>` markers, the answer is plain text, and an answer that holds a link, a bare domain or an `@` is refused (the template is sent). `<` and `>` are taken out of the title so it cannot close the marker. The subject has no line breaks (also in the template, where the title is used) and is capped at 100 characters, the body at 600, never in the middle of an emoji | A teammate could set a title that makes the AI write a phishing link into another member's mail. Plain text mail has nothing to run | HTML mail (needs escaping, more risk) |
| Mail goes through Spring Mail to Brevo SMTP with STARTTLS, behind an `EmailSender` interface. `MAIL_PASSWORD` and `AI_API_KEY` have no defaults. Tests get fake values and the job is switched off in them | #115 (email verification) needs the same sender. A secret with a default would start the app with a wrong key | Brevo's HTTP API (one more client) |
| The reminder is an HTML email with a plain text part: a purple header ("Due today"), the AI text as paragraphs, and a card with the task and a priority colour (red, amber, green). Everything from the AI, the title and the name is HTML-escaped, and there is no link and no image | The first version was plain text and looked dull. Escaping keeps the AI from adding markup, and no link means nothing to phish with. A table with inline styles is what mail clients render | A template engine (Thymeleaf): one more dependency for one email. A "Open Ingat-lah" button: needs a public URL setting, so it waits for the deployment |
| The email layout lives in files: `resources/mail/layout.html` (header, card, footer, shared by every email) and one content file per email (`reminder.html`). `MailTemplates` fills `{{slot}}` (escaped) and `{{{slot}}}` (raw, for HTML the caller built). A missing value or file is an error | Colours and wording change in an HTML file, and #115 reuses the layout with its own content block. A typo in a slot fails a test, not a user's inbox | Thymeleaf (one more dependency for a few emails, worth it only if templates need loops or conditions), the HTML as a Java text block (hard to edit, not shared) |
| `ReminderService` is a `@Component`, not a `@Service` | The service log aspect would write a line every 5 minutes, all day. The job logs one line only when it found something | `@Service` and a DEBUG exception in the aspect |

Not covered: an opt-out or a time per user, a reminder before the due date, a retry queue, and a shared lock between instances beyond the claim (the claim is enough: a second instance only wastes one query). The mail is sent one by one in the job's thread, so a run of 100 with a slow AI can take a few minutes: the 10 s AI timeout bounds each one.

**Known limits, from the review and left as they are:**
- A failed mail makes a new AI call on each retry (3 at most per task). The cost is small and bounded, and keeping the text between runs would need a column.
- A task moved to tomorrow and back to today after its reminder is reminded again: a new date gets its own reminder, and moving back is a new date.
- `AI_API_KEY`, `MAIL_USERNAME`, `MAIL_PASSWORD` and `MAIL_FROM` have no defaults, like `DB_PASSWORD`, so the app does not start without them, also with `REMINDER_ENABLED=false`. A secret with a default would start with a wrong key. `.env.example` and `docker-compose.yml` carry the names.
- `ReminderService` is a `@Component` on purpose (see the last row above). It is the first scheduled job that runs in each instance.
- A cleverly written title can still make the AI write something odd without a link. The title is data between markers and the text is plain.

**Known limit:** an answer that the AI makes up can still be odd or rude in a joke. The prompt asks for a funny, friendly tone, and nobody reads it before it is sent.

**Checked by** breaking each rule once. Removing the "not yet reminded" check from the claim fails `twoClaimsOfOneTask_giveOneWinner`. Removing the release fails `whenTheMailFails_theClaimIsGivenBack_andTheNextRunSendsIt`. Not clearing the mark on a new date fails `aNewDueDate_getsItsOwnReminder`. Removing the cap fails `aRunSendsAtMostBatchSizeReminders`. The "today only" rule is in two queries (the list and the claim), so only breaking both fails `aTaskDueYesterday_orTomorrow_orDone_orWithoutAssignee_isNotReminded`. The tests use a real PostgreSQL with real commits. The writer is tested against a fake server on this machine with the real SDK. No test sends mail or calls the AI.

## Email verification and the same answer on register (BE 8.0, #115)

Register answers the same for a free, a waiting and a taken email, and an account can log in only after its email is verified. The full reasoning is in ADR-0004.

| Decision | Reason | Alternative |
|---|---|---|
| `POST /api/auth/register` always answers 202 with no `data`. The 409 is gone. It takes the same BCrypt run on every path, and the mail goes out on a bounded executor thread (`mailExecutor`, 2 threads, queue of 200, a full queue drops the mail and logs it) | A 409, a different body, or a request that is 300 ms slower when it sends a mail would each show which emails have an account. The BCrypt run dominates the time, and the mail does not wait for SMTP | Send the mail in the request (a slow SMTP shows in the time). A durable outbox table (a retry queue is out of scope: the person can ask for a new link) |
| An account that is not verified cannot log in: 403 "Verify your email first", only when the password is right. A wrong password is the same 401 as ever | Only someone who knows the password learns that the account exists and waits. The person gets a message that says what to do. The owner chose this over "let them in with personal tasks only" on 2026-12-28 | The same 401 for both (safer, but a person with the right password cannot tell why they are refused). Limited access for unverified accounts: a gate on every team path and on the reminder job, and a stranger could use someone else's address |
| The check is in `AuthServiceImpl.login`, after `authenticate`, not in `UserDetails.isEnabled()` | Spring checks `isEnabled()` before the password, so it would answer "disabled" to a wrong password too | `isEnabled` (leaks, see ADR-0004) |
| `users.email_verified_at` (V15), `NULL` until verified. Every user that exists at V15 gets `created_at` | Nobody is locked out by the migration. A new column and a new table only, so the previous app version runs on this schema (its new accounts stay unverified, and it does not check at login) | A boolean (loses the time). A `verified` status on a state machine (not needed) |
| `email_verifications`: one row per user. It holds the SHA-256 hash of a 256-bit token, `expires_at` (24 h, `app.email-verification.ttl`), and the mail count: `send_count` since `window_started_at`, and `last_sent_at`. A new link replaces the token **in the same row**. Using a link **deletes** the row, and the delete (matching the id, the token hash and the expiry) decides who won | Same token design as refresh tokens and invite links. A deleted row cannot be used twice, and a link replaced a moment ago matches nothing. The count lives in the row, so the mail cap holds across restarts and instances | A `used_at` column (needs a second check and the table keeps growing). Storing the raw token (a leaked database would hold working links). A cap in memory (lost on restart, per instance) |
| A used, expired or unknown link is the same 404, and the token is in the request body (`POST /api/auth/verify`), after `#` in the link: `<frontend-url>/verify#<token>` | Valid tokens cannot be probed, and a token stays out of access logs, browser history sent to the server and the `Referer` header | A query string (reaches the server and its logs). `GET` with the token (a mail scanner could use the link) |
| The page `/verify#<token>` has a **password field** and a button. Opening the link verifies nothing. `POST /api/auth/verify` takes `{token, password}`, and the password must be the one the account holds now. A wrong password is the same 404 as a bad link and **does not use the link up** | A link mailed for someone else's sign-up must not verify an account with their password: the owner types their own password and it does not match. Mail scanners and link previews open links, and they would use up the token. The same page design as the join page | A button only (the first version: a stranger who registers second could get the owner to verify an account with the stranger's password). Verify on load |
| Registering again while the email waits for its link **replaces the name and the password**, replaces the link, and mails the new one (last registration wins), but only if the cap below allows it. It is done in one transaction under a row lock (`lockPendingByEmail`), the same lock `verify` takes | Without it, someone could register another person's email with a password they know. The old link dies with the old password, so it can never verify an account with a password its owner did not set | Keep the first password (the stranger keeps access). Reject with a 409 (the leak this slice removes) |
| **At most 5 verification mails per address per hour** (`app.email-verification.max-mails`, `mail-window`), counted in the database. At the cap a sign-up for a waiting address **changes nothing**: not the password, not the link, no mail. The cap is checked before anything is replaced | A stranger must not be able to fill an inbox, or churn a waiting account, by registering the same address again and again. The owner's decision. A resend is capped the same way, and also waits one minute after the last mail (`resend-cooldown`) | The cap in memory like the login limit (per instance, lost on restart). A cap on the address of the caller only (the 60 per 15 minutes of #60 would let one address send 60 mails an hour to one inbox) |
| Wrong passwords on a link count against the login limit of the same email (5 in 15 minutes, then a 429), and a right password gives them back. `verify` also has its own limit per client address (`VERIFY`, 60 in 15 minutes) | Guessing a password with a valid link is guessing a password, so it uses the same budget as login. The address limit bounds the BCrypt work of requests that only guess links | A separate budget (a guesser would get both) |
| A verified email gets **no mail** from a sign-up | A stranger must not be able to fill someone's inbox through register or resend | A "someone tried to sign up with your address" mail (needs its own throttle, and a password reset does not exist yet) |
| `POST /api/auth/verify/resend` answers 200 for any email and has its own limit per address (`RESEND`, 60 in 15 minutes). It is capped by the mail cap above | The login page needs a way back when a mail is lost, and it must not leak either | No resend (a lost mail would lock the person out for good) |
| The link in the mail is `app.email-verification.frontend-url` (`APP_FRONTEND_URL`, default `http://localhost:4200`) plus `/verify#<token>`. The mail uses the shared layout with its own content block `verify.html`, and a plain text part | The backend does not know where the app is served. It is the first setting #18 must change | Take it from the request (a made-up `Host` header would poison the link) |
| Expired links are deleted daily (`EmailVerificationCleanupJob`, 03:30) | The table must not keep dead rows | Nothing (grows slowly) |

A login with the right password and an unverified email gives its attempts back to the per-email limit (found in the review), so a person who tries a few times before clicking the link is not blocked after verifying. The 403 text is the only thing that tells it from a CSRF 403, so the login page checks the start of it.

**Known limits, from the review and left as they are:**
- A stranger who registers an address five times in an hour makes it "capped": the owner's own sign-up changes nothing until the hour ends. The owner can wait, or use a link and password that fit. The stranger can repeat this every hour for an address that stays unverified. The cap is the price of not letting a stranger churn or flood an account, and password reset (not built) and the purge of old accounts would reduce it.
- A password guess with a valid link uses up the login budget of that email, so a person who mistypes five times has to wait 15 minutes, for login too.
- Register and resend do not take exactly the same time on every path: a new or waiting email writes to the database and a taken one does not. BCrypt (about 100 ms) is on every path, so the difference is a few milliseconds. It is not hidden, and a constant delay was left out.
- Nothing removes accounts that never verify, so a bot can fill `users` (60 sign-ups per address per 15 minutes) and hold emails until someone registers them again (they are replaced, within the mail cap).
- The invite code of `/join#<code>` is kept to the login page after sign-up, but the link in the email opens `/verify`, which sends the person to a bare login. They open the invite again.
- A dropped mail (full queue, SMTP down) is logged with its error class and the person is told nothing, so they ask for a new link after the one-minute gap.
- The mail cap is counted per row, and a row is deleted when its link is used or has expired for a day, so the count starts over then. That is fine: a used link means a verified account, which gets no mail.

**Found by SonarCloud on #126:** the V15 backfill `UPDATE users SET email_verified_at = created_at` had no `WHERE`, which the gate rates a BLOCKER. It now reads `WHERE email_verified_at IS NULL`, true for every row, so the result is the same. V15 was not merged, so it was edited and not followed by a V16. A test with only `expectOne` and no `expect` was the second BLOCKER and now checks the request body.

**Review:** `/code-review medium` ran on the first head of #126 (its report is a comment on the PR). The password on verify and the mail cap came after it, and the owner decided on 2026-12-28 not to run it again. They were checked by breaking each rule, by the tests, and in a browser.

Not covered: password reset and changing an email (out of scope in the issue); deleting accounts that are never verified (they keep their email until someone registers it again, which replaces them); a durable mail queue (a dropped or failed mail is logged, and the person asks for a new link); and a shared rate limit between instances (#116). After verifying, the person goes to the login page and has to log in: there is no automatic login, because the link can be opened on another device.

**Checked by** breaking each rule once. Skipping the verified check at login fails `login_withTheRightPasswordButAnUnverifiedEmail_isForbidden_andIssuesNothing` and `anUnverifiedAccount_cannotLogIn_with403ForTheRightPassword_and401ForAWrongOne`. Not deleting a used link fails `aLink_worksOnce`. Leaving a waiting registration alone fails `registeringAgainBeforeVerifying_lastRegistrationWins_andTheFirstLinkDies`. Removing the cooldown fails `resend_isTheSameForAnyEmail_waitsForTheCooldown_andReplacesTheOldLink`. Ignoring `expires_at` fails `anExpiredLink_anUnknownLink_andAUsedLink_giveTheSame404`. Not checking the password on verify fails `whenAStrangerRegistersSecond_theOwnerCannotVerifyWithTheirOwnPassword_andRegisteringAgainFixesIt` and `aWrongPassword_isTheSame404_andDoesNotUseUpTheLink`. Removing the limit on wrong passwords fails `wrongPasswordsOnALink_areLimitedPerAccount_likeLoginGuesses`. Removing the mail cap fails `atFiveMailsAnHour_aSignUpChangesNothing_notThePassword_notTheLink_andSendsNothing` and `resendIsCappedToo_evenAfterTheGap`. Replacing the password before the cap is checked fails the same first test. A replacement that respected the cooldown failed `registeringAgainBeforeVerifying_lastRegistrationWins_andTheFirstLinkDies`, and not giving the attempts back before the 403 fails `login_withTheRightPasswordButAnUnverifiedEmail_givesTheAttemptsBack`. The timing is not measured by a test (a timing test is flaky): `register_withAVerifiedEmail_changesNothing_sendsNothing_andStillHashesThePassword` checks that the BCrypt run is on every path, and the tests use a mail sender that records. The migration test (`EmailVerificationMigrationTest`) applies V15 on a database with users.

## The task list and history show only my work (BE 4.1, #128)

**What:** `GET /api/tasks` without `teamId` returns the user's personal tasks and the team tasks assigned to them. With `teamId` it is still the whole team (the board). `GET /api/tasks/history` returns finished tasks that are personal or assigned to the user, and takes `scope=all|personal|team` (any case, anything else is a 400). One new specification, `TaskSpecifications.myWork`, is combined with `visibleTo` by `and`. `visibleTo` and `findAccessibleTask` are unchanged, so a single task is still visible to every member.

| Decision | Reason |
|---|---|
| `myWork` narrows `visibleTo` and does not replace it | A member who left a team, or a deleted team, stays hidden through the one visibility rule |
| "Mine" means the current assignee | The `assignee_id` column already exists, and it needs no migration |
| `scope` is a string parsed by `HistoryScope.parse` | The API uses lower case (`team`), and Spring's enum binding is case-sensitive |
| No index added | Measured on 150,000 tasks (50,000 personal, 100,000 team, a user in 20 teams, 272 matching rows): the list is a parallel sequential scan, 10.8 ms for the first page, close to the 13.5 ms of "Team tasks and the board list". `idx_tasks_assignee_id` already exists, and the planner does not need it at this size |

**Tested by:** `TeamTasksTest` (list without and with `teamId`, history scopes, a user who left, `HistoryScope.parse`), `TaskControllerTest` (the `scope` parameter and a 400) and `MainFlowIntegrationTest`. I changed `myWork` to match every task: two `TeamTasksTest` tests failed. Not covered: a frontend change (FE 6.1, #129).

**Known limit:** a task finished by one member and then reassigned moves to the new assignee's history. The history keeps no record of who finished it. A task whose assignee left has no assignee, so it is in nobody's list until it is assigned.

## The task list shows personal tasks that are not done (BE 4.2, #135)

**What:** `GET /api/tasks` without `teamId` returns the user's personal tasks that are not `DONE`. A team task never shows there, even when it is assigned to the user. With `teamId` the list is unchanged (the board, done tasks included). `GET /api/tasks/history` is unchanged. `status=DONE` without `teamId` gives an empty page, not a 400.

| Decision | Reason |
|---|---|
| `isPersonal().and(notDone())` in `search`, and `myWork` stays for the history only | The owner decided it on 2026-12-29: the task page is for work still to do, the board is where a team works, and finished tasks are in the history. This replaces the list part of BE 4.1 (#128) |
| `status=DONE` is an empty page, not a 400 | The frontend still offers the Done filter until FE 6.2 (#136), and an old link must not fail |

**Tested by:** `TeamTasksTest`, `TaskSearchTest` and `MainFlowIntegrationTest`. Broken on purpose: without `notDone()`, 3 tests failed. With `myWork` in place of `isPersonal`, 2 tests failed. Full build: 435 tests. No index added: the list uses the `owner_id` index as before.

**Known limit:** until FE 6.2, the task page's Done filter shows nothing.

## Board cards: drag, step buttons, icons and delete (FE 8.6, #130)

**What we built.** A board card has the title and three icons at the top right (clock for the timeline, pencil for Edit, trash for Delete), the priority, due date and assignee, and `<` and `>` buttons at the bottom. The Move to choice and the Move button are gone. A card still moves by drag and drop. The trash shows to the task's owner and the team leader, and opens the same confirmation as the task page, reworded: "will leave the team board".

This replaces the keyboard decision of FE 8.3 (#105), which was a Move to choice.

| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Keyboard move | `<` and `>` buttons that move one column, with the full name in the label (`Move “Fix login” to In review`). At the end of the row a button is `disabled`, not hidden | A drag cannot be done from the keyboard, and one step is the likeliest move. A hidden button would shift the other one | The Move choice (the old way: it fired on every arrow key when closed). Hidden at the ends |
| Busy | A card that is moving has `aria-disabled` buttons, and a second press does nothing | `disabled` would drop keyboard focus mid-move (the same rule as FE 8.3) | `disabled` |
| Who sees the trash | The task's owner and the leader, from the team the page already loaded and the session | The API allows only those two and says 403 to others. Hiding it for a plain member saves a refusal, and the dialog still shows a 403 if the role was out of date | Show it to everyone |
| Delete dialog | The task page's `DeleteTask` with a `place` input ("the team board") | One dialog and one set of rules for a delete | A second dialog |
| Focus after delete | The team heading (`tabindex="-1"`) | The card and its trash button are gone, and the dialog gives focus back to a button that no longer exists | The first card |
| Icon controls | Keep their labels and test ids (`Edit: <title>`, `History: <title>`, `Delete: <title>`) | An icon alone has no name for a screen reader | Visible text |

**Considered and not built.** A Backlog column, and hiding old cards in the Done column. Both are in #130's out of scope and may come later.

**Known limits.** The role of the user is read from the team the board loaded, so a leader who was just replaced sees the trash until the next load and gets a 403 in the dialog. A long title wraps beside the icons: it is checked in a browser, not by a test (jsdom has no layout).

**How it is tested.** `team-board.spec.ts`: no Move choice or button, `>` and `<` send only the status, both disabled at the ends and named, one move at a time, the icons next to the title, the trash for the owner and the leader and not for a plain member, the confirmation, delete and reload, and a refused delete. Broken on purpose: the trash for everyone (1 test failed), the owner ignored (2 failed), `<` never disabled (1 failed), `<` moving forward (3 failed), the board wording (1 failed).

## Writing the team description (FE 8.8, #139)

**What we built.** The create form on `/teams` has an optional Description textarea (up to 500 characters). On the dashboard the leader has an Edit button that opens a dialog with the current text. Saving sends `PATCH /api/teams/{id}`, and the dashboard reloads the team and says "Description saved."

| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Blank on create | A blank description is left out of the request | The API treats it as none, and an omitted field is the clean way to say so | Send an empty string |
| Blank on edit | Always sent, trimmed. An empty one clears the description | `PATCH` with a missing field also clears it (BE 7.5), but sending it says what we mean | Send nothing when empty: it would look like "no change" |
| Length | Checked in the form at 500, and the server's field error lands on the field | The user sees the limit before the request, and a server 400 still has a place to go | Server only |
| Dialog | The shared `Modal`, with its own error line | The dialog covers the shell banner, so a 403 or a 5xx must show inside it (as the task dialogs do) | A page, or editing in place |
| Who sees Edit | Only the leader, from the role the team already carries | A member's save would be a 403 | Show it to everyone and let the server refuse |

**Known limits.** The name cannot be changed. The dialog starts from the description the page loaded, so a description changed by another leader meanwhile is overwritten without a warning (a team has one leader).

**How it is tested.** `team-list.spec.ts` (trimmed text sent, a blank one left out, the 500 limit, a server error on the field) and `team-dashboard.spec.ts` (Edit for the leader only, the saved body, clearing, the limit, a refused save keeps the dialog and the text, Cancel). Broken on purpose: Edit shown to members (1 test failed), no trim (2 failed), a blank description sent on create (2 failed), no length limit (3 failed). Review fix: the success message is cleared when the dialog opens again or the team changes (broken: the new test failed).

## The team dashboard (FE 8.7, #138)

**What we built.** `/teams/:teamId` is a dashboard and `/teams/:teamId/board` stays the board. A two-link switch (Dashboard, Board, with `aria-current`) is on both pages. The dashboard has a top card (name, role, description or "No description yet"), a donut of the four statuses with a legend, and a members card. The "Open" link on `/teams` goes to the dashboard. In the history, the team name in the details box links to the dashboard.

| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Counts | Four requests to `GET /api/tasks?teamId=&status=&size=1`, reading `totalElements` | The owner chose it: small data, no backend change | A `summary` endpoint: one query, but new backend work |
| Donut | Plain SVG, four circles of radius 15.915 (a circumference of 100), a legend with the numbers and the total in the middle | No chart library, and colour is never the only cue. An empty team shows an empty ring | A chart library: a dependency for one chart |
| Partial counts | The donut waits for all four. One failed count shows one error with a retry in that card | A ring with an arc missing would show wrong shares | Draw what loaded |
| Members | `GET /api/teams/{id}/members?size=100`, and a line when there are more | The API pages at 100. Member management is out of scope | Page through all |
| Not yours | The same "gone" page as the board for a 404 or 400 | A non-member must not learn whether a team exists | A redirect |
| History link | The team name links only when the team is in the user's own list | A team the user left has no dashboard for them (it would be a 404) | Always link |

**Known limits.** The counts and the members are asked for at the same time as the team, so for a team that is not yours there are six requests that all get a 404. A team with more than 100 members shows the first 100. The page was checked in a browser together with the other slices of the stack (see the PR).

**How it is tested.** `team-dashboard.spec.ts` (the cards, the counts, an empty ring, no donut while a count loads, a failed count and its retry, a failed member list, a team that is not yours, the switch) and the link in `task-history.spec.ts`. Broken on purpose: the arc maths (1 test failed), the donut drawn with a count missing (10 failed), a link for a team the user left (2 failed), no `aria-current` (1 failed). The count test for a missing count was added after the break was not caught at first.

## A team description (BE 7.5, #137)

**What we built.** `teams.description` (V16, `VARCHAR(500)`, nullable). `POST /api/teams` takes an optional `description`, every team response carries it (`null` when none), and `PATCH /api/teams/{id}` changes it. Only the leader may: a member gets 403 and a non-member 404. A blank or missing value clears it.

| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Column | Nullable, no default, no backfill | Old teams have no description, and NULL says so. The migration has no `UPDATE` | An empty string default: two ways to say "none" |
| Blank | Trimmed, and blank is stored as NULL (`cleaned`) | One meaning for "none" in the column and in the API | Keep what was sent |
| Endpoint | `PATCH /api/teams/{id}` with only `description` | The name is not editable (out of scope), so the body is one field. A later field can join it | `PUT /api/teams/{id}/description` |
| Locking | `TeamAccess.leaderForUpdate`, the same as hand-over and remove | A leader who just handed over must not change it from a stale read | No lock: a description is low risk, but the rule is one rule |
| Old app version | It can run on V16 | It never reads the column, and it is nullable | n/a |

**Known limits.** The name cannot be changed. A description is plain text, up to 500 characters (after the request is validated, before it is trimmed). No ADR file: the column is nullable and easy to drop, so it is not hard to undo.

**How it is tested.** `TeamServiceDatabaseTest` (set, clear, trim, blank as none, member 403, outsider 404, a leader who just handed over), `TeamControllerTest` (the body, the user from the login, over 500 is a 400), `TeamDescriptionMigrationTest` (a V15 database with a team upgrades, the team keeps its name, the new column is NULL, 501 characters are refused), and `OpenApiDocsTest` (the new endpoint is documented). Broken on purpose: `memberForUpdate` in place of `leaderForUpdate` (2 tests failed), no trim (1 failed), no `@Size` on the update (1 failed). Full build: 441 tests. `ReminderServiceTest.aRunSendsAtMostBatchSizeReminders` failed once in the first full run and passed alone and in the second full run: it looks timing dependent and is not part of this slice.

## Details and actions in popovers on the task rows (FE 6.2, #136)

**What we built.** A row on the task page and the history page has the title and two icon buttons. The info button opens a box with the status, priority, due date (and the finish time and team in the history). The pencil button opens a menu of the row's actions. The task page no longer shows done tasks or team tasks (BE 4.2), so its menu has Start, Done, Edit and Delete, and its Done filter is gone. In the history a personal row has Reopen and Delete, and a team row has no pencil.

| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Popover | One `RowPopover` in `shared/`: a button, a box that stays in the page and is `hidden` when closed, Escape and click outside close it, focus returns to the button | jsdom has no `popover` attribute or `showPopover()`, so the native API could not be tested. A hidden box is not reachable by keyboard or screen reader | The native `popover` attribute: untestable here. A library: a dependency for two icons |
| Hover | The details also open on hover, the menu does not | Hover helps with a mouse and never replaces the click. A menu opening under a passing pointer is annoying | Hover for both |
| Menu choice | Choosing an item closes the menu and moves focus to the pencil, before the action runs | A dialog (Edit, Delete) gives focus back to what had it when it opened. The item is hidden by then, so focus would be lost | Leave focus on the item |
| Overdue | A red dot on the info button, and the due date in red inside the box | The due date is hidden now, and an overdue task must not be missed | No cue |
| Team rows in the history | Info only, with the team name in the box. No Reopen, no Delete | A team task is changed on the board, with its timeline and its permissions. A reassigned task is no longer yours | Reopen for team rows (FE 6.1 had it) |
| Done filter | Removed from the task page. `?status=DONE` reads as no filter | The list has no done tasks (BE 4.2) | Keep it: it would always be empty |

**Known limits.** The team name in the history is not a link yet (FE 8.7). The closed boxes of every row stay in the page, which is a few small elements for each row of 20.

**How it is tested.** Vitest. New: `row-popover.spec.ts` (open, close, hover, Escape, outside click, menu item, dot), the rows and Done filter in `task-list.spec.ts`, and team rows and Delete in `task-history.spec.ts`. Broken on purpose: a menu on team rows (1 test failed), Escape without returning focus (1 failed), the Done filter kept (2 failed), hover turned off (1 failed). Review fix: a tap fires `mouseenter` before `click`, so a click closed a popover that hover had just opened. A click now pins or unpins it (broken: the new test failed).

## Finished team tasks in the history page (FE 6.1, #129)

**What we built.** The history page has chips All, Personal and Team. The choice is `?scope=` in the URL, and the API (BE 4.1) does the filtering. A team row has a badge with the team's name. Sort, paging, `TaskRow` and Reopen are unchanged.

| Topic | Choice | Why | Alternatives |
|---|---|---|---|
| Chips | Buttons with `aria-pressed`, in a `role="group"` | They change the URL, they are not tabs and not a form | A `<select>`: hides the choice. Tabs: need a panel for each |
| URL | `scope` is left out for All. A bad value reads as All | A clean list has a clean URL, and a hand-edited link never makes a 400 (as for `sort`) | Always write it |
| Page | A chip, like a sort, goes back to page 0 | The old page may not exist in the new list | Keep the page |
| Team name | A second `GET /api/teams?size=100`, only when a row on the page has a `teamId`. A team that is not in the answer shows "Team" | The task has only `teamId`, and the API was out of scope for this issue | Add `teamName` to `TaskResponse`: a backend change, and it is needed by the board too, so it may come later |
| Empty text | One text for each chip | "Nothing finished yet" is wrong for Team when personal tasks exist | One text |

**Known limits.** If the teams request fails, the badge reads "Team". A user in more than 100 teams sees "Team" on the rest. The team lookup is a second request. The chip is not a link, so it cannot be opened in a new tab.

**How it is tested.** Vitest with `HttpTestingController`. Broken on purpose: the page reset on a chip (the URL test failed), the badge shown on every row (the badge test failed), and `scope` left out of the request (18 tests failed, since every request is matched on its params). Review fixes: a failed teams request (broken: the list crashed) and a refetch of the teams on every page (broken: the test failed). Not run in a browser yet.

## Working agreements (2026-12-15)

Decisions made in conversation that no slice entry covers. The order of work is in `STATUS.md` ("Next step").

| Decision | Reason |
|---|---|
| Build order: CI 2.0, BE 3.2, the teams prerequisites (`@Version`, `lower(email)`), BE 7.0, all the frontend, the rest of the hardening, CD 1.0 last | The frontend is built once against the final API, teams change the access rules, and nothing is deployed before it is worth deploying |
| BE 2.1 (#13) is split into BE 2.2 to BE 2.7 (#58 to #63), and #13 stays as the tracker | One PR must be reviewable in under an hour, and only two of the items block teams |
| BE 7.0 (teams) gets a design session and an ADR before any issue is written. Draft split: teams and members, invite links, assignment with `task_history`, the shared board | Teams touch the data model and access rules, which are hard to undo |
| The frontend board is a kanban: status columns, drag to change status, cards sorted by priority or due date, no stored position | Moving a card is the existing `PATCH .../status`. A stored order needs a new field and a backend slice, and sorted order is enough to start |
| Issue titles are `<PREFIX> <N.x>: <Verb> <what>`. Each prefix has its own counter and never shares a number | Issues are found and ordered the same way, and BE 7.0 with FE 7.0 would read as one thing |
| Labels are layer, domain and type, plus `epic`. Titles of all 22 old issues were retrofitted, bodies only for the open ones | A closed issue is history, and rewriting it adds nothing |
| Code review is `low` by default, `medium` for security-sensitive work, skipped for docs, CI config, templates and skills when checks cover them. The report is posted as a PR comment | The project is for training, so the cost has to match the risk. The comment keeps the review with the PR |
| `backend`, `frontend` and `SonarCloud Code Analysis` are required checks. A PR opened before a check was required must merge `main` first | GitHub waits for a check that never ran on that branch (see `docs/issues-faced.md`) |
| `STATUS.md` is the only progress file, and `CLAUDE.md` holds only what stays true | Each session starts with no memory, so there must be one place to read the state |
| `docs/issue-backup/` stays on the owner's machine | It holds the old issue bodies, and the issues on GitHub are the source of truth |
| `./mvnw verify` is run locally once per slice and after review fixes, not left only to CI (2026-12-16) | It costs about 100 tokens a run (the output goes to a file and only the last lines are read) and a few minutes of time, and it gives the test count for the PR. CI stays the final gate |
| The slice order in `STATUS.md` is the owner's decision. It is never reordered, and a slice that looks blocked or misplaced is raised, not moved | The owner picked the order for reasons a new session cannot see |

## Working agreements (2026-12-21)

Decisions made in conversation that no slice entry covers.

| Decision | Reason |
|---|---|
| #42 (FE 1.0) is an overview, not a slice, and the first frontend slice is #44. Its checklist was brought up to date (labels `FE n.0`, #43 and #17 ticked, #50 unblocked) and the slice issues were corrected to match | It has no code of its own, and it is done when every frontend slice is closed |
| The backend stays packaged by feature, with no layer folders inside `task` and `team` | `TaskSpecifications`, `TaskSortPolicy`, `TeamAccess` and `TaskHistoryRecorder` are package-private on purpose, so only the services use them ("one access method, one visibility spec"). Layer folders would make about 20 members public |
| The frontend skills are `api-contract` (ours), `angular-developer` (Angular team) and `frontend-design` (`anthropics/skills`), pinned in `skills-lock.json`. `fe-angular-conventions` and a frontend testing skill were dropped, and `angular-new-app` was removed | The generic Angular advice is in the Angular team's skill, the project rules are in `CLAUDE.md`, and a skill that repeats them drifts (the first draft already differed from #42 in six places) |
| Where `angular-developer` differs from the project, the project wins | It is a default for a project with no decisions. The differences: types in one `api-types.ts`, no Bearer header, no `httpResource`, no route resolvers |
| Signal forms, with no Reactive Forms fallback. A model field is never `null` | Angular 22.3's `submit()` can return a server error per field. An empty `''` becomes a missing field in a `toRequest()` function, because `PUT` clears a missing field |
| No `httpResource` and no route resolvers. The list (FE 4.0) may use `rxResource` over `ApiClient`, to confirm with a small test | `httpResource` returns the raw envelope and an `HttpErrorResponse`. A failed resolver blocks the page, so it could not show its error state |
| `withComponentInputBinding()` is on | Route params and the list's query string become `input()`s, with no `ActivatedRoute` plumbing |

## Working agreements (2026-12-23)

Decisions made in conversation that no slice entry covers.

| Decision | Reason |
|---|---|
| The kanban board is for the teams feature only (FE 8.0, #50). Personal tasks stay the list built in FE 4.0 and FE 5.0. This narrows the board agreement of 2026-12-15 | The owner decided it. #50 is to be reworded for columns and drag when it is taken up |
| The team board has four columns: To do, In progress, In review and Done | The owner decided it. The backend needs a new task status first, and #50 now says so |
| #50 puts the invite code after `#` (`/join#<code>`), not in the path | The token must not reach server logs, and a browser does not send the part after `#` |
| In review is for team tasks only, and a personal task refuses it (#95) | The owner decided it. The board is a teams feature |
| #95 (BE 7.4) is built just before FE 8.0 (#50) | The owner decided it. The team board needs the status first |

## Working agreements (2026-12-29)

Decisions made in conversation after FE 6.1 was in review. They change the plan of BE 4.1 and FE 6.1 and add five slices (#135 to #139).

| Decision | Reason |
|---|---|
| The task page shows personal tasks that are not done. Team tasks are on the board only, and done tasks are in the history (#135) | The owner decided it. The page is for work still to do, and the board is where a team works |
| The history keeps finished personal and team tasks. A personal row has Reopen and Delete, a team row has no action (#136) | A team task's state is changed on the board, with its timeline and its permissions. A reassigned task is not yours any more. Delete of a team task is for its owner and the leader only |
| A row has a pencil menu for actions and an info icon for details, in place of side-by-side buttons and spans (#136) | The owner found the rows crowded. An overdue task keeps a red dot on the info icon, so it is not missed |
| A team has an optional description, and the leader changes it (#137, #139) | The dashboard has a card for it. The owner chose "can be empty" |
| The board gets a dashboard before it: `/teams/:id` is the dashboard and `/teams/:id/board` the board. The donut uses four requests with `size=1`, not a new endpoint (#138) | The owner chose the four requests: the volume is small and it needs no backend work |
| The new order is #135, #136, #137, #138, #139, then #130 and #18 | The owner approved it on 2026-12-29 |
