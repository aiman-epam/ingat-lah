# Problems we hit, and what we did about them

Written on 2026-12-14, after slice 5 and the first two days of CI. Each entry says what went wrong, why it happened, what we changed, why we picked that fix, and what else we could have done (left out when there was no real alternative).

The long reasoning for most fixes sits in `docs/decisions.md`. This file is the short version, grouped by area, so you can find a problem by where it showed up. The last section lists what we know about and have not fixed.

## Auth and tokens

### The CSRF token changed on every request

What happened. Right after we added CSRF protection, every `GET /api/users/me` came back with a new `XSRF-TOKEN` cookie. A page that fires two requests at once would send a token the server had already replaced, and get a random 403.

Why. Spring Security treats each request that carries a valid JWT as a fresh login, and a fresh login rotates the CSRF token.

Fix. We switched that behaviour off with `NullAuthenticatedSessionStrategy` in `SecurityConfig`. `AuthCookieManager` rotates the token on the real login and logout instead.

Why this one. Those two are the only moments a new token is needed. It is one line of configuration, and Angular's built-in cookie-to-header behaviour keeps working.

Other options. Keep Spring's default (breaks parallel requests). Never rotate (a token from before login would stay valid after it).

### Two tabs refreshing at once logged the user out

What happened. When two requests found the access token expired in the same moment, both called `POST /api/auth/refresh`. The second one looked like a stolen token being replayed, so the whole session was revoked and the user was sent to the login page. We reproduced it.

Why. Refresh tokens are single use, and we revoke the whole session when a used one comes back. Two honest requests with the same token look the same as an attacker and a victim.

Fix. A 10 second grace window: a token that was rotated less than 10 seconds ago is accepted once more, as long as its session still has an active token.

Why this one. Real replays are still caught, and the "session still active" condition stops an old token from undoing a logout.

Other options. No grace window (random logouts). A longer window (more room for an attacker).

### The grace window could be replayed over and over

What happened. The independent review of the auth PR pointed out that a rotated token could be replayed many times inside the 10 seconds, and each replay minted a new token.

Why. The first version only asked "is this token inside the window?" and never counted how many tokens it had already produced.

Fix. Migration V4 adds `refresh_tokens.parent_id` (the token this one replaced). A rotated token may have at most two successors: the normal one and one extra from the grace window.

Why this one. It is exact, and the row lock on the replayed token makes the count safe when requests overlap.

Other options. Count live tokens in the session instead (rejected: the unused token from the first race stays alive for 7 days, so the next harmless race would log the user out). A `grace_used` boolean (works, but `parent_id` also records which token came from which, which helps when debugging). Return the successor that was already issued (impossible, we only store hashes).

### An expired token could still produce a new one

What happened. A refresh token that had expired a few seconds earlier, but had been rotated inside the grace window, could still be exchanged for a fresh 7-day token.

Why. The code checked "revoked" before it checked "expired".

Fix. Expiry is checked first. An expired token is rejected and nothing else happens to the session.

Why this one. An expired token must never produce a token, and replaying an expired one is not evidence of theft, so it should not revoke anything.

### Logout racing with a refresh left the session alive

What happened. If a logout and a refresh ran at the same moment, the logout could miss the token the refresh had just created. The session then stayed alive for up to 7 days after the user logged out.

Why. The logout revoked every token it could see, and it saw the database as it was before the refresh committed.

Fix. Logout first locks every row of the session (`findAllByFamilyIdOrderById`, in id order), then revokes them in a second statement.

Why this one. The second statement starts after the lock is granted, so it sees the token the refresh created. It uses the same row-lock approach rotation already uses.

Other options. `SERIALIZABLE` isolation (needs retries and touches more than this one case). A per-session advisory lock (works, but a second locking mechanism next to row locks). A `version` column (more schema for the same result).

### Reuse detection could have undone its own revocation

What happened. When a reused token is detected, the code revokes the session and then throws an `UnauthorizedException`. With normal transaction rules, that exception rolls the revocation back, and the attacker's session survives.

