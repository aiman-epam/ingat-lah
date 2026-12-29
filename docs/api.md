# Using the API

This is the short guide for someone writing a client, such as the Angular app. Swagger UI shows every endpoint with examples. This page explains the parts Swagger cannot: the order of calls, the cookies, and what to do when a call fails.

## The basics

- Every path starts with `/api`. The client and the API must share one origin, because the cookies are `SameSite=Strict`. In development, use the Angular dev-server proxy.
- Every body is JSON, and every response has the same envelope:

  ```json
  { "result": true, "msg": "Success", "timestamp": "2026-12-14 16:30:00", "data": { } }
  ```

  `result` is `false` for an error, and `msg` says why. `timestamp` is Malaysia time and is only for people reading logs. The HTTP status is the real status code.
- Dates and times inside `data` (for example `createdAt`) are UTC instants like `2026-12-14T08:30:00Z`. A due date is a plain date, `2026-12-31`.
- There is no CORS setup. A client on another origin will not work.

## Three cookies

| Cookie | Set by | Lives | JavaScript can read it | Sent to |
|---|---|---|---|---|
| `XSRF-TOKEN` | any response, once | the browser session | yes, on purpose | every path |
| `access_token` | login and refresh | 15 minutes | no (HttpOnly) | `/api` |
| `refresh_token` | login and refresh | 7 days, renewed on each refresh | no (HttpOnly) | `/api/auth` |

You never handle the two tokens yourself. The browser stores them and sends them back. The only cookie your code touches is `XSRF-TOKEN`.

## The flow

1. **Get the CSRF cookie.** Call `GET /api/auth/csrf` once when the app starts. Any other GET also sets it.
2. **Log in.** `POST /api/auth/login` with `{"email", "password"}`. The response sets both token cookies and returns `{user, expiresIn}`, where `expiresIn` is the access token's lifetime in seconds. To create an account first, use `POST /api/auth/register`. It always answers 202 and does not log in: a link is sent by email, and the account can log in only after `POST /api/auth/verify` has used it (an unverified account gets a 403 at login).
3. **Call the API.** The browser sends the cookies by itself. Every `POST`, `PUT`, `PATCH` and `DELETE` must also carry the header `X-XSRF-TOKEN` with the value of the `XSRF-TOKEN` cookie. That includes login and register. Angular's `HttpClient` adds the header for you on same-origin relative URLs. Without it the answer is a 403.
4. **When a call returns 401**, call `POST /api/auth/refresh` once, then repeat the failed call. Do not wait for a "Token has expired" message: after expiry the browser stops sending the cookie, so the message is "Authentication required". Refresh on any 401.
   - Run one refresh at a time, and let the other waiting calls share its result. Two refreshes in the same moment are tolerated (a 10 second grace window), but a client that keeps retrying is not.
   - If the refresh itself returns 401, the session is over. Both cookies are cleared, so send the user to the login page.
5. **Log out** with `POST /api/auth/logout`. It ends the session on the server, not only in the browser, and it works with an expired access token.

## Endpoints

| Method and path | Login needed | Success | `data` |
|---|---|---|---|
| `GET /api/health` | no | 200, or 503 when the database is down | `{status, database}` |
| `GET /api/auth/csrf` | no | 200 | none |
| `POST /api/auth/register` | no | 202 | none. The same answer for a new, a waiting and a taken email. A waiting one gets its name and password replaced and its old link stops working, but at most 5 mails go to one address per hour: after that a sign-up changes nothing |
| `POST /api/auth/verify` | no | 200 | none. The body is `{token, password}`: the part after `#` in the link, and the password the account was signed up with. A used, expired or unknown link, or a wrong password, is the same 404, and a wrong password does not use the link up. Wrong passwords count against the 5 logins per 15 minutes of that email (429) |
| `POST /api/auth/verify/resend` | no | 200 | none. The body is `{email}`. The same answer for any email |
| `POST /api/auth/login` | no | 200 | `{user, expiresIn}` |
| `POST /api/auth/refresh` | no (needs the refresh cookie) | 200 | `{user, expiresIn}` |
| `POST /api/auth/logout` | no | 200 | none |
| `GET /api/users/me` | yes | 200 | the user |
| `GET /api/tasks` | yes | 200 | a page of your personal tasks that are not done (`status=DONE` gives an empty page). `?teamId=` shows one team's board: every task of that team, done ones too |
| `POST /api/tasks` | yes | 201 | the task. An optional `teamId` puts it on a team board (you must be a member) |
| `GET /api/tasks/{id}` | yes | 200 | the task |
| `PUT /api/tasks/{id}` | yes | 200 | the task. The body needs the `version` from the last response |
| `PATCH /api/tasks/{id}/complete` | yes | 200 | the task |
| `PATCH /api/tasks/{id}/status` | yes | 200 | the task. The statuses are `TODO`, `IN_PROGRESS`, `IN_REVIEW` and `DONE`. `IN_REVIEW` is for team tasks only: on a personal task it is a 400 |
| `GET /api/tasks/{id}/history` | yes | 200 | the timeline of a team task: `{entries, durations}`. A personal task is 404 |
| `PUT /api/tasks/{id}/assignee` | yes | 200 | the task. The body is `{assigneeId}`: a team member, else 400. A personal task: its owner |
| `DELETE /api/tasks/{id}` | yes | 200 | none. A team task: owner or team leader only, other members get 403 |
| `GET /api/tasks/history` | yes | 200 | a page of your finished tasks: personal ones and team tasks assigned to you now. `?scope=all` (default), `personal` or `team`; any other value is a 400 |
| `POST /api/teams` | yes | 201 | the team. You become its leader. `description` is optional (up to 500 characters, blank is none) |
| `PATCH /api/teams/{id}` | yes | 200 | the team, with the new `description` (up to 500 characters). Leader only: a member gets 403, a non-member 404. Blank or missing clears it |
| `GET /api/teams` | yes | 200 | a page of your teams, by name. `sort` is a 400 |
| `GET /api/teams/{id}` | yes | 200 | the team, with your role and its `description` (null when none). A non-member gets 404 |
| `GET /api/teams/{id}/members` | yes | 200 | a page of members, in the order they joined |
| `DELETE /api/teams/{id}/members/me` | yes | 200 | none. The leader gets 409 |
| `DELETE /api/teams/{id}/members/{userId}` | yes | 200 | none. Leader only, other members get 403 |
| `PUT /api/teams/{id}/leader` | yes | 200 | none. Leader only. The body is `{userId}` of a member |
| `DELETE /api/teams/{id}` | yes | 200 | none. Leader only |
| `POST /api/teams/{id}/invite` | yes | 201 | `{token, expiresAt}`. Leader only. Shown once, and a new link kills the old one |
| `DELETE /api/teams/{id}/invite` | yes | 200 | none. Leader only |
| `POST /api/teams/join` | yes | 200 | the team. The body is `{token}`. Joining twice changes nothing. A bad token is 404 |

