# Status

Last updated: 2026-12-15 (`main` at `c9fc001`). Updated at the end of each slice, before its PR (see the `git-workflow` skill).
Details live in the linked issues and in `docs/decisions.md`. This file only says where things stand.

## Current state

**Backend: slices 1 to 6, the credentials split (#26), the status endpoint (#43) and optimistic locking (#58) and case-insensitive email uniqueness (#59) and teams, members, invite links and team tasks (BE 7.0 to 7.2, #8, #71, #72) are merged**. The team task timeline (BE 7.3, #73) is built on `feat/team-timeline` and waits for review (309 tests pass locally).
- Foundation (#1)
- Auth: register, login, cookie JWT, CSRF, refresh tokens (#2)
- Personal task CRUD (#3)
- Task search: filter, sort, paginate (#4)
- Task history: the finished-task list (#5)
- Tests and API docs: the main-flow test, health and repository tests, Swagger with cookie login, and `docs/api.md` (#6)
- Optimistic locking: `version` on tasks, and `PUT` needs it back, a stale one is a 409 (#58)
- Teams and members: create, list, leave, remove, hand over, delete (BE 7.0, #8)
- Team invite links: make, revoke, join with a token (BE 7.1, #71)
- Team tasks: a task on a team board, assignment, the `teamId` filter, unassign on leave (BE 7.2, #72)
- Team task timeline: `task_history` rows for every change, and the durations (BE 7.3, #73, in review)

| Endpoint | Notes |
|---|---|
| `GET /api/health` | 200, or 503 when the database is down |
| `GET /api/auth/csrf`, `POST /api/auth/register`, `login`, `refresh`, `logout` | Public, CSRF-protected |
| `GET /api/users/me` | The logged-in user |
| `GET/POST /api/tasks`, `GET/PUT/DELETE /api/tasks/{id}`, `PATCH /api/tasks/{id}/complete`, `PATCH /api/tasks/{id}/status` | A personal task: owner only. A team task: every member, and only its owner or the leader can delete it. Soft delete |
| `PUT /api/tasks/{id}/assignee` | Assign a team task to a member |
| `GET /api/tasks/{id}/history` | The timeline of a team task, for every member. In review (BE 7.3) |
| `GET /api/tasks/history` | The user's `DONE` tasks, last finished first |
| `/api/teams` (8 endpoints, see `docs/api.md`) | Members only, leader-only actions, soft delete |
| `POST/DELETE /api/teams/{id}/invite`, `POST /api/teams/join` | Invite link: the leader makes and revokes it, anyone logged in joins with the token |

**Migrations:** V1 to V8 on `main`, V9 (`teams`, `team_members`) on `main`, V10 (`team_invites`) on `main`, V11 (`tasks.team_id`, nullable assignee, `idx_tasks_team_id`) on `main`, V12 (`task_history`) in review (users, tasks, refresh tokens, soft delete, refresh-token parent, `user_credentials`, drop three unused task indexes, `tasks.version`, unique `lower(email)`).

**Not built yet:**
- Teams (#8, #71 to #73)

**CI:** `backend`, `frontend` and `SonarCloud Code Analysis` are required checks on `main`. Dependabot alerts, security updates and version updates are on.
GitHub's dependency graph holds the full resolved Maven tree.

**Frontend:** the Angular 22 scaffold only, and a plan.
- 2 tests. The `frontend` CI job (CI 2.0, #17, required since 2026-12-15) runs `npm ci`, a Prettier check, the build and the tests. No API calls and no dev-server proxy to `/api`
- The plan is the overview #42, with slices F1 to F5 (#44 to #48), an optional polish slice (#49) and the teams screens (#50, blocked by #8 to #73). The backend needs one small endpoint first (#43)

**Deployment:** none. CD to DigitalOcean Kubernetes, reached with `kubectl port-forward`, is planned (#18).

**Skills** (`.claude/skills/`): `git-workflow`, `finish-slice` (with `review-report.md`, the format of the review comment on a PR), `db-migration` and `github-issues` (the issue standard).

**Open PRs:** #23 (Dependabot, frontend minor and patch updates). It needs a rebase (`@dependabot rebase`) so the required `frontend` check runs on it.

**In progress:** BE 7.3 (#73), the team task timeline, branch `feat/team-timeline`. The PR is open for review. After it merges, the backend for teams is done and the next task is #42 (FE 1.0). The design is ADR-0003, and #8 is split into BE 7.0 to BE 7.3 (#8, #71 to #73). BE 2.3 (#59) is merged and CI on `main` passes.

**Hardening backlog:** #13 is the tracker, split into BE 2.2 to BE 2.7 (#58 to #63).

## Decisions, with reasons

Full tables are in `docs/decisions.md`.

| Decision | Reason |
|---|---|
| JWT in an HttpOnly cookie, CSRF double-submit, no Bearer header | JavaScript can't read the token, so XSS can't steal it. Angular sends `X-XSRF-TOKEN` by itself |
| Opaque refresh tokens: hashed, rotated, reuse revokes the login, 10 s grace | Revoking a token needs a server-side record anyway. The grace window keeps two tabs from logging the user out |
| Personal tasks first: owner only | The core model, access check and soft delete are settled before teams add membership |
| 404 instead of 403 | A 403 would confirm that a task id exists |
| Soft delete (`deleted_at`) | A mistaken delete can be undone |
| One access method and one visibility spec | Teams change two places, not every endpoint |
| History is the list of `DONE` tasks. The `task_history` table is for team tasks only (ADR-0002) | Personal history is something to look at, not an audit log. Team leaders need the change record to see how their team performs |
| Malaysia time for the response `timestamp` only. Data and the database stay UTC | Users are in Malaysia. An instant with a `Z` stays unambiguous |
| Sort whitelist, own `PageResponse`, offset paging | No sorting by internal fields, a stable JSON contract, page numbers for the UI |
| Swagger shows the real response through `@ApiData` and one customizer, and tests read `/v3/api-docs` | Every endpoint returns one envelope with `data` as `Object`, so Swagger cannot see the type. A test fails for an undocumented endpoint or a public endpoint that lost its opt-out |
| Task queries use only the `owner_id` index; the `status`, `priority` and `deleted_at` indexes are dropped (V6) | Measured on 170,000 tasks: none of them is used for filtering or sorting, and one made a priority filter about 4 times slower |
| CI runs `verify`, with no path filters and a pinned runner | `verify` also builds the jar that will be deployed. A skipped required check would block PRs, and `ubuntu-latest` changes without a commit |
| Dependabot, not OWASP Dependency-Check | Built into GitHub, uses no CI time, fewer false alarms, and the fix arrives as a PR |
| Graph submission in its own workflow, with its own cache | It needs write access, and a Maven Central hiccup there no longer turns CI red |
| Frontend (#42): signal forms, hand-written API types, create and edit in a dialog over the list, playful tone for empty states and successes | Signals and zoneless match the scaffold, and eight types do not need a generator. A route-based dialog keeps the URL shareable with no component library. Errors and validation stay plain so nobody has to guess |
| Issues follow one standard: titles like `BE 2.1: Add ...` (a prefix for the layer, a counter for each prefix, a decimal for follow-ups), labels for layer, domain and type, and fixed body headings. Forms in `.github/ISSUE_TEMPLATE/`, rules in the `github-issues` skill | Issues are found, ordered and reviewed the same way, and a body is a contract written before the code. All 22 existing issues were retrofitted (closed ones: title and labels only) |
| Frontend CI (#17): Node 24 from `frontend/.nvmrc`, `prettier --check` as the lint check, npm's blocked install scripts stay blocked | One pinned Node for developers and CI. ESLint can wait until there is real code to lint. The build, tests and dev server work without the four install scripts, and approving them would run a native build step |
| Squash-only merges into a protected `main` (ADR-0001) | Linear history, and a PR can't merge without passing checks |

## Dead ends (don't retry)

The full list of problems we hit, with causes and fixes, is in `docs/issues-faced.md`.

**Tests**
- **`csrf()` from spring-security-test in tests that check cookies:** it leaks into later tests in the same context.
- **A logout-race test that starts two threads at once:** it passed without the fix. Hold a transaction open instead.

**CI and the dependency graph**
- **One Maven cache shared by `backend` and the graph job:** `depgraph-maven-plugin` was never cached.
- **Retrying a Maven Central 429 on the same runner:** on 2026-12-14 all three attempts on `main` got 429, and a re-run
  on a fresh runner passed at once. `docs/decisions.md` ("Making the graph job dependable") now says so.
- **Two jobs with different contents under one cache key:** the first job to finish saves the entry, and an entry is never
  overwritten while its key is unchanged. On 2026-12-13 the graph job (7 MB) beat `backend` (111 MB) to it, so every PR then
  downloaded the world from Maven Central and got 429s. Fixed on 2026-12-14 by deleting the entry and running CI on `main`.
- **`actions/dependency-review-action@v5`:** no floating `v5` tag exists. Pin `v5.0.1`.
- **Starting a new workflow by hand from a branch:** it fails with a 404 until the file is on `main`. Test it on a scratch
  branch with a push trigger.

**Frontend and GitHub**
- **TypeScript 7 with Angular 22:** the compiler accepts `>=6.0 <6.1` only. Dependabot now ignores TypeScript minor and
  major updates.
- **A PR opened before a check became required:** it stays `BLOCKED` until `main` is merged into it. See `docs/issues-faced.md`.
- **Pushing after a merge:** check the PR state in the same command as the push (`finish-slice` has the line).
- **Reading `mergeable: UNKNOWN` on a PR as "still computing":** it can mean the PR is already merged. Check `state`.

## Open questions

- **Required checks:** should `dependency-review` become one? The owner decides.
- **CodeQL:** not decided.
- **Teams (#8):** designed in ADR-0003 and split into four issues. The time zone (Malaysia), the deleted-task timeline (404) and moving a personal task into a team (not allowed yet) are settled there too.

## Remaining slices (in build order)

The owner approved this order on 2026-12-15. The first open line is the next task. BE 2.1 (#13) is the tracker for 2.2 to 2.7, not a slice.

1. #58 BE 2.2: Add optimistic locking to tasks (DONE, #66)
2. #59 BE 2.3: Make email uniqueness case-insensitive (DONE, #68)
3. #8 BE 7.0: Add teams and members (DONE, #75)
   - #71 BE 7.1: Add team invite links (DONE, #76)
   - #72 BE 7.2: Add team tasks, assignment and the board list (DONE, #77)
   - #73 BE 7.3: Add the team task timeline (IN REVIEW)
4. #42 FE 1.0: Add the Angular app for the personal task flow (OPEN, overview)
5. #44 FE 2.0: Add app shell and API client (OPEN)
6. #45 FE 3.0: Add register, login and logout pages (OPEN)
7. #46 FE 4.0: Add the task list with filters, sort and paging (OPEN)
8. #47 FE 5.0: Add create, edit, status and delete for tasks (OPEN)
9. #48 FE 6.0: Add the history page (OPEN)
10. #49 FE 7.0: Add responsive polish and end-to-end tests (OPEN)
11. #50 FE 8.0: Add the teams screens (OPEN, blocked by #8 to #73)
12. #60 BE 2.4: Add rate limiting to login and register (OPEN)
13. #62 BE 2.6: Reduce logging noise from the service aspect (OPEN)
14. #63 BE 2.7: Fix small validation, soft-delete and clock issues (OPEN)
15. #18 CD 1.0: Add deployment to DigitalOcean (OPEN, last)

Not placed: #61 BE 2.5: Reject tokens of users that no longer exist (OPEN). It goes with whichever slice first deletes users.
Not settled by the owner: the order inside the frontend block (it follows the issue numbers), and the order of lines 12 to 14.

Notes:
- **BE 7.x split:** the session moved the board list into BE 7.2, because unassigning a leaver's tasks needs `tasks.team_id`, and made
  `task_history` its own slice (BE 7.3). Line 3 above stands for four issues taken in order, so the order of the list is unchanged.
- **The board** is a kanban like Jira: cards in status columns, dragged to change status, sorted by priority or due date
  (no stored order inside a column). Assigning a card is FE 8.0 and needs teams. FE 4.0 and FE 5.0 are reworded for the board
  when they are taken up.