Why. Spring rolls back a transaction when a runtime exception leaves it.

Fix. `rotate()` is annotated `@Transactional(noRollbackFor = UnauthorizedException.class)`.

Why this one. One annotation, and the revocation and the 401 stay in the same transaction.

Other options. Do the revocation in a separate `REQUIRES_NEW` transaction (more moving parts).

### A second login left the old session alive

What happened. Logging in again in the same browser, or as a different user, left the previous 7-day refresh session valid.

Why. Login only issued new tokens and never looked at the cookie the browser sent along.

Fix. Login revokes the session named by the `refresh_token` cookie before it issues a new one.

Why this one. One browser holds one session. Otherwise every login leaves a live session behind that nobody can see.

Other options. Leave old sessions to expire.

### Password hashing held a database connection

What happened. Found in review, before it showed up in practice. `login` and `register` ran inside a transaction, and BCrypt takes about 100 ms of CPU.

Why. A transaction holds a pooled connection for its whole duration, so each login kept one connection busy for the whole hash. A burst of logins could use up the pool.

Fix. No `@Transactional` on `login` and `register`. The database calls inside them (`saveAndFlush`, `issue`, `revoke`) each run in their own short transaction.

Why this one. Register is still protected by the unique key on email, and login by doing revoke before issue.

Other options. Keep one transaction for atomicity.

### A token with no subject caused a 500

What happened. A token that was correctly signed but had no `sub` claim threw a `NullPointerException`, and the client got a 500.

Fix. The token provider rejects it, and the client gets a 401.

### "Token has expired" never reached the client

What happened. The refresh endpoint's documentation told clients to refresh when the 401 says "Token has expired". That message never arrives.

Why. The access cookie lives exactly as long as the token. When the token expires, the browser stops sending the cookie, and the server only sees a request with no token: "Authentication required".

Fix. The documentation now says to refresh on any 401, once, then retry the original request.

### A long password in another language returned a 500

What happened. BCrypt rejects input longer than 72 bytes. `@Size(max = 72)` counts characters, so 40 copies of "é" (80 bytes) passed validation and then failed inside BCrypt with a 500.

Fix. `@Size(max = 72)` stays, and the service adds a byte-length check that returns a 400.

Why this one. It keeps standard BCrypt behaviour and gives the user an error they can act on.

Other options. Pre-hash the password with SHA-256 before BCrypt (works, but non-standard).

## Passwords and user data

### Every user load read the password hash

What happened. `GET /api/users/me`, creating a task, and every task list and single task loaded `User` rows, and each row carried `password_hash`. A page of 20 tasks read up to 40 hashes into memory, and none was used. Nothing leaked: no response or log printed it.

Why. The hash was a column on `users`, and JPA loads whole rows.

