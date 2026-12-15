# ADR-0003: Teams: members, invite links, access rules and the task timeline

- **Status:** Accepted. The three points that were open at the end of the session were confirmed by the owner the same day
- **Date:** 2026-12-15
- **Author:** Aiman Razak
- **Issues:** #8 (BE 7.0 and its split), builds on ADR-0002
- **Implementation:** BE 7.0 to BE 7.3 are built (#8, #71, #72, #73)

## Context

Slices 3 to 6 built personal mode: only the owner sees a task. Teams add a shared board (a kanban with status columns,
see `docs/decisions.md`, "Working agreements") and a change log for team tasks (ADR-0002). This ADR settles the rules
that issue #8 left open, in one design session with the owner. The data model and the access rules are hard to undo,
which is why they are written down before any code.

## Decision

### Model

| Table | Holds |
|---|---|
| `teams` | `id`, `name`, `created_at`, `deleted_at` (soft delete) |
| `team_members` | `team_id`, `user_id`, `role` (`LEADER` or `MEMBER`), `joined_at`. Unique on (`team_id`, `user_id`). A partial unique index allows one `LEADER` per team |
| `team_invites` | `team_id`, `token_hash`, `expires_at`, `revoked_at`, `created_by`, `created_at` |
| `tasks.team_id` | Nullable. No `team_id` means a personal task. Set when the task is created and not changed afterwards |
| `tasks.assignee_id` | Becomes nullable: "unassigned" is a real state (see leaving a team) |
| `task_history` | As in ADR-0002, written for team tasks only |

The user who creates a team is its leader. Everyone else is a member.

### Access

| Rule | Detail |
|---|---|
| Personal task | Visible to its owner only, as today |
| Team task | Visible to every current member of its team. Not to the owner after they leave |
| Not allowed | Still 404, never 403 |
| Where | `TaskServiceImpl.findAccessibleTask` and `TaskSpecifications.visibleTo` only, as CLAUDE.md requires. Teams change these two places |
| Assignee of a team task | A current member (an owner who left is not one). Anyone else is a 400 |
| Search | Personal tasks plus tasks of the user's teams |
| Personal history list (#5) | Personal tasks only (`team_id IS NULL`), as ADR-0002 says. Finished team tasks show on the board and in the timeline |

### Who can do what on a team task

| Action | Who |
|---|---|
| See the task and its timeline | Every member |
| Change status (a drag on the board), priority, due date, title, description, assignee | Every member |
| Delete the task | The task owner (while still a member) or the leader |

Every change writes a history row naming who made it.

### Invite links

- One link per team. It carries a random token, and only its SHA-256 hash is stored (the same approach as refresh tokens).
  The leader sees the full link once, when it is created.
- Many people can use one link. It expires after 7 days. The leader can revoke it, and creating a new link kills the old one.
- Opening the link and clicking Join is a `POST`, so a link preview cannot join anyone. Joining twice changes nothing.
- An unknown, expired or revoked token all return the same 404, so valid tokens cannot be probed.

### Leaving, removing, handing over, deleting

- A member can leave. The leader cannot leave until they hand the team over or delete it.
- The leader can remove any member, and can promote one member to leader. The old leader becomes a member.
- A leaver's tasks stay on the board. A task assigned to them becomes unassigned, with an `ASSIGNED` history row. Their
  personal tasks are untouched. History rows stay, and the person can rejoin with a valid link.
- Only the leader deletes the team. It is a soft delete: members lose access at once, the invite stops working, the team's
  tasks and `task_history` rows stay in the database, and nobody can read them through the API. There is no undelete yet.

### The timeline on the board

- Each team task card has an info icon. Clicking it loads `GET /api/tasks/{id}/history` once, so the board list itself
  carries no history.
- **Every member sees the whole timeline and the durations.** There is no leader-only view. Tracking is open to the team,
  which also answers the "feels like surveillance" risk in ADR-0002.
- A personal task has no timeline: 404, and the card shows no icon.

### Measures (confirmed from ADR-0002)

- The measures describe the **last** `COMPLETED` row and belong to whoever held the task then, counted from the latest
  `ASSIGNED` row. Earlier completions of a reopened task stay in the timeline and are not scored.
- A measure that cannot be worked out is null, never zero or negative (for example `TODO` straight to `DONE`).
- A per-member summary is **not** in this slice. The rows already hold what it needs.

## Consequences

### Positive
- Access changes in two places, so personal mode and its tests keep working.
- A team keeps its data and its history when people come and go.

### Negative
- A leaver stays the `owner_id` of tasks they can no longer open. The owner clause in the delete rule only applies while they
  are a member, so the leader is the only one left who can delete those tasks.
- Any member can edit any field, including title and description. Mistakes are visible in the timeline but not blocked.
- A nullable `assignee_id` means code that assumed an assignee must handle null.
- The invite link is a bearer secret: anyone who has it can join until it expires or is revoked.

## Alternatives considered

| Option | Why not chosen |
|---|---|
| One invite per person (email invite) | Needs email sending and an invitee list. A link is enough for a training project |
| Reassign a leaver's tasks to the leader | Silently piles work on one person. Unassigned shows the gap |
| Delete a leaver's tasks | Loses the team's work and its history |
| Hard delete of a team | Cannot be undone, and breaks the "rows are never deleted" rule of the log |
| Leader-only timeline | The board shows an info icon on every card, and hidden tracking is worse than open tracking |
| Edit rights limited to owner and assignee | Slows a kanban board down. Leaders and members move cards all day |

## Points confirmed after the session

- **Time zone for "on time":** Malaysia time (`Asia/Kuala_Lumpur`), as ADR-0002 proposed.
- **A deleted task's timeline:** members get 404, like the task. The rows stay in the database for a later audit view.
- **Moving a personal task into a team:** not allowed in this slice. `team_id` is set at creation only.

## Follow-up

- [ ] Split #8 into BE 7.0 to BE 7.3 and write the issues
- [ ] Update ADR-0002's open questions to point here (done in this PR)

## References

- [ADR-0002](0002-task-history-personal-and-team.md) for the log columns, actions and measures
- Issue #8, and `STATUS.md` "Remaining slices" for the draft split
