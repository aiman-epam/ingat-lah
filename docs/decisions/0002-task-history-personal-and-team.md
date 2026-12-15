# ADR-0002: Task history: finished-task list for personal tasks, change log for team tasks

- **Status:** Accepted for the split between personal and team history. Calculation details marked *proposed* and the
  open questions at the end are still to be confirmed before the teams slice
- **Date:** 2026-12-11
- **Author:** Aiman Razak
- **Issues:** #5 (personal history), #8 (teams and team history)
- **Implementation:** personal history is built (slice 5, #5). Team history is built in BE 7.3 (#73), see `docs/decisions.md`, "The team task timeline"

## Context

The first project brief asked for a `task_history` table (task id, changed by, action, field, old value,
new value, timestamp), written on every create, update, assign, complete and delete, and a way to "view task
history".

While planning slice 5 it turned out that "task history" meant two different things:

1. **What the user wants to look at:** a list of the tasks they have already finished.
2. **What a team leader wants to measure:** how fast a teammate works on a task, a kind of performance check.
   This needs a record of *when* each state change happened, not just the current state.

Other facts that shape the decision:

- Ingat-lah has two modes. **Personal mode** (built first): every user manages their own tasks, and only the
  owner sees them. **Team mode** (later): a task can optionally belong to a team (`team_id`, nullable), and
  personal tasks stay private even after teams exist.
- Tasks are soft-deleted (`deleted_at`) and hidden from every query (see `docs/decisions.md`, slice 3, which arrives with PRs #10 to #12).
- `completed_at` is already a column on `tasks`. Tasks also have an optional `due_date`.

## Decision

Personal tasks and team tasks get **different** kinds of history.

### Personal tasks: a read-only list of finished tasks

- `GET /api/tasks/history` returns the current user's tasks with status `DONE`, newest completion first
  (`completedAt` descending), paginated, in the same paged shape as the search endpoint (#4).
- It reuses the search slice: the same "which tasks can this user see" Specification, paging and sort
  whitelist, with `status = DONE` fixed.
- **Once teams exist, it is limited to personal tasks (`team_id IS NULL`).** The visibility Specification will also
  return team tasks, so the history endpoint adds this condition itself. Finished team tasks are seen on the team board
  and in the team timelines, so a leader's work does not show up in a member's personal history.
- **No `task_history` table and no extra writes.** The history is just a view over the `tasks` table.
  Any change to `DONE` puts a task in the list: `PATCH /api/tasks/{id}/complete`, or `PUT` with `status: DONE`. Both go
  through `Task.changeStatus()`, so `completedAt` is set the same way.
- A finished task that is later **deleted does not show**. The row stays in the database, but the API treats it
  as gone, the same as everywhere else.
- A task moved back to `TODO` or `IN_PROGRESS` **leaves** the list, because history means "tasks that are `DONE`
  now".

### Team tasks: the `task_history` table, a full change log

- The table comes back **in the teams migration**, and is written **only for tasks that have a `team_id`**.
  A personal task writes nothing.
- For a team task, the service records **every state change** as one row:

  | Column | Meaning |
  |---|---|
  | `id` | UUID v7 |
  | `task_id` | The task (a plain UUID column, not a link to the `Task` entity, because Hibernate hides soft-deleted tasks) |
  | `team_id` | The team, copied onto the row so a leader's queries need no join |
  | `changed_by` | The user who made the change |
  | `action` | `CREATED`, `ASSIGNED`, `STATUS_CHANGED`, `UPDATED`, `COMPLETED`, `DELETED` |
  | `field` | The field that changed (e.g. `status`, `assignee`, `priority`, `dueDate`) |
  | `old_value`, `new_value` | Before and after, as text |
  | `created_at` | When it happened (UTC) |

- A change to `DONE` is recorded as `COMPLETED` (not also as `STATUS_CHANGED`). Every other status change,
  including reopening a finished task, is `STATUS_CHANGED`. On update, one row is written per changed field.
  A change that changes nothing, such as completing an already completed task, writes no row.
- Rows are written in the **service layer, in the same transaction** as the task change, so a rolled-back
  change leaves no row. Rows are **append-only**: never updated or deleted, and they stay after the task is
  soft-deleted.
- **Purpose: performance.** The team owner (the leader) can see how fast a teammate works. Durations are
  worked out from the rows:

  | Measure | How it is calculated |
  |---|---|
  | Time to start | first move to `IN_PROGRESS` minus the latest `ASSIGNED` row (or `CREATED` if never assigned) |
  | Time to finish | `COMPLETED` minus the first move to `IN_PROGRESS` |
  | Lead time | `COMPLETED` minus `CREATED` |
  | On time | the completion date is on or before `due_date` |

- **Rules for incomplete data** (*proposed*). A measure that cannot be worked out is **null**, never zero or negative:
  - The measures describe the **last** `COMPLETED` row, and look back from it. Earlier completions of a reopened task stay
    in the timeline but are not scored.
  - "Time to start" is the first move to `IN_PROGRESS` **after** the latest `ASSIGNED` row (or `CREATED`) that came before
    that `COMPLETED`. A task moved straight from `TODO` to `DONE` has no such move, so time to start and time to finish
    are null. Lead time and on-time still work.
  - A reassignment starts a new stretch, so the measures belong to whoever held the task at the last `COMPLETED`.
  - "On time" compares the completion **date in Malaysia time** (`Asia/Kuala_Lumpur`, the zone of the API's response
    timestamp) with `due_date`. One zone for the whole app keeps it simple. A per-team zone could replace it.
- `GET /api/tasks/{id}/history` returns a team task's timeline with these durations. For a personal task it
  returns 404, because nothing is recorded.
- The person who creates a team is its owner and leader. Everyone else is a member.

### Example (illustrative)

A team task due on Wednesday, assigned to Bob:

| When | Action | Field | Old | New | By |
|---|---|---|---|---|---|
| Mon 09:00 | `CREATED` | | | | Leader |
| Mon 09:00 | `ASSIGNED` | assignee | | Bob | Leader |
| Mon 10:30 | `STATUS_CHANGED` | status | `TODO` | `IN_PROGRESS` | Bob |
| Tue 15:30 | `COMPLETED` | status | `IN_PROGRESS` | `DONE` | Bob |

Time to start 1 h 30 min, time to finish 29 h, lead time 30 h 30 min, finished before the due date.

### Side by side

| | Personal task | Team task |
|---|---|---|
| History table written | No | Yes, every state change |
| What the user can view | List of their finished tasks | A timeline per task (see open questions for who) |
| Who it is for | The task's owner | The team leader |
| Deleted task | Disappears from the list | Rows stay, task hidden as usual |
| Reopened task | Leaves the list | A `STATUS_CHANGED` row, kept forever |
| Endpoint | `GET /api/tasks/history` | `GET /api/tasks/{id}/history` |
| Built in | Slice 5 (#5) | Teams slice (#8) |

## Consequences

### Positive

- Personal mode stays simple: no table, no extra writes, one read-only endpoint that matches what the user asked
  for.
- Team mode gets what it needs for performance numbers: timestamps for every transition, who did it, and the
  history of reassignments.
- Because rows are append-only and written in the same transaction, the log can be trusted.
- The due date field now has a clear second purpose: measuring on-time completion.

### Negative

- Two mechanisms to maintain: a view for personal tasks and a log for team tasks.
- Every write path for team tasks must record history. A path that forgets leaves a gap in the log. To reduce
  this risk, writing goes through one recorder class that the task service calls, and tests cover every write
  path.
- Personal history cannot answer "when was this reopened" or "when did I start it".
- Tracking how fast people work has a human cost: it can feel like surveillance if members don't know about it.
- The log grows with every change to a team task. It is small per row, but there is no cleanup.

## Alternatives considered

| Option | Why not chosen |
|---|---|
| History table for all tasks (the first brief) | Personal users only want the finished list. It would add a write on every change with nobody reading the rows |
| Finished-task list for everyone, no table at all | Cannot measure how long a teammate took, or the steps between |
| Add `started_at` (and keep `completed_at`) on `tasks`, no table | Cheap, and gives time to finish. But it loses reopening, reassignments and who made each change, and cannot be extended to "every state change" |
| Hibernate Envers (automatic audit tables) | Stores full snapshots of the entity, not field-level rows, so durations need more work. Ties the log to Hibernate, and audits personal tasks too unless filtered |
| Database triggers | Cannot know which user made the change, and hides logic from the code |
| Record history in an event listener after commit | History could be lost if the app stops between commit and write. The service-layer write in the same transaction cannot |
| Separate `completed_tasks` archive table for personal history | Duplicates data already in `tasks`, and has to be kept in sync |

## Open questions

Most of these were settled on 2026-12-15 in [ADR-0003](0003-teams-design.md): members see the whole timeline, the
measures belong to whoever held the task at the last `COMPLETED`, only the last `COMPLETED` is scored, the personal list
excludes team tasks, and the per-member summary is later. The time zone, a deleted task's timeline and moving a personal
task into a team were settled there too.

Original list:

- Can a **member** read the timeline of their own team tasks, or only the leader? (Letting them makes the
  tracking transparent.)
- When a task is **reassigned**, whose time counts? Proposal: each person's time is the stretch they held it,
  taken from the `ASSIGNED` rows.
- Does a task **reopened** after `DONE` start a new work cycle?
- **Time zone for "on time"**: `due_date` is a calendar date and timestamps are UTC instants. This ADR proposes Malaysia
  time (see the rules above). Confirm it, or choose a per-team zone.
- Does the **personal history list exclude team tasks**? This ADR says yes (`team_id IS NULL`). Confirm.
- A **per-member summary** (average time to finish, share finished on time): in the teams slice, or later? The
  per-task timeline is enough to start.
- Does the leader still see the timeline of a **deleted** team task?
- Can a **personal task be moved into a team**, and does history start at that point?

## Follow-up

- [ ] Build the personal history list (#5), after the search slice (#4)
- [ ] Settle the open questions, then build the team table and timeline with the teams slice (#8)
- [ ] Add the Flyway migration for `task_history` in the teams migration, not before
- [x] Fix the slice 3 soft-delete wording in `docs/decisions.md`, which said soft delete exists so that history stays
      readable (done in PR #12)
- [ ] Update `docs/decisions.md` when each part is built

## References

- Issues #3 (task CRUD and soft delete), #4 (search), #5 (personal history), #8 (teams)
- `docs/decisions.md`, section "Slice 3: Task CRUD (personal tasks)" (arrives on `main` with PRs #10 to #12)
- [ADR-0001: Protect the main branch](0001-protect-main-branch.md) for the format used here