Fields, limits and examples are in Swagger UI.

## Task lists

`GET /api/tasks` and `GET /api/tasks/history` take the same paging and sorting:

- `page` starts at 0, and `size` defaults to 20. A larger `size` is capped to 100.
- `sort=field,asc` or `sort=field,desc`, repeated for more than one field. The allowed fields are `completedAt`, `createdAt`, `dueDate`, `priority`, `status` and `title`. Any other field is a 400. Priority and status sort in their natural order (status: `TODO`, `IN_PROGRESS`, `IN_REVIEW`, `DONE`) (a descending priority puts HIGH first), and tasks without a due date or completion time come last in both directions.
- The list also takes `status`, `priority` and `teamId` to filter. The history does not: it is always the finished tasks, and takes `scope` instead.
- The list is newest first, and the history is the last finished first.

A page comes back as `{content, page, size, totalElements, totalPages}`.

## When something goes wrong

| Status | When | What `data` holds |
|---|---|---|
| 400 | A wrong field, a bad enum value, a bad date or id, a sort field that is not allowed (or any `sort` on a team list), a page number that is too large, or a rule such as an assignee who is not a team member | For field problems, each field and its message, for example `{"title": "must not be blank"}` |
| 401 | No login, the access token has expired, or a wrong email or password at login | nothing |
| 403 | The `X-XSRF-TOKEN` header is missing or wrong. A login with the right password for an email that is not verified yet (`Verify your email first`). Also an action you may not do on something you can see: deleting a team task that is not yours (and you are not the leader), or a leader-only team action | nothing |
| 404 | No such task, team, member or invite. A task or team that belongs to someone else, or was deleted, gives the same 404, and so does a bad invite token or a bad verification link or password | nothing |
| 409 | A task was changed since you loaded it (`PUT` with an old `version`), or the team leader tries to leave. Reload the task and try again | nothing |
| 429 | Too many attempts: 5 logins per email, or 60 logins (a successful one is not counted) and 60 registrations per client address, in 15 minutes. The message is "Too many attempts, try again later" and the `Retry-After` header says how many seconds to wait. The same answer whether or not the email has an account | nothing |
| 500 | Our bug. The message is always generic, and the details stay in the server log | nothing |
| 503 | `GET /api/health` when the database is down | `{status, database}` |

## Trying it in Swagger UI

Open `/swagger-ui.html` on the running app. The **Authorize** button cannot set a cookie, so log in with a normal call instead:

1. Open `GET /api/auth/csrf`, choose Try it out, Execute. The page now has the `XSRF-TOKEN` cookie.
2. Open `POST /api/auth/login`, fill in an account (create one with `POST /api/auth/register` first), Execute. The browser keeps the two token cookies.
3. Any endpoint now works from the same page, including POSTs: the page copies the cookie into the `X-XSRF-TOKEN` header for you.
4. After 15 minutes the calls start returning 401. Run `POST /api/auth/refresh`, then try again.

Swagger UI and the API description (`/v3/api-docs`) are open to everyone. Before the API is reachable from the internet, protect or turn them off (see #13).