Fix. Migration V5 moves it to its own table, `user_credentials`. Only login reads it and only register writes it. `PasswordHashAccessTest` records every SQL statement of a full API flow and fails if any other call mentions `password_hash`. (Issue #26, PR #29.)

Why this one. A hash that is never loaded cannot be exposed by a future mapper, a log line or a heap dump. It is also cheaper to do before teams, which will load many more users.

Other options. Lazy-load the column (needs Hibernate bytecode enhancement, and silently loads it again when the enhancement is off). Select only `{id, fullName}` for task owners (fixes the task list, not `me` or task create). Leave it.

Left as it is. V5 copies the data and drops the column in one step, so an old app version cannot run on the new schema, and a rollback is not possible. That is fine for a single instance. Revisit it before running more than one replica. Login now reads the user three times (by email, the credential, then by id); the last read was already there before.

## Database and entities

### A stale edit could undelete a task

What happened. Found in review. A request that loaded a task before it was deleted, and saved it after, would write `deleted_at = NULL` and bring the task back.

Why. Hibernate's default is to write every column on update, including ones this request never changed.

Fix. `@DynamicUpdate` on `Task`, so an update writes only the columns that changed. `TaskPersistenceTest` reproduces the race on a real PostgreSQL with two persistence contexts. It failed before the fix.

Why this one. No schema change, and edits and deletes touch different columns, so they stop colliding.

Other options. `@Version` optimistic locking (also catches two edits of the same field, but adds a column and needs the client to send the version back). Locking the row on every update.

Left as it is. Two edits of the same field at the same moment are still last-write-wins.

### One foreign key contradicted its own column

What happened. Slice 3 made `tasks.assignee_id` `NOT NULL`, but V1 had created its foreign key with `ON DELETE SET NULL`. The two rules cannot both hold.

Fix. V3 backfills the nulls from `owner_id`, sets `NOT NULL`, drops the foreign key and creates it again without `ON DELETE SET NULL`.

### Priority sorted in the wrong order

What happened. Sorting tasks by priority gave HIGH, LOW, MEDIUM.

Why. Enums are stored as text, and a database sorts text alphabetically.

Fix. Two read-only `@Formula` columns turn priority and status into ranks (LOW, MEDIUM, HIGH and TODO, IN_PROGRESS, DONE). `TaskSortPolicy` sorts by those.

Why this one. Correct order with no schema change, and it sorts in the database, so paging still works.

Other options. `@Enumerated(ORDINAL)` (breaks silently when someone reorders the enum). A PostgreSQL enum type (a migration and extra mapping). Sorting in Java (cannot page).

Left as it is. The rank columns are selected on every task load, not only in the list. The cost is negligible.

### Pages could repeat or skip tasks

What happened. Not seen in a real run, but guaranteed by the rules of SQL. Tasks with the same priority (or the same anything) can come back in a different order for each page request, so one task could show on two pages and another on none.

Fix. `TaskSortPolicy` always adds the task id as the last sort key.

Why this one. The id is unique, so the order is total.

### A page of tasks could cost 40 extra queries

What happened. Each task shows its owner and assignee. Loaded lazily, a page of 20 tasks would run up to 40 extra queries.

Fix. An `@EntityGraph` on the list query fetches owner and assignee in the same query. `TaskSearchTest` asserts that a page costs exactly two queries (the page and the count).

### Three indexes nobody used

What happened. V3 added indexes on `tasks.status`, `tasks.priority` and `tasks.deleted_at`, because those fields can be filtered. No list or history query ever needed them.

Why. Every task query starts from `owner_id`, so Postgres reads one user's rows and filters them. `status` and `priority` have three values each, and `deleted_at` is `NULL` for almost every row, so none of them can narrow a search. In one case the planner did pick the priority index, and that query ran about 4 times slower (1.28 ms against 0.31 ms).

Fix. Migration V6 drops the three. `idx_tasks_owner_id` and `idx_tasks_assignee_id` stay. (#27)

Why this one. We measured on 170,000 tasks. Nothing got slower after the drop, and every index adds work to each write: with the order alternated over three rounds, bulk inserts took about 1.3 times as long with the three indexes, and status updates and soft deletes 1.1 to 1.3 times. The runs are noisy, so that is a rough figure. (The first run showed 2.7 times, because the indexed run went first on a cold cache; the code review caught it.)

Other options. A composite index such as `(owner_id, status) WHERE deleted_at IS NULL`. It gains nothing at 500 tasks per user, and a user with 20,000 tasks still ran in 3 to 9 ms. Revisit it if one user can have far more, or when teams add queries that start from another column.

### A huge page number returned a 500

What happened. Found in review. `?page=50000000&size=100` overflowed the integer offset and ended in a 500.

Why. Spring caps the page size but not the page number.

Fix. A page whose offset would pass `Integer.MAX_VALUE` is a 400 with "Page number is too large".

Other options. Return an empty page (would need an extra count query for a request nobody makes).

### `ignorecase` in the sort was silently ignored

What happened. Found in review. `sort=title,asc,ignorecase` sorted case-sensitively.

Why. The sort whitelist rebuilt each order and dropped the flag.

Fix. The flag is kept.

### The default sort lived in two places

What happened. Found in review. The controller annotation and `TaskSortPolicy` each defined "newest first".

Fix. The policy owns every default now, including the history's. The controller only sets the page size.

### A uniqueness error and a missing-column error looked the same

What happened. The first error handler turned every `DataIntegrityViolationException` into a 409.

Why. It was the simplest mapping. But a NOT NULL or CHECK failure means our own validation missed something, and a 409 sends the reader looking in the wrong place.

Fix. Only a unique-key violation (SQLState `23505`) is a 409. Everything else is a 500 with a generic message. The log line for a unique violation carries the constraint name, never the database message, because that message contains the value (for example an email address).

Other options. Map everything to 409 (the first version). Map it to 400 (blames the client for a server bug).

### The health check hung for 30 seconds

What happened. With the database down, `GET /api/health` took about 30 seconds to answer.

Why. Hikari waits 30 seconds for a connection by default, and the `isValid(2)` call only starts after it has one.

Fix. `spring.datasource.hikari.connection-timeout: 3000`. The check now answers 503 in about 3 seconds.

Left as it is. A request that waits for a connection when the pool is exhausted also fails after 3 seconds. That is intended for an API, and the value can be raised if it causes failures under load.

### The database port was open to the network

What happened. Found in review. `docker-compose.yml` published Postgres on every network interface, and `.env.example` ships a placeholder password.

Fix. The port is bound to `127.0.0.1` only.

### The first query-plan measurement was wrong

What happened. While measuring the history query, the heaviest user had 500 tasks and 0 finished ones, so the plan looked trivially fast.

Why. My test data generator picked the owner and the status from the same counter modulo multiples of 5. Each user got tasks of one status only.

Fix. We randomised the statuses and measured again: 201 finished tasks for that user, the page in 0.94 ms and the count in 0.58 ms, using the existing `owner_id` index.

Lesson. Check the row counts of the data before reading the plan.

## API behaviour and errors

### Error messages named Java classes

What happened. A bad `status` or `priority` in a query string, or a bad enum value in a body, came back with Spring's raw message that named Java types. Malformed dates gave a generic message.

Fix. They return 400 with a field error in `data`, for example `"must be one of [TODO, IN_PROGRESS, DONE]"`, and a date hint (`must be a date like 2026-12-31`). A value that has no field name (an array position) is reported under `body`.

Why this one. It is the same shape as validation errors, so the frontend handles one format.

Left as it is. If several parameters are wrong, only the first is reported, because Spring stops at the first conversion error.

### A 403 would have told strangers which task ids exist

What happened. The original issue text said "403 if the task is not yours". A 403 confirms the id exists, so someone could probe for other people's task ids.

Fix. Someone else's task, an unknown id and a deleted task all return the same 404 "Task not found".

Other options. A 403 for "exists but not yours" (more precise, but leaks existence).

## Tests

### `csrf()` leaked between tests

What happened. Controller tests that used `csrf()` from spring-security-test failed later with a missing `XSRF-TOKEN` cookie.

Why. `csrf()` replaces the CSRF repository on the shared security filter chain, and the replacement leaks into later tests in the same context.

Fix. Tests that check cookies send a real `XSRF-TOKEN` cookie and an `X-XSRF-TOKEN` header with the same value.

### The first refresh-token tests could not fail

What happened. When we deliberately broke the code, some tests stayed green. The logout race was the clearest case: a test that started two threads at the same moment passed even without the fix.

Why. Two threads rarely hit the narrow window by chance.

Fix. We rewrote them. The race test now opens a refresh transaction and holds it, starts the logout while it is open, and then commits. Another test covers a token that is both expired and rotated.

Why this one. It makes the race happen every time, so a missing fix fails the test every time.

Rule since then. Every fix gets a test that fails without it, and we check by breaking the fix on purpose.

### `MockMvc` does not show `SameSite`

What happened. We wanted a test for `SameSite=Strict` on the cookies and could not write one.

Why. `MockMvc` does not render `SameSite` on servlet cookies.

Fix. We checked it by hand against a running Tomcat.

## CI and GitHub Actions

### The very first CI run failed on Maven's download

What happened. The `Test and package` step stopped with `wget: Failed to fetch .../apache-maven-3.10.2-bin.zip`. The URL was fine, and a plain re-run of the same job passed.

Why. The Maven wrapper downloads Maven from Maven Central whenever nothing is cached, and it does not retry. One network failure fails the job.

Fix. Cache `~/.m2/wrapper`, and fetch Maven up front with 3 attempts (waiting 10 s, then 20 s).

Why this one. It uses only plain shell and a cache action, and the two together cover a blip and a repeat.

### Two action versions we typed did not exist

What happened. `actions/cache@v5` was a typo for `v6`, and `actions/dependency-review-action@v5` has no floating `v5` tag.

Fix. `cache@v6`, and `dependency-review-action@v5.0.1`. Dependabot's Actions updates keep the second one current.

Lesson. Check that every `uses:` tag resolves before pushing. This caught the second one before it broke a run.

### SonarCloud rejected a third-party action pinned to a tag

What happened. SonarCloud failed PR #21 on rule `githubactions:S7637`, for the submission action we had pinned to `v6.0.1`.

Why. A tag in someone else's repository can be moved by its owner. A commit hash cannot.

Fix. Pin that action to the full commit hash of `v6.0.1` (the same commit we had tested), with the version in a comment.

Why this one. We keep GitHub's own actions on major tags, since GitHub maintains them, and pin everyone else's to a hash.

Other options. Pin every action to a hash (stricter, but Dependabot would then bump every hash).

### The workflow file was rejected on push

What happened. `git push` refused a branch that contained a file under `.github/workflows/`.

Why. The GitHub CLI token had no `workflow` scope.

Fix. `gh auth refresh -h github.com -s workflow`, confirmed in the browser.

### A new workflow could not be started by hand

What happened. `gh workflow run dependency-graph.yml` failed with `HTTP 404: workflow ... not found on the default branch`.

Why. A workflow can only be dispatched once its file is on `main`.

Fix. For the test we put the same file on a scratch branch with one extra `push` trigger line, ran it there, and deleted the branch afterwards.

### The graph job failed with 429 from Maven Central

What happened. The first run of the dependency-graph job on `main` failed. Maven Central answered `429 Too Many Requests` for `depgraph-maven-plugin`, and Maven gave up after four tries. A re-run passed.

Why. The job shared one cache entry with the `backend` job, which never contains that plugin, so every run asked Maven Central for it.

Fix. Move the job to its own workflow, `dependency-graph.yml` (it needs write access, which `ci.yml` should not have). Give it its own cache entry, three attempts with waits of 45 and 90 seconds, and a weekly run. Tested on a scratch branch: 21 s cold, 12 s with the cache and no downloads, and 66 s when attempt 1 was broken on purpose.

Why this one. It needs no third-party retry action, and the job fails loudly if all three attempts fail.

Other options. A second job on a fresh runner that runs only if the first fails, or a Maven mirror. We did not build either.

What we got wrong. We said the three attempts would ride out a 429. On the very next run on `main`, all three attempts failed with 429 from the first request, and a re-run on a new runner passed in 22 seconds. All attempts run on the same runner, and the limit seems to follow the runner's address, so waiting does not help. The attempts only cover a short blip. Also, a cache saved on a scratch branch is not visible to `main`, so our tests said nothing about the first run there.

### A bad cache entry made every PR fail with 429

What happened. PR #30 (a docs-only change) failed the required `backend` check with 429 from the first request. A re-run on another runner failed the same way. The log said "cache hit".

Why. When #25 merged, two jobs ran at once under the same cache key: `backend`, and the graph job that still lived in `ci.yml`. The graph job finished first and saved a 7 MB entry, because it only resolves the dependency tree. A cache entry is not overwritten while its key stays the same, so the 111 MB entry from `backend` was refused. From then on every run restored the small entry (an exact hit, so nothing was saved again) and downloaded about 100 MB from Maven Central.

Fix. Delete that one entry with `gh cache delete`, then run CI on `main` by hand (`workflow_dispatch`). That run saved a full 111 MB entry. Re-running #30 restored 107 MB, had no 429, and passed in 51 seconds.

Why this one. Pull requests can read `main`'s cache but cannot write to it, so the only way to get a good entry there is a run on `main`.

Lessons. A cache hit says nothing about what is inside; the line `Cache Size: ~7 MB` was the clue. Two jobs must not share a key unless they put the same things in it. The key only changes when `pom.xml` changes, so a bad entry stays until someone deletes it.

### A new required check blocked every PR opened before it existed

What happened. The `frontend` job merged in #53, and the owner added it to the ruleset as a required check. After that, #55 stayed `BLOCKED` with every check it had shown green. GitHub was waiting for a check called `frontend`. Dependabot's #23 was in the same state.

Why. A pull request runs the workflow file from its own branch, merged with the base. #55 was opened before #53 merged, so its branch had no `frontend` job. The check never ran, so it never reported, and GitHub treats a required check that never reports as one that has not finished.

Fix. Merge `main` into the branch with a normal merge commit (no force-push). That brings the job in and runs the checks again. For #55 it took one merge and a 23 second run, and the PR was mergeable. For a Dependabot PR, comment `@dependabot rebase`.

Why this one. It is the same thing as GitHub's "Update branch" button, and it needs no change to the ruleset.

Other options. Take `frontend` out of the required checks until the old PRs are gone (weakens the gate). Merge with an admin bypass (skips the check we just added).

Lesson. When a new job becomes a required check, every PR opened before it has to pick up `main` first. Merge or update the open ones, or expect them to be blocked.

## Dependencies and Dependabot

### JJWT's Jackson module does not fit Spring Boot 4

What happened. We needed a JSON library for JJWT (the JWT library).

Why. Boot 4 ships Jackson 3 only (`tools.jackson.*`), and `jjwt-jackson` needs Jackson 2. Using it would put two Jackson versions on the classpath, and the IDE would offer the wrong `ObjectMapper`.

Fix. `jjwt-gson`.

Other options. `jjwt-orgjson` (works, less common).

### GitHub's dependency graph saw 25 of the 109 libraries

What happened. After turning on Dependabot alerts, GitHub listed 25 backend packages, 19 of them without a version. It did not list Tomcat, Jackson, Hibernate, Spring Framework or Logback.

Why. GitHub reads `pom.xml` as text and cannot resolve the versions Spring Boot's parent sets.

Fix. A dependency submission job that sends the resolved Maven tree to GitHub (164 packages with exact versions, including test and build-time ones). It runs on pushes to `main`, weekly and by hand.

Why this one. It keeps Dependabot, which costs no CI time and produces fewer false alarms than OWASP Dependency-Check, and it closes the one gap OWASP was better at. The comparison is in `docs/decisions.md`.

Other options. OWASP Dependency-Check, as a weekly job.

### Dependabot proposed a TypeScript version Angular cannot build with

What happened. Dependabot's first batch included TypeScript 6.0.3 to 7.0.2 (#24). All checks were green.

Why. Angular's compiler declares the TypeScript range `>=6.0 <6.1`, and nothing builds the frontend in CI yet, so nothing noticed.

Fix. `dependabot.yml` now ignores TypeScript minor and major updates. Dependabot closed #24 by itself.

### Green checks on frontend PRs mean nothing

What happened. #23 (ten npm updates) has green checks, but the `backend` check does not touch the frontend.

Fix for now. Do not merge frontend Dependabot PRs. The real fix is a frontend CI job (#17).

### The app opened on a page with only the header

What happened. The first time the app ran in a browser (docker compose, CD 2.0), `/` showed the header and nothing else. The URL stayed `/`. FE 3.0 and FE 4.0 had only been checked with tests and `curl`.

Why. In `app.routes.ts` the lazy auth routes came first, with the path `''`. That route matches `/` on its own, with no child needed, so the router stopped there. The redirect from `''` to `tasks` after it was never reached. No test loaded the real `routes` and went to `/`.

Fix. The redirect is the first route (FE 3.1, #90), with a test on the real `routes` that fails without it. Run a frontend slice in a browser before calling it done.

## Git and pull requests

### The first reviews ran on the wrong branch

What happened. The reviews of PRs #10, #11 and #12 first ran against a different branch than the PR.

Why. A bare PR number was ignored by the review tool.

Fix. Pass the full PR URL.

### Squash merges made the next PR conflict with itself

What happened. A PR built on top of another PR shows conflicts once the first one is squash-merged, because the squash creates a new commit that Git does not link to the original ones.

Fix. Before merging `main` into the second branch, check that `main`'s files equal the first branch's tip. If they do, `git merge -X ours` is safe. If someone changed a file on `main` in between, resolve that file by hand: on 2026-12-14 `-X ours` would have removed the `@STATUS.md` import you added to `CLAUDE.md`.

Other options. Wait for each PR to merge before starting the next (slower).

### `Closes #16` did nothing

What happened. We edited the PR description to add `Closes #16` after the PR was already merged, and the issue stayed open. Around the same time we read `mergeable: UNKNOWN` on a PR as "still computing", when the PR had been merged.

Fix. We closed the issue by hand with an explanation. A merged PR also reports `UNKNOWN`, so check `state` first.

### A push brought back a deleted branch

What happened. GitHub deletes the head branch after a squash merge. A later push of ours created `chore/backend-ci` again.

Fix. We deleted it and delivered the rename in PR #19. Never push to a branch after its PR has merged.

It happened again on 2026-12-15, on #56. A command chain printed `MERGED` for the PR and carried on to `git push`, which recreated `feat/task-status-endpoint` with a commit that was not on `main`. We deleted the branch and redid the change on a new one. The guard is now in the `finish-slice` skill: check that the PR is still open in the same command as the push, so a merged PR stops the chain.

### `mvnw.cmd` showed as modified on every fresh checkout

What happened. After Dependabot's Maven wrapper update (#22), `git status` listed `backend/mvnw.cmd` as modified in every new checkout and worktree, with no real change. It got in the way of every `git add` check.

Why. `backend/.gitattributes` said `*.cmd text eol=crlf`, which tells git to store the file with LF and only write CRLF into the working folder. Dependabot had committed the wrapper script with CRLF, so the stored file never matched what git expected.

Fix. `*.cmd -text`: git no longer normalizes the file, so what is committed is what is checked out.

Why this one. Every Maven wrapper bump from Dependabot rewrites the script with CRLF again. A one-time `git add --renormalize` would only have fixed it until the next bump.

Other options. Renormalize the file once and keep the attribute (it comes back with the next bump). Delete `mvnw.cmd` (only Windows users need it, but it is part of the wrapper).

### SSH push does not work in this shell

What happened. `git push` over SSH failed with `Permission denied (publickey)`.

Fix. Push over HTTPS with the GitHub CLI as credential helper (`-c url."https://github.com/".insteadOf=git@github.com: -c credential.helper='!gh auth git-credential'`).

## Known and not fixed

These are open on purpose. Most are tracked in #13.

- No rate limiting or lockout on `POST /api/auth/login` and `/register`. Passwords can be guessed as fast as BCrypt allows. Register also reveals which emails exist through its 409.
- A token for a user who no longer exists stays valid for up to 15 minutes, and `GET /api/users/me` answers 404. No endpoint deletes users yet.
- Email uniqueness is case-sensitive in the database. The entity lowercases emails, but a unique index on `lower(email)` would enforce it there too.
- The logging aspect writes an INFO line per service call, and an expected business exception is logged twice (aspect and handler).
- `completed_at` has no CHECK tying it to `status = 'DONE'`.
- The frontend has no CI (#17) and nothing is deployed yet (#18).
