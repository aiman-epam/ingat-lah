# Ingat-lah

A task management app, built as a training project. Personal tasks and teams (teams are built in #8 and #71 to #73).

**Stack:** Spring Boot 4.2 on Java 21 (Maven, Spring Data JPA, Spring Security, Flyway, MapStruct, Lombok, springdoc) with
PostgreSQL 17. Angular 22 (standalone, signals, no zone.js) with Tailwind 4, Vitest and Prettier. CI is GitHub Actions,
SonarCloud and Dependabot.

**Layout:**
- `backend/`: the API. Package `com.aiman.ingat_lah`
- `frontend/`: the Angular app. The shell and the API client are built, and there are no pages yet
- `docs/`: `README.md` is the index. `decisions.md` has one entry per slice (what, why, alternatives), `decisions/` the ADRs,
  `api.md` the API guide, `issues-faced.md` the problems we hit
- `.claude/skills/`: `git-workflow`, `finish-slice`, `db-migration`, `github-issues`, and for the frontend `api-contract`
  (ours), `angular-developer` (Angular team) and `frontend-design`
- `STATUS.md`: the only progress file (done, in progress, next, open questions). Do not create another

## Start here

1. Read `STATUS.md` (below). It says what is done, what is in progress and what comes next.
2. Read the GitHub issue for your task before anything else: `gh issue view <n>`. It is the contract: Goal, Scope, Done when.
   If there is no issue, write one first with the `github-issues` skill.
3. Why is it built this way? `docs/decisions.md`. Did this break before? `docs/issues-faced.md`.

## Current status

@STATUS.md

## Commands

Local database, from the repo root. Copy `.env.example` to `.env` first (`.env` is gitignored, never commit it).

    docker compose up -d                           # PostgreSQL 17 on 127.0.0.1:5432
    docker compose up -d --build                   # the whole app: app on :4200, API and Swagger on :8080
    docker compose up -d postgres                  # the database only, for `./mvnw spring-boot:run` and `ng serve`

Backend, in `backend/`. `DB_PASSWORD` and `JWT_SECRET` have no defaults, so load `.env` into the shell first.

    set -a && source ../.env && set +a
    ./mvnw spring-boot:run                         # http://localhost:8080, Swagger UI at /swagger-ui.html
    ./mvnw verify                                  # what CI runs: compile, all tests, jar
    ./mvnw test -Dtest=TaskServiceImplTest         # one class
    ./mvnw test -Dtest='TaskServiceImplTest#name'  # one method

Tests need Docker and nothing else: Testcontainers starts `postgres:17-alpine`, and the JWT key is generated per run.

Frontend, in `frontend/`:

    npm ci
    npm start                                      # ng serve, http://localhost:4200, /api goes to localhost:8080
    npm run build
    npm test -- --watch=false                      # Vitest through ng test
    npm run format:check                           # the Prettier check CI runs (`npm run format` fixes)

## Backend architecture

Packages by feature: `auth` (and `auth/refresh`), `task`, `team`, `user`, `health`, `security`, `common`.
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
- **Password hash:** lives in `user_credentials`, not on `User`. Only login (`AuthUserDetailsService`) and
  verifying an email (`EmailVerificationServiceImpl.verify`) read it, and register writes it. `PasswordHashAccessTest` fails if any other query touches it.

**Tasks and teams.**
- A personal task (no `team_id`) is for its owner only. A team task is for every current member of its team, and a
  deleted team hides its tasks. A team task's assignee is a member, or empty after the assignee left.
- Single-task access goes only through `TaskServiceImpl.findAccessibleTask`, and list visibility only through
  `TaskSpecifications.visibleTo`. The first calls the second, so no other code may compare `owner` with the user.
- Team access goes only through `TeamAccess` (`TeamMemberRepository.findMembership`). Changes to a team's members lock the
  team row first (`TeamAccess.memberForUpdate`).
- Not yours, not found and deleted all return the same 404. A 403 is only for something the user can already see: a
  member who may not delete a team task, or manage a team.
- Soft delete uses `deleted_at`. `@SQLRestriction` hides deleted rows from every query.
- Status and `completedAt` change only through `Task.changeStatus`.
- `Task` is `@DynamicUpdate` on purpose. Without it, a stale edit writes `deleted_at = NULL` and undeletes the task.

**Lists.** Filters are `Specification`s combined with `and`, paging uses `Pageable` (page from 0, size capped at 100).
- Sorting goes through a whitelist (`TaskSortPolicy`): unknown fields are a 400.
- Enum sorts use rank columns. The id is always the last sort key, so pages stay stable.

**Logging.** `ServiceLoggingAspect` logs every public method of a `@Service` bean with its duration in ms, never the
arguments. Per-request security plumbing is `@Component`, not `@Service`, so it is not logged.

## Frontend

`frontend/src/app`: `core/` (API client, session, layout), `features/<name>/` (lazy routes and pages), `shared/` (small parts, only once used twice).
- **API:** only `ApiClient` sees the `{result, msg, timestamp, data}` envelope. It gives back `data`, or an `ApiError {status, message, fieldErrors}`.
  The types are all in `core/api/api-types.ts`. The rules are in the `api-contract` skill.
- **Auth:** cookies and CSRF only, no Bearer header. A 401 refreshes once (shared by parallel calls), then retries once.
  Start-up asks `/api/auth/csrf`, then `/api/users/me`.
- **Style:** no role suffix in names (`task-list.ts` / `TaskList`), `@Service()`, signals, `inject()`, signal forms, OnPush is the default.
  No `httpResource` and no route resolvers. Where the `angular-developer` skill differs, these decisions win.
- **Tests:** Vitest, `HttpTestingController`, act, wait (`await fixture.whenStable()`), assert. Break each new rule once to see its test fail.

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
- The slice order in `STATUS.md` is a decision made by the owner. Never reorder it. If a slice looks blocked or wrongly placed,
  say so and ask.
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

- `.github/workflows/ci.yml` has three jobs:
  - `backend` runs `./mvnw -B -ntp verify`
  - `frontend` runs `npm ci`, a Prettier check, the build and the tests (Node from `frontend/.nvmrc`)
  - `dependency-review` runs on pull requests only
- `.github/workflows/dependency-graph.yml` sends the resolved Maven tree to GitHub's dependency graph. It runs on
  pushes to `main`, weekly and by hand.
- `.github/dependabot.yml`: Maven, npm and Actions, weekly on Monday 07:00 Malaysia time.
- The `protect-main` ruleset requires `backend`, `frontend` and `SonarCloud Code Analysis`. A required check matches the job
  name, so never rename these jobs. A PR opened before a check became required stays BLOCKED until `main` is merged into it.
- No path filters: a skipped required check never reports, so the PR could not merge. The runner is pinned to `ubuntu-24.04`.
- Actions: GitHub's own actions stay on major tags. Any other publisher's action is pinned to a full commit hash,
  or SonarCloud rule S7637 fails the PR.
- A workflow can't be started by hand until it is on `main`.

## Gotchas

- **Jackson 3:** Spring Boot 4 uses `tools.jackson.*`, so JJWT uses `jjwt-gson`. `jjwt-jackson` would pull in Jackson 2.
- **Security filters:** they are created with `new` inside `SecurityConfig`. A `Filter` bean would run twice.
- **`SameSite` in tests:** `MockMvc` does not render it on cookies. Check `SameSite` against the running Tomcat.
- **Worktrees:** work in `git worktree add -b <type>/<name> ../ingat-lah-wt/<name> origin/main`, and remove the worktree and
  the local branch after the merge. Before every push to a PR's branch, check in the same command that the PR is still OPEN
  (`finish-slice` has the line). Pushing to a merged PR's branch recreates it.
- **Pushing:** the SSH key is not available in this shell. The HTTPS push command is in `finish-slice`.
- **Shell:** stop a process by its port (`ss -ltnp | grep :PORT`), not `pkill -f`: the pattern also matches the shell that
  runs it. In zsh, never name a variable `path`. The harness blocks `sleep` polling: use `gh pr checks <n> --watch`.
- **The owner's database:** the container `ingat-lah-postgres` on port 5432 is theirs. Never run `docker compose config`: it
  prints the real password from the shell environment. To run the app, start a throwaway container on another port
  (`docker run -d --name tmp-db -p 127.0.0.1:55432:5432 -e POSTGRES_PASSWORD=x -e POSTGRES_DB=t postgres:17-alpine`), set
  `DB_*`, `JWT_SECRET` (`openssl rand -base64 32`) and `SERVER_PORT` for that run, and remove the container afterwards.
- **Checks from the shell:** the SonarCloud gate is at
  `https://sonarcloud.io/api/qualitygates/project_status?projectKey=aiman-epam_ingat-lah&pullRequest=<n>`.
  Lint workflows with `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:latest`.
- **PR numbers:** `STATUS.md` names a PR before it exists. Check the real number after `gh pr create`.
- **Local only:** `docs/issue-backup/` (the issue bodies from before the retrofit) is ignored through `.git/info/exclude`.
