---
name: api-contract
description: Use when writing or changing Angular code that talks to the Ingat-lah backend - the API client, request/response types, HTTP interceptors, the session, CSRF and refresh handling, or error handling. Ensures the ResponseUtil envelope is handled in one place only.
---

# Ingat-lah API contract (frontend side)

The endpoint list, the cookies and the login flow are in `docs/api.md`. This file is the rules for the Angular code.
If the two disagree, the backend code wins: read the controller, then fix the doc.

## Core rule

Every response body is the envelope `{result, msg, timestamp, data}`, success and error alike. It is unwrapped in ONE
place: the API client in `core/api/`. Components and feature services never see it. The HTTP status is the only status
code: 2xx is success, anything else is a failure.

```ts
export interface ApiEnvelope<T> {
  result: boolean;   // true on 2xx, false otherwise
  msg: string;       // "Success" on success, so never show it. On errors it is the message
  timestamp: string; // "yyyy-MM-dd HH:mm:ss", Malaysia time. Not ISO. Keep it a string, never new Date() it
  data: T | null;    // null for "no data". See "Errors" for when an error carries data
}

export interface Page<T> {
  content: T[];
  page: number;          // starts at 0
  size: number;          // the server caps it at 100
  totalElements: number;
  totalPages: number;
}

export interface ApiError {
  status: number;                        // 0 for a network failure
  message: string;
  fieldErrors: Record<string, string>;   // empty unless the backend sent field errors
}
```

There is no `code` field. Never branch on `msg`: branch on `status` and `fieldErrors`.

## Where things live (as planned in #44)

```
core/api/api-types.ts   all hand-written types: envelope, Page, ApiError, DTOs, enums
core/api/               the API client (get, post, put, patch, delete), the interceptors
core/session/           the Session service (signals)
features/<name>/        pages and small services that call the API client
```

Types are written by hand in `api-types.ts`, 1:1 with the backend records (same field names, `UUID` as `string`, no `any`).
Check each one against the DTO or Swagger before adding it. Do not invent fields.

## Auth: cookies, not tokens

- The access token (JWT) is the HttpOnly cookie `access_token`. The refresh token is the HttpOnly cookie `refresh_token`.
  JavaScript can't read either. Bearer headers are not accepted, so there is no auth interceptor that attaches a token.
- Use relative URLs (`/api/...`). `ng serve` proxies `/api` to `localhost:8080`, so the cookies stay on one origin.
  No base URL, no `Authorization` header.
- CSRF: call `GET /api/auth/csrf` once at startup (`provideAppInitializer`). It sets the `XSRF-TOKEN` cookie. Angular's
  `HttpClient` then sends `X-XSRF-TOKEN` on every POST, PUT, PATCH and DELETE, login and register included. A missing
  one is a 403 "Invalid or missing CSRF token".
- Login and refresh return `{user, expiresIn}` (`expiresIn` in seconds). The tokens are never in a body.
- On startup the Session asks `GET /api/users/me`. A 401 goes through the refresh like any other call.

## The 401 rule (one interceptor)

On a 401 from anything except `/api/auth/*`:
1. Call `POST /api/auth/refresh` once. All requests that fail meanwhile wait for that one call.
2. Retry each waiting request once.
3. If the refresh fails, clear the Session and go to `/login`. Never loop.

`/api/auth/login`, `refresh` and `logout` are excluded. A 401 from login is a wrong password: show its `msg` on the form.
The 401 message is not stable ("Authentication required", "Token has expired", "Invalid token"): do not depend on it.

## Errors

The API client turns every failure into one `ApiError`: a 4xx or 5xx envelope, a network error (`status` 0), and a body
that is not JSON (a proxy HTML page). The last two get a generic message by status. Components handle `ApiError` only.

| Status | What it means | `data` |
|---|---|---|
| 400 | Validation failed, a bad enum, date or UUID, or an unknown sort field | `{field: message}` for validation and type errors, else null |
| 401 | Not logged in, expired, or wrong password | null |
| 403 | Missing CSRF token, or you can see it but may not do it (not the leader, not the owner) | null |
| 404 | Missing, deleted, or not yours. The backend gives all three the same answer | null |
| 409 | Duplicate email, a stale `version`, or a team conflict | null |
| 5xx | Never shows the server's message ("An unexpected error occurred") | null, except a 503 from `/api/health` |

- A validation 400 has `msg` "Validation failed". The useful text is in `fieldErrors`: forms read it, everything else shows `message`.
- Do not show the same error twice (banner and component). The shell banner is for 5xx and lost connections only.

## Data formats

- `Instant` fields (`createdAt`, `updatedAt`, `completedAt`, `joinedAt`, `expiresAt`) are ISO-8601 UTC strings.
- `dueDate` is a date only, `yyyy-MM-dd`. Do not turn it into a `Date` in UTC: it can shift by a day.
- Optional fields come back as `null`: `description`, `dueDate`, `completedAt`, `teamId`, and `assignee` (empty after the assignee left a team).
- Enums are unions of strings: `TaskStatus` (TODO, IN_PROGRESS, DONE), `TaskPriority` (LOW, MEDIUM, HIGH), `TeamRole`
  (LEADER, MEMBER), `TaskHistoryAction` (CREATED, STATUS_CHANGED, ASSIGNED, UPDATED, COMPLETED, DELETED).

## Rules the UI must follow

- **Editing a task:** `PUT /api/tasks/{id}` replaces the editable fields and needs the `version` from the last response.
  A missing `description` or `dueDate` clears it. A stale `version` is a 409 ("It was changed at the same time"): reload the task and ask again.
- **Status buttons:** use `PATCH /api/tasks/{id}/status` (or `/complete`). Neither needs `version`.
- **Lists:** `GET /api/tasks?status=&priority=&teamId=&page=&size=&sort=field,asc|desc`. Send only these sort fields:
  `createdAt`, `dueDate`, `completedAt`, `title`, `priority`, `status`, as a union type. Anything else is a 400.
  `GET /api/tasks/history` is the user's own DONE tasks, with the same paging. Team and member lists are paged too.
- **Invite token:** shown once in `InviteResponse`. It goes in the body of `POST /api/teams/join`, never in a URL or a log.

## Adding an endpoint

1. Read the controller and the DTO (or Swagger). Check `docs/api.md` says the same.
2. Add or update the type in `api-types.ts`.
3. Add the call to the feature service. It returns `Observable<T>` (`Observable<void>` when `data` is null), never the envelope.
4. Handle `ApiError` in the caller. No `subscribe()` inside services.
5. Test with `HttpTestingController`: success, an error envelope, and a network error (status 0). A write test checks the `X-XSRF-TOKEN` header.

## Do not

- Read `result`, `msg` or `timestamp` outside `core/api/`.
- Add an `Authorization` header or read a cookie in JavaScript.
- Hardcode a host or port.
- Parse `timestamp`.
