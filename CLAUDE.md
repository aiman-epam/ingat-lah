# Ingat-lah

A task management app, built as a training project. Personal tasks today, teams later (#8).

- `backend/`: Spring Boot 4.2 API (Java 21, Maven, PostgreSQL 17, Flyway). Package `com.aiman.ingat_lah`
- `frontend/`: Angular 22 scaffold (Tailwind, Vitest). No features and no API calls yet
- `docs/decisions.md`: one entry per slice (what, why, alternatives). `docs/decisions/`: ADRs
- `STATUS.md`: where the work stands and what comes next. Read it before starting

## Current status

@STATUS.md

## Commands

Local database, from the repo root. Copy `.env.example` to `.env` first (`.env` is gitignored, never commit it).

    docker compose up -d                           # PostgreSQL 17 on 127.0.0.1:5432

Backend, in `backend/`. `DB_PASSWORD` and `JWT_SECRET` have no defaults, so load `.env` into the shell first.

    set -a && source ../.env && set +a
    ./mvnw spring-boot:run                         # http://localhost:8080, Swagger UI at /swagger-ui.html
    ./mvnw verify                                  # what CI runs: compile, all tests, jar
    ./mvnw test -Dtest=TaskServiceImplTest         # one class
    ./mvnw test -Dtest='TaskServiceImplTest#name'  # one method

Tests need Docker and nothing else: Testcontainers starts `postgres:17-alpine`, and the JWT key is generated per run.

Frontend, in `frontend/`:

    npm ci
    npm start                                      # ng serve, http://localhost:4200 (no /api proxy yet)
    npm run build
    npm test -- --watch=false                      # Vitest through ng test

## Backend architecture

Packages by feature: `auth` (and `auth/refresh`), `task`, `user`, `health`, `security`, `common`.
Every feature is Controller → Service interface → `*ServiceImpl` → Spring Data JPA repository, with MapStruct mappers.

**Response contract.** Every endpoint returns `ResponseEntity<ResponseUtil>`: `{result, msg, timestamp, data}`.
- The HTTP status is the only status code. Set it on the `ResponseEntity` (201 for create).
- `timestamp` is Malaysia time, `yyyy-MM-dd HH:mm:ss`. Data fields such as `createdAt` stay UTC ISO-8601 instants.
- Pages go in `data` as `PageResponse` (`content, page, size, totalElements, totalPages`), never Spring's `Page`.
- Every endpoint method has `@Operation(summary)` and `@ApiData(type)`, which says what `data` holds, and a public one also has
  `@SecurityRequirements`. Give each DTO field a `@Schema(example)`. `OpenApiDocsTest` fails if any of this is missing.

**Errors.** Only `common/exception/GlobalExceptionHandler` turns exceptions into responses.
- Throw `ResourceNotFoundException` (404), `BadRequestException` (400), `UnauthorizedException` (401),
  `ForbiddenException` (403) or `ConflictException` (409). Do not build error responses in controllers.
- Validation and type errors return field → message in `data`. A 500 never shows the exception message.
- 401 and 403 from the filter chain go through `RestAuthenticationEntryPoint` and `RestAccessDeniedHandler`,
  in the same shape.

**Auth.**
- **Access token:** a 15-minute JWT in the HttpOnly cookie `access_token` (`Path=/api`). Bearer headers are not accepted.
- **Refresh token:** an opaque 7-day token in the `refresh_token` cookie (`Path=/api/auth`). Only its SHA-256 hash is
  stored. It is rotated on every refresh, and reusing a rotated one revokes the whole login (the family).
- **CSRF:** double-submit. The `XSRF-TOKEN` cookie is echoed in the `X-XSRF-TOKEN` header on every
  POST/PUT/PATCH/DELETE, login and register included.
- **Current user:** comes from `@AuthenticationPrincipal AuthUser`, never from the request body.
- **Password hash:** lives in `user_credentials`, not on `User`. Only login (`AuthUserDetailsService`) reads it and
  register writes it. `PasswordHashAccessTest` fails if any other query touches it.

**Tasks (personal mode).**
- Only the owner can see or change a task. The assignee is always the owner.
- Single-task access goes only through `TaskServiceImpl.findAccessibleTask`.
- List visibility goes only through `TaskSpecifications.visibleTo`. Teams (#8) change these two places and nothing
  else, so no other code may compare `owner` with the user.
- Not yours, not found and deleted all return the same 404. Never 403 for a task.
- Soft delete uses `deleted_at`. `@SQLRestriction` hides deleted rows from every query.
- Status and `completedAt` change only through `Task.changeStatus`.
- `Task` is `@DynamicUpdate` on purpose. Without it, a stale edit writes `deleted_at = NULL` and undeletes the task.

**Lists.** Filters are `Specification`s combined with `and`, paging uses `Pageable` (page from 0, size capped at 100).
- Sorting goes through a whitelist (`TaskSortPolicy`): unknown fields are a 400.
- Enum sorts use rank columns. The id is always the last sort key, so pages stay stable.

**Logging.** `ServiceLoggingAspect` logs every public method of a `@Service` bean with its duration in ms, never the
arguments. Per-request security plumbing is `@Component`, not `@Service`, so it is not logged.

## Conventions

Code
- Entities extend `BaseEntity`: a UUID v7 id generated in Java (uuid-creator), id-based `equals`/`hashCode`,
  and `Persistable` so `save()` does one INSERT. The one exception is `UserCredential`, whose id is the user's id.
- Lombok: `@Getter`, `@Setter`, `@RequiredArgsConstructor`, `@Slf4j`. Never `@Data` or `@EqualsAndHashCode` on entities.
- DTOs are records with Jakarta Validation, taken with `@Valid @RequestBody`. `Optional` only as a return type.
- MapStruct runs with `unmappedTargetPolicy=ERROR`: a new field must be mapped or explicitly ignored.
- Secrets come only from environment variables, with no defaults in `application.yaml`. Never log a password or token.
  Records that hold one override `toString()`.

Database
- Change the schema only with Flyway: `backend/src/main/resources/db/migration/V<n>__<description>.sql`.
  `ddl-auto=validate` checks the entities against it at startup.
- Never edit a merged migration. Add the next version.
- Column types: `TIMESTAMPTZ` with `Instant`. Enums are `VARCHAR` plus a `CHECK`, with `@Enumerated(STRING)`.
  Constraints and indexes are named `uk_`, `fk_`, `ck_` and `idx_`.
- Add an index only when a query plan shows it is needed.

Tests
- Services: unit tests with Mockito and the real MapStruct mapper.
- Controllers: `@WebMvcTest` with `@Import(WebMvcSecurityTestConfig.class)`, so the real security chain runs.
- Persistence, locking and concurrency: a real PostgreSQL through `TestcontainersConfiguration`.
  Never H2, and never a mocked repository for these.
- Spring Boot 4 moved the test annotations: `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`,
  `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`.
- In cookie tests, never use `csrf()` from spring-security-test (it leaks into later tests): send a real `XSRF-TOKEN` cookie and header.
- No tests for plain getters or mappers.

Process
- Work in slices, one GitHub issue per slice, written with the `github-issues` skill. Finish one slice, then stop for review.
- Each slice adds an entry to `docs/decisions.md` with what was built, why, and the alternatives considered.
- A decision that spans slices or is hard to undo (data model, security, branch policy) also gets an ADR in
  `docs/decisions/`. Everything else stays in `decisions.md`.
- Every bug fix comes with a test that fails without it. Check by breaking the fix on purpose and watching it fail.
- Docs and PR text: short, plain sentences, no marketing tone. Say what is not covered.
- Before the owner merges a PR that changes code, tests or behaviour, run an independent `/code-review` and fix the findings
  or record why not. Default `low`; `medium` for auth and tokens, concurrency, data-moving migrations and security. Skip it
  for docs, CI config, templates and skills when checks cover them, unless a CI change touches permissions, secrets or actions.
- GitHub settings (rulesets, repo options, branch settings) are changed by the owner by hand. Propose the change
  and the exact steps. Never apply it through the API.
- If something is unclear, ask before guessing. At the end, list what was built and the decisions to review.
- Git: follow the `git-workflow` skill (`.claude/skills/git-workflow/SKILL.md`). It covers branch names, the commit
  format, the PR template and updating `STATUS.md` before a PR. Never merge to `main` and never force-push.
  The owner squash-merges.

## CI and GitHub

- `.github/workflows/ci.yml` has two jobs:
  - `backend` runs `./mvnw -B -ntp verify`
  - `dependency-review` runs on pull requests only
- `.github/workflows/dependency-graph.yml` sends the resolved Maven tree to GitHub's dependency graph. It runs on
  pushes to `main`, weekly and by hand.
- `.github/dependabot.yml`: Maven, npm and Actions, weekly on Monday 07:00 Malaysia time.
- The `protect-main` ruleset requires `backend` and `SonarCloud Code Analysis`. A required check matches the job
  name, so never rename the `backend` job.
- No path filters: a skipped required check never reports, so the PR could not merge. The runner is pinned to `ubuntu-24.04`.
- Actions: GitHub's own actions stay on major tags. Any other publisher's action is pinned to a full commit hash,
  or SonarCloud rule S7637 fails the PR.
- A workflow can't be started by hand until it is on `main`. The frontend has no CI yet (#17), so a green check on a
  frontend PR means nothing: don't merge frontend Dependabot PRs.

## Gotchas

- **Jackson 3:** Spring Boot 4 uses `tools.jackson.*`, so JJWT uses `jjwt-gson`. `jjwt-jackson` would pull in Jackson 2.
- **Security filters:** they are created with `new` inside `SecurityConfig`. A `Filter` bean would run twice.
- **`SameSite` in tests:** `MockMvc` does not render it on cookies. Check `SameSite` against the running Tomcat.
