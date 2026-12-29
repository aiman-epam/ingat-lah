# Status

Last updated: 2026-12-29 (`main` at `b8007c9`, six slice PRs stacked on it). Updated at the end of each slice, before its PR (see the `git-workflow` skill).
Details live in the linked issues and in `docs/decisions.md`. This file only says where things stand.

## Current state

**Backend: slices 1 to 6, the credentials split (#26), the status endpoint (#43) and optimistic locking (#58) and case-insensitive email uniqueness (#59) and teams, members, invite links, team tasks and the team task timeline (BE 7.0 to 7.3, #8, #71 to #73) are merged** (441 tests with BE 7.5). The teams backend is done. Login is limited to 5 attempts per email in 15 minutes, and login and register to 60 each per client address, with a successful login giving one back (BE 2.4, #60, merged in #114). The service log is quieter: a health probe and an expected business exception log at DEBUG in the aspect (BE 2.6, #62, merged in #118). Small review findings: a method-validation error gives one message per field, `@SQLDelete` also sets `updated_at`, and `TaskServiceImpl` and `TeamServiceImpl` take an injected `Clock` (BE 2.7, #63, merged in #120). Due date reminder emails: at 10:00 Malaysia time on the due date the assignee gets an email, written by Claude Haiku 5.5 with a fixed text as the fallback, sent by Brevo SMTP, at most 100 per run, due today only (BE 10.0, #123, merged in #125). The task list and history show only the user's own work: personal tasks and team tasks assigned to them, with `?scope=all|personal|team` on the history, and the board's `teamId` list unchanged (BE 4.1, #128, merged in #132). The task list shows only personal tasks that are not done, and team tasks are on the board only (BE 4.2, #135, PR #141, open). A team has an optional `description`, and the leader changes it with `PATCH /api/teams/{id}` (BE 7.5, #137, PR #143, open, V16). Email verification: register answers 202 for every email, an unverified account cannot log in (403 for the right password), and a link by email, used once with the account's password, verifies it, and at most 5 mails go to one address per hour (BE 8.0, #115).
- Foundation (#1)
- Auth: register, login, cookie JWT, CSRF, refresh tokens (#2)
- Personal task CRUD (#3)
- Task search: filter, sort, paginate (#4)
- Task history: the finished-task list (#5)
- Tests and API docs: the main-flow test, health and repository tests, Swagger with cookie login, and `docs/api.md` (#6)
- Optimistic locking: `version` on tasks, and `PUT` needs it back, a stale one is a 409 (#58)
- The In review status: `IN_REVIEW` for team tasks only, a 400 on a personal task and a database check too (BE 7.4, #95)
- Teams and members: create, list, leave, remove, hand over, delete (BE 7.0, #8)
- Team invite links: make, revoke, join with a token (BE 7.1, #71)
- Team tasks: a task on a team board, assignment, the `teamId` filter, unassign on leave (BE 7.2, #72)
- Team task timeline: `task_history` rows for every change, and the durations (BE 7.3, #73)
- Quieter service log: a health probe and an expected business exception log at DEBUG in `ServiceLoggingAspect` (BE 2.6, #62)

| Endpoint | Notes |
|---|---|
| `GET /api/health` | 200, or 503 when the database is down |
| `GET /api/auth/csrf`, `POST /api/auth/register`, `login`, `refresh`, `logout` | Public, CSRF-protected |
| `GET /api/users/me` | The logged-in user |
| `GET/POST /api/tasks`, `GET/PUT/DELETE /api/tasks/{id}`, `PATCH /api/tasks/{id}/complete`, `PATCH /api/tasks/{id}/status` | A personal task: owner only. A team task: every member, and only its owner or the leader can delete it. Soft delete |
| `PUT /api/tasks/{id}/assignee` | Assign a team task to a member |
| `GET /api/tasks/{id}/history` | The timeline of a team task, for every member |
| `GET /api/tasks/history` | The user's `DONE` tasks, last finished first |
| `/api/teams` (8 endpoints, see `docs/api.md`) | Members only, leader-only actions, soft delete |
| `POST/DELETE /api/teams/{id}/invite`, `POST /api/teams/join` | Invite link: the leader makes and revokes it, anyone logged in joins with the token |

**Migrations:** V1 to V8 on `main`, V9 (`teams`, `team_members`) on `main`, V10 (`team_invites`) on `main`, V11 (`tasks.team_id`, nullable assignee, `idx_tasks_team_id`) on `main`, V12 (`task_history`) on `main`, V13 (`IN_REVIEW` status checks, BE 7.4, #95) on `main`, V14 (`tasks.reminder_sent_at` and `reminder_failures`, BE 10.0, #123) on `main`, V15 (`users.email_verified_at` and `email_verifications`, BE 8.0, #115) on `main`, V16 (`teams.description`, BE 7.5, #137) on the branch of PR #143 (users, tasks, refresh tokens, soft delete, refresh-token parent, `user_credentials`, drop three unused task indexes, `tasks.version`, unique `lower(email)`).

**Not built yet:**
- Nothing is open on the teams backend. The frontend has the teams, join and board pages, with adding, editing and assigning on the board and a timeline for each team task: no member management (left out on purpose), no phone-width pass and no end-to-end tests (both left out of #49 on purpose), and there is no deployment

**CI:** `backend`, `frontend` and `SonarCloud Code Analysis` are required checks on `main`. Dependabot alerts, security updates and version updates are on.
GitHub's dependency graph holds the full resolved Maven tree.

**Frontend:** the app shell and the API client (FE 2.0, #44, merged in #83), the register, login and logout pages (FE 3.0, #45, merged in #85), the history page (FE 6.0, #48, merged in #97), the keyboard and screen reader polish (FE 7.0, #49, merged in #99), and a plan.
- 294 tests (with the five frontend slices below). The task and history rows have two icons, an info box (status, priority, due, finished, team) and a pencil menu of actions, from one `RowPopover` in `shared/` (FE 6.2, #136, PR #142, open). A team has a dashboard at `/teams/:teamId` with the description, a donut of the four statuses from four requests with `size=1`, and the members, and a Dashboard and Board switch (FE 8.7, #138, PR #144, open). The create form has a Description field and the leader edits it on the dashboard (FE 8.8, #139, PR #145, open). Board cards have step buttons `<` and `>` in place of the Move choice, the clock, pencil and trash icons at the top right, and delete for the owner and the leader (FE 8.6, #130, PR #146, open). The history keeps finished personal and team tasks with the All, Personal and Team chips (FE 6.1, #129, merged in #134): a personal row has Reopen and Delete, a team row has no action and its team name links to the dashboard. Earlier: FE 8.0 follow-up for BE 8.0 (#115): the register page says "Check your email" (and offers a new link), the login page shows the 403 with a new-link button, and `/verify#<token>` asks for the password and has a Confirm button (`Auth.register` no longer logs in). FE 8.4 (#106, merged in #112): a clock icon on each board card opens the task's timeline in a dialog (`GET /api/tasks/{id}/history`, loaded when it opens): time to start, time to finish, on time, who held it, and each change with who made it. A value the API cannot work out reads "Unknown". FE 8.5 (#109): New task and Edit on the board (child routes over it), an "Assigned to" choice in the edit dialog of a team task (save first, then assign), and the dialog closes to the page it was opened on. FE 8.3 (#105): `/teams/:id/board`, four columns that each load on their own, sort by priority or due date, a move by drag or by the Move choice, and In review in the list and the dialog for team tasks. FE 8.2 (#104): `/join#<code>`, and the code stays after `#` through log in and sign up (`returnTarget` in `guards.ts`). FE 8.1 (#103): `/teams`, your teams with your role, a create form, and the leader's invite link with a Copy button. `shared/` now holds the pager, the load error, the reload and announcement helpers. FE 7.0: a title for every page ("<page> · Ingat-lah"), a skip link, a one-line announcement in place of the live region around the list, and due dates in the browser's locale. `/history` (FE 6.0): finished personal tasks, last finished first, sort and page in the URL, a Reopen button, and "Tasks" and "History" links in the header. It shares `TaskRow` and `statusChanger` (in `features/tasks/`) and `Pager`, `LoadError` and `reloadAfterChange` (in `shared/`) with the list. Create, edit, status and delete for tasks (FE 5.0, #47, merged in #93): the pop-outs `/tasks/new` and `/tasks/:id/edit` over the list, row buttons, and a delete confirmation. The `frontend` CI job (CI 2.0, #17, required since 2026-12-15) runs `npm ci`, a Prettier check, the build and the tests. `ng serve` proxies `/api` to `localhost:8080`. The pages are `/login` and `/register` (signal forms, with a mapper for the API's field errors), `authGuard` and `guestGuard` with a return URL, a Log out button in the header, and `/tasks`, the task list (FE 4.0, #46, merged in #87: filters, sort and paging kept in the URL, `rxResource` over `ApiClient`, loading, error and empty states). Before that: the API client, the session with the 401 refresh, the error banner and a not-found page
- The plan is the overview #42 (not a slice), with slices FE 2.0 to FE 6.0 (#44 to #48), a polish slice (#49, narrowed) and the teams screens (#50, no longer blocked: the teams backend is done). The one small endpoint the plan needed first (#43) is merged

**Deployment:** none. Locally, `docker compose up --build` runs the database, backend and frontend (app on :4200, Swagger on :8080, CD 2.0, #88). The frontend image is nginx-unprivileged on 8080 inside, and `docker compose up -d postgres` starts the database alone. CD to DigitalOcean Kubernetes, reached with `kubectl port-forward`, is planned (#18).

**Skills** (`.claude/skills/`): `git-workflow`, `finish-slice` (with `review-report.md`, the format of the review comment on a PR), `db-migration` and `github-issues` (the issue standard). For the frontend: `api-contract` (ours: the envelope, cookies, CSRF, refresh and error rules), `angular-developer` (from the Angular team, `angular/skills`) and `frontend-design` (from `anthropics/skills`), installed with `npx skills add` and pinned in `skills-lock.json`. Where `angular-developer` differs from #42 and `api-contract`, the project wins: types stay in `core/api/api-types.ts`, no Bearer header, no `httpResource` (the API client unwraps), no route resolvers.

**Open PRs:** #140 (docs: the order of these slices, the owner merges it first or any time), and six stacked slice PRs, each with the one before as its base: #141 (BE 4.2), #142 (FE 6.2), #143 (BE 7.5), #144 (FE 8.7), #145 (FE 8.8) and #146 (FE 8.6). Merge them in that order. After each squash merge GitHub moves the next PR to `main`, and if it shows a conflict (`docs/decisions.md` and `STATUS.md` are the likely files), merge `main` into that branch (`finish-slice`, step 8). Dependabot #122 aside. FE 6.1 (#129) is merged in #134. BE 4.1 (#128) is merged in #132. BE 8.0 (#115) is merged in #126. BE 2.7 (#63) is merged in #120. BE 2.4 (#60) is merged in #114. BE 2.6 (#62) is merged in #118. FE 8.1 to FE 8.5 (#103 to #106, #109) are merged in #107, #108, #110, #111 and #112. The frontend teams screens (#50) are all built.

**In progress:** nothing. #135 to #139 and #130 are built and wait for review in #141 to #146, each with a `low` review (`medium` for BE 7.5) posted as a comment, and all six checked once together in a browser. #129 (FE 6.1) is merged in #134. #128 (BE 4.1) is merged in #132, after a `/code-review` at low with no findings. BE 8.0 (#115) is merged in #126. BE 10.0 is merged in #125 and BE 2.7 in #120. #61 (BE 2.5) is parked until a slice deletes users.
  **Next step (2026-12-29):** the owner reviews and merges #141 to #146 in order. Then #18 (CD, last), which must set `APP_FRONTEND_URL` (the link in the verification email) and the mail settings (`MAIL_*`, `MAIL_FROM`), besides `TRUSTED_PROXIES`. #116 comes only if a second replica is run. The rate limit from #60 is limited in memory and per instance, and `TRUSTED_PROXIES` must be set for the real proxy in #18 (it is on that issue's checklist) (see `docs/decisions.md`, "Rate limiting for login and register"). Considered and not built: a Backlog column, and hiding old cards in the Done column (see #130). Not built from BE 8.0: password reset, changing an email, and a purge of accounts that never verify (see ADR-0004). The owner dropped the UI review for now, and the epics #13, #42 and #50 are closed.
  The owner's plan of 2026-12-23 (a whole-UI review and an "FE 9.0" issue before CD) was dropped on 2026-12-28.
  Some worktrees are not from a current slice (`git worktree list`, the `status-*` ones): ask the owner before removing them. The teams design is ADR-0003, and `docs/api.md` lists every endpoint for the frontend.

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
| Teams: a personal task is for its owner, a team task for every current member. One visibility spec (`visibleTo`) serves the list and a single task. A task you cannot see is 404, a member who may not delete gets 403 (ADR-0003) | The rule is written once, and a 403 is only for something the user can already see |
| Team changes lock the team row first (`TeamAccess`), including adding a task or assigning one | A leader who just handed over, or a member who was just removed, must not act on a stale read. Tests hold a transaction open to prove it |
| Invite link: one per team, 7 days, hash stored, token in the request body, the same 404 for every bad token | A leaked database holds no usable link, the token stays out of access logs, and valid tokens cannot be probed |
| Team task history: rows written by one recorder in the same transaction, never updated or deleted in code, every member reads the timeline (ADR-0002, ADR-0003) | A rollback leaves no row, and tracking is open to the team. The database does not stop a direct update (known limit) |
| Frontend shell (FE 2.0): one `api-types.ts`, only `ApiClient` unwraps the envelope, one shared refresh on a 401 that ends the login only when the refresh itself is rejected, no redirect for the first check at start-up | One place reads the envelope, three parallel 401s must not start three refreshes (a reused refresh token revokes the login), a lost connection must not log a valid user out, and a visitor on `/register` must not be bounced to `/login`. `httpResource` and route resolvers were left out for the same reasons (see `docs/decisions.md`) |
| Auth pages (FE 3.0): `mapServerErrors` puts API field errors on their inputs and returns unknown names apart, the password is counted in bytes, `returnUrl` must be an app path, the guards wait for the first check, logout always clears the session | The 400 map must reach the right input and lose nothing, BCrypt reads bytes, a login must not redirect off-site, a page refresh must not bounce a logged-in person (see `docs/decisions.md`) |
| Task pop-outs (FE 5.0): a native `<dialog>` on child routes, a 409 refills the form with the latest values, a dialog shows its own errors | The browser traps focus with no library, the URL can be shared, nothing is overwritten unseen, and the shell banner is behind the backdrop (see `docs/decisions.md`) |
| Invite code (FE 8.2): only ever after `#` or in the request body. `authGuard` keeps what follows `#` out of `returnUrl`, for every page, and log in and sign up put it back | A query string reaches the server on a reload. No browser storage holds the secret (see `docs/decisions.md`) |
| Team board (FE 8.3): one request for each column, a move by the browser's drag and drop or by a select with a Move button, the page waits for the server before it moves a card | The API pages at 100, a closed select fires `change` on every arrow key, and a refusal must not leave a card in the wrong column (see `docs/decisions.md`) |
| Assign on the board (FE 8.5): the dialog saves first and assigns second, and says so if only the first worked | Assigning changes the task's version, so a save after it would be refused as stale (see `docs/decisions.md`) |
| Login rate limit (BE 2.4): Bucket4j and Caffeine. 5 attempts per email in 15 minutes, taken before the password check and cleared on success, and 60 per client address (an IPv6 /64 counts as one) for login and for register, with one attempt refunded after a successful login. `X-Forwarded-For` is trusted only from `TRUSTED_PROXIES`. In memory, per instance | The email is in the body and the service knows the outcome. A guess must not cost a BCrypt run, and parallel guesses must not pass the limit. An address can be a whole office, so its limit is 12 times higher, and a made-up header must not give a fresh count (see `docs/decisions.md`) |
| Email verification (BE 8.0): register always answers 202, no login before the link is used (403 for the right password, 401 for a wrong one), the link is hashed, one row per user, needs the account's password to use, is deleted when used, and a registration that waits is replaced by the next one (when the cap of 5 mails per address per hour allows it) (ADR-0004) | A 409 told anyone which emails have an account. A stranger who registers someone's email must not keep a password on it, and a verified address gets no mail from a sign-up (see `docs/decisions.md`) |
| Task page and history (BE 4.2, FE 6.1, FE 6.2): the task page shows personal tasks that are not done, team tasks live on the board, the history shows finished personal and team tasks, and a team row in the history has no action | The owner decided it on 2026-12-29. A team task's state is changed on the board, with its timeline and permissions, and a reassigned task is no longer yours (see `docs/decisions.md`) |
| Row details and actions (FE 6.2): an info box and a pencil menu from one `RowPopover`, a box that stays in the page, hidden when closed | jsdom has no native `popover`, so the native API could not be tested. A hidden box is out of reach of keyboard and screen reader |
| Team description and dashboard (BE 7.5, FE 8.7, FE 8.8): a nullable `teams.description`, `PATCH` for the leader, a dashboard with a donut from four `size=1` requests | The owner chose "can be empty" and four requests over a new endpoint: the data is small and it needs no backend work |
| Board cards (FE 8.6): `<` and `>` buttons in place of the Move choice, icons at the top right, delete for the owner and the leader | A drag cannot be done from the keyboard, the Move choice fired on every arrow key, and the leader must be able to delete a team task |
| Squash-only merges into a protected `main` (ADR-0001) | Linear history, and a PR can't merge without passing checks |

## Dead ends (don't retry)

The full list of problems we hit, with causes and fixes, is in `docs/issues-faced.md`.

**Tests**
- **A `UPDATE` with no `WHERE` in a migration, and a test whose only check is `expectOne`:** SonarCloud rates each a BLOCKER (`plsql:DeleteOrUpdateWithoutWhereCheck`, `typescript:S2699`) and the gate fails. Add `WHERE col IS NULL` to a backfill that means every row, and put an `expect` on what the request carried. Read the PR's issues, not only the gate (found in #126).
- **`csrf()` from spring-security-test in tests that check cookies:** it leaks into later tests in the same context.
- **A logout-race test that starts two threads at once:** it passed without the fix. Hold a transaction open instead.

- **A concurrency test that cleans up with `delete from <table>` for the whole table:** the test database is shared by every test class, so it breaks (or is broken by) other tests' rows. Delete only the rows the test made, in foreign-key order.

**Auth**
- **Re-running `/code-review` on #126 after the password check and the mail cap:** the owner said no more review. The review of the first head is in a comment on #126. The two later changes (the password on verify, the cap of 5 mails per address per hour) were checked by breaking each rule, by the tests and in a browser, but not reviewed.
- **Blocking an unverified login with `UserDetails.isEnabled()`:** Spring checks it before the password, so a wrong password gets the "not verified" answer too, and anyone can find which emails exist. The check is in `AuthServiceImpl.login`, after `authenticate` (ADR-0004).
- **Sending the verification mail inside the register request:** SMTP takes hundreds of milliseconds, so a free email is visibly slower than a taken one. The mail goes out on the `mailExecutor` thread.

**Slices of 2026-12-29 (#135 to #139, #130)**
- **Using the native `popover` attribute for the row boxes:** jsdom has neither the attribute nor `showPopover()`, so no test could open one. `RowPopover` keeps the box in the page and toggles `hidden`.
- **A click that toggles on `open()`:** a tap fires `mouseenter` before `click`, so hover opened the details and the click closed them. A click now toggles on `pinned()` (found in the review of #142).
- **Pushing a fix after a run of `sed` and `prettier` with no test output:** the commit on #145 lacked an import and did not compile. When `npm test` prints nothing, read its tail before pushing.
- **`cd ../../..` counted from the wrong folder:** it left a `sed` and a `prettier` run on a path that did not exist, and "no match" looked like a pass. Use absolute paths in break-checks.
- **`ReminderServiceTest.aRunSendsAtMostBatchSizeReminders` failed once in a full `verify` and passed alone and again:** it looks timing dependent. Not fixed, and not part of these slices.
- **A browser check by hand-written screenshots only:** the Playwright script (`/tmp/pwcheck/check.js`, not kept) drove the stack with a real backend, and found no defect in 22 checks. It is cheap to write again: register through the API, set `email_verified_at` in the database, log in, seed, then click.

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
- **Calling a frontend slice done after tests and `curl` only:** FE 3.0 passed 83 tests and a `curl` check, and `/` was still a white screen in a browser (a redirect placed after an empty-path lazy route). Run the app in a browser before closing a frontend slice. Headless Chromium is cached at `~/.cache/ms-playwright/chromium_headless_shell-1259` (use `executablePath`, from a scratch folder outside the repo).
- **Running `docker compose up` to test compose changes:** its fixed container names collide with the owner's `ingat-lah-postgres`. Build the images and run them on a throwaway network and port.
- **Pushing after a merge:** check the PR state in the same command as the push (`finish-slice` has the line).
- **Plain `docker compose up` after a merge:** it reuses the old images, so a new page shows "not found". Use `docker compose up -d --build`.
- **Calling `resource.reload()` after every change:** it does nothing while a load is running, so the list can stay stale. `TaskList` marks itself stale and reloads when idle (#47).
- **`submitForm(page)` in a spec with a dialog:** it submits the first form, which is the list's filter bar. Pass the `dialog` element.
- **Guessing "we are starting up" from `status === 'unknown'`:** it is also true after a failed start-up check, so a later rejected refresh did not redirect. `Session.checking` says it explicitly (found in the review of #83).
- **Ending the login on any refresh failure:** a lost connection logged a valid user out. Only a 401 from the refresh ends it (also #83).
- **Resetting a signal form while its input has focus:** leaving the input afterwards marks it touched, so an emptied required field shows an error after a success. Move focus first. jsdom tests only saw it once they focused the input (#103).
- **A `/code-review` started from the `main` checkout:** the first run on #99 took 9 s, read nothing and answered "(none)". Name the worktree path and tell it to read `gh pr diff <n>`, and check that the answer lists the files it read.
- **Reading only the SonarCloud gate:** it passed on #97 with two BLOCKER issues open (a test whose only check was `expectOne` has no assertion for Sonar). Read the PR's issues too: `api/issues/search?componentKeys=aiman-epam_ingat-lah&pullRequest=<n>`.
- **Reading `mergeable: UNKNOWN` on a PR as "still computing":** it can mean the PR is already merged. Check `state`.

## Open questions

- **Required checks:** should `dependency-review` become one? The owner decides.
- **CodeQL:** not decided.
- **Board wording:** the kanban board is for teams only, so only FE 8.0 (#50) is to be reworded for it when it is taken up. The backend for it exists now: `GET /api/tasks?teamId=`, `PATCH /api/tasks/{id}/status`, `PUT /api/tasks/{id}/assignee` and `GET /api/tasks/{id}/history`.
- **List speed:** the main list (personal plus team tasks) is a sequential scan, about 13.5 ms on 150,000 tasks. A faster form (1.1 ms) is described in `docs/decisions.md`, "Team tasks and the board list", and waits until the list is slow in practice.

## Remaining slices (in build order)

The owner approved this order on 2026-12-15. Lines 20 to 25 were set by the owner on 2026-12-29. The first open line is the next task. BE 2.1 (#13) is the tracker for 2.2 to 2.7, not a slice.

1. #58 BE 2.2: Add optimistic locking to tasks (DONE, #66)
2. #59 BE 2.3: Make email uniqueness case-insensitive (DONE, #68)
3. #8 BE 7.0: Add teams and members (DONE, #75)
   - #71 BE 7.1: Add team invite links (DONE, #76)
   - #72 BE 7.2: Add team tasks, assignment and the board list (DONE, #77)
   - #73 BE 7.3: Add the team task timeline (DONE, #78)
4. #42 FE 1.0: Add the Angular app for the personal task flow (OPEN, overview: not a slice, done when every FE slice is closed)
5. #44 FE 2.0: Add app shell and API client (DONE, #83)
6. #45 FE 3.0: Add register, login and logout pages (DONE, #85)
7. #46 FE 4.0: Add the task list with filters, sort and paging (DONE, #87)
8. #47 FE 5.0: Add create, edit, status and delete for tasks (DONE, #93)
9. #48 FE 6.0: Add the history page (DONE, #97)
10. #49 FE 7.0: Add responsive polish and end-to-end tests (DONE, #99, narrowed: no phone width, no e2e tests)
11. #95 BE 7.4: Add the In review status for team tasks (DONE, #101)
12. #50 FE 8.0: Add the teams screens (OPEN, an epic: all its issues are done, the owner closes it)
    - #103 FE 8.1: Add the teams page and invite links (DONE, #107)
    - #104 FE 8.2: Add the join team page (DONE, #108)
    - #105 FE 8.3: Add the team kanban board (DONE, #110)
    - #109 FE 8.5: Add and assign tasks on the team board (DONE, #111, put before #106 because both change the cards: the owner approved the split on 2026-12-23)
    - #106 FE 8.4: Add the team task timeline (DONE, #112)
13. #60 BE 2.4: Add rate limiting to login and register (DONE, #114: per email on login, per address on login and register, Bucket4j and Caffeine)
14. #62 BE 2.6: Reduce logging noise from the service aspect (DONE, #118)
15. #63 BE 2.7: Fix small validation, soft-delete and clock issues (DONE, #120: per-field validation messages, `updated_at` in `@SQLDelete`, `Clock` in the task and team services)
16. #123 BE 10.0: Add due date reminder emails (DONE, #125, 10:00 Malaysia time, assignee or owner only, AI text with a template fallback, Brevo SMTP; builds the mail sender #115 reuses)
17. #115 BE 8.0: Add email verification and stop leaking emails on register (DONE, #126: no login before the link, 403 for the right password, a resend endpoint and a page for the link that asks for the password, a cap of 5 mails per address per hour. The owner chose this over limited access for unverified accounts on 2026-12-28. ADR-0004)
18. #128 BE 4.1: Show only my tasks in the task list and history (DONE, #132: personal tasks and team tasks assigned to me, and a `scope` filter on the history; the board's `teamId` list is unchanged)
19. #129 FE 6.1: Show finished team tasks in the history page (DONE, #134: filter chips All, Personal and Team, and a team badge)
20. #135 BE 4.2: Show only personal tasks that are not done in the task list (DONE, PR #141 open: team tasks and done tasks leave `GET /api/tasks` without `teamId`. The history and the board list are unchanged)
21. #136 FE 6.2: Show details and actions in popovers on the task rows (DONE, PR #142 open, needs #135: a pencil menu and an info icon on each row. Task page: Start, Done, Edit, Delete. History: Reopen and Delete on a personal row, no action on a team row)
22. #137 BE 7.5: Add a team description and let the leader change it (DONE, PR #143 open: V16, nullable `teams.description`, `PATCH /api/teams/{id}`, leader only. Review at `medium`: a migration and a team change)
23. #138 FE 8.7: Add the team dashboard (DONE, PR #144 open, needs #137: `/teams/:id` before the board, a donut of the four statuses from four requests, the members, and the history badge links to it)
24. #139 FE 8.8: Add and edit the team description (DONE, PR #145 open, needs #137 and #138: a field on the create form and an Edit button for the leader)
25. #130 FE 8.6: Rework board cards: drag only, buttons, icons, delete (DONE, PR #146 open, frontend only: the owner and the leader can delete from the board)
26. #18 CD 1.0: Add deployment to DigitalOcean (OPEN, last)

Not placed: #116 BE 9.0 (shared rate limit store: only before a second replica is run, so after #18 if at all). #61 BE 2.5: Reject tokens of users that no longer exist (OPEN). It goes with whichever slice first deletes users.
Not settled by the owner: the order inside the frontend block (it follows the issue numbers), and the order of lines 13 to 15.

Notes:
- **BE 7.x split:** the session moved the board list into BE 7.2, because unassigning a leaver's tasks needs `tasks.team_id`, and made
  `task_history` its own slice (BE 7.3). Line 3 above stands for four issues taken in order, so the order of the list is unchanged.
- **The board** is for teams only. It is a kanban like Jira: cards in the columns To do, In progress, In review and Done, dragged to change status, sorted by
  priority or due date (no stored order inside a column). It is FE 8.0, which is reworded for it when taken up. Personal
  tasks stay a list.
