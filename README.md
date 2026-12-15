# Ingat-lah
*Ingat-lah* is Malay for **"please remember!"**

That is also what its creator needs to be told. The creator's brain has about **2 MB of memory** and rarely holds on to a task, so this app does the remembering. It started as a training project, and it was built mainly to rescue one forgetful person from their own to-do list.

It has since been forged with enough features to rescue anyone else with the same **2 MB problem**. You register, log in, and keep your own tasks: create, edit, complete, delete, filter, sort, and look back at everything you finished, so you can see you did do things. Teams are planned (#8), for the day two 2 MB brains need to share one list.

- `backend/` is a Spring Boot 4.2 API (Java 21, Maven, PostgreSQL 17, Flyway). It is finished through slice 6.
- `frontend/` is an Angular 22 scaffold. It has no features yet, so for now the app remembers things only through the API.

`STATUS.md` says where the work stands and what comes next, so nobody has to remember that either.

## What the API does today

- Register, log in, refresh and log out. The tokens live in HttpOnly cookies, with CSRF protection on every write.
- Create, read, update, complete and delete your own tasks. Nobody else can see them.
- List tasks with filters, sorting and paging, and list the ones you finished.
- Swagger UI at `/swagger-ui.html`, and a short guide for client developers in `docs/api.md`.

## Run it locally

You need Java 21 and Docker. Docker runs the database, and the tests start their own PostgreSQL through it.

1. Copy the settings and fill in the two secrets. `.env` is ignored by git, so never commit it.

   ```bash
   cp .env.example .env
   # edit .env: set DB_PASSWORD, and JWT_SECRET (openssl rand -base64 32)
   ```

2. Start PostgreSQL. It listens on `127.0.0.1:5432` only.

   ```bash
   docker compose up -d
   ```

3. Start the backend. It has no defaults for the two secrets, so load `.env` into the shell first.

   ```bash
   cd backend
   set -a && source ../.env && set +a
   ./mvnw spring-boot:run
   ```

4. Open http://localhost:8080/swagger-ui.html. Call `GET /api/auth/csrf`, then `POST /api/auth/register` and `POST /api/auth/login`, and every other endpoint works from the same page. The steps are in `docs/api.md`.

Flyway creates the tables when the app starts. The frontend is not needed for any of this.

### The frontend scaffold

```bash
cd frontend
npm ci
npm start        # http://localhost:4200, no calls to the API yet
npm test -- --watch=false
npm run format:check   # the Prettier check that CI runs
```

## Tests

```bash
cd backend
./mvnw verify                                  # compile, all tests, build the jar (what CI runs)
./mvnw test -Dtest=TaskServiceImplTest         # one class
```

Docker must be running. No setup beyond that: the tests start `postgres:17-alpine` and generate their own JWT key.

## Why these tools

The full tables, with the alternatives we looked at, are in `docs/decisions.md`.

| Choice | Why |
|---|---|
| Flyway, and Hibernate set to `validate` | Schema changes are versioned SQL that gets reviewed in a PR, and the app refuses to start if an entity and the schema drift apart |
| UUID v7 ids, made in Java | Time-ordered, so index inserts stay close to sequential. Safe to put in URLs, and known before the first save |
| A real PostgreSQL in tests (Testcontainers) | The same engine and migrations as production. An in-memory database would hide Postgres-specific bugs |
| The JWT in an HttpOnly cookie, with CSRF double-submit | JavaScript cannot read the token, so an XSS bug cannot steal it. Angular sends the CSRF header by itself |
| Opaque refresh tokens, stored hashed and rotated | A refresh token can be revoked, and a copy of the database does not reveal usable tokens |
| MapStruct with unmapped fields as errors | A new field that nobody maps fails the build instead of arriving as `null` |
| Springdoc plus a small `@ApiData` annotation | Every response is wrapped in one envelope, so Swagger cannot see the type of `data` without help |
| Dependabot, not OWASP Dependency-Check | It is part of GitHub, uses no CI time, gives fewer false alarms, and the fix arrives as a PR |

## Where things are

| Path | What is in it |
|---|---|
| `backend/` | The API. Packages by feature: `auth`, `task`, `user`, `health`, `security`, `common` |
| `frontend/` | The Angular scaffold |
| `docs/` | The decisions log, ADRs, the API guide and the list of problems we hit. `docs/README.md` is the index |
| `.github/` | CI, the dependency graph job and Dependabot |
| `.claude/skills/` | Project skills for Claude Code: git workflow, finishing a slice, database migrations, GitHub issues |
| `STATUS.md` | The current state, decisions with reasons, dead ends and the next step |
| `CLAUDE.md` | The conventions and architecture notes that Claude Code reads at the start of a session |

## How changes are made

- One GitHub issue per slice of work, built on a branch named `type/short-name` (for example `feat/task-history`). Commits look like `feat(task): add the finished task list`.
- Every change goes through a pull request, and `main` is protected. The PR needs three passing checks: `backend` (the full build and tests), `frontend` (build and tests) and `SonarCloud Code Analysis`. It is squash-merged.
- Each slice adds an entry to `docs/decisions.md`: what was built, why, and what else was considered.
- A code review runs on each PR before it is merged, and its report is posted on the PR.
- Dependabot opens weekly update PRs for Maven, npm and GitHub Actions. The frontend ones are checked by the `frontend` job (formatting, build and tests).
