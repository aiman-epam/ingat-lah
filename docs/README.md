# Documentation

Where to look, by what you want to know.

| File | What it holds | Read it when |
|---|---|---|
| [`api.md`](api.md) | The guide for client developers: the order of calls, the three cookies, the endpoints, the error table, and how to use Swagger UI with cookies | You are writing a client (the Angular app, a script) |
| [`decisions.md`](decisions.md) | One entry per slice and per CI topic: what was built, the choices in a table (choice, why, alternatives), the known limits, and how it was tested | You want to know why something is the way it is, or what else was considered |
| [`decisions/0001-protect-main-branch.md`](decisions/0001-protect-main-branch.md) | ADR-0001: the GitHub ruleset on `main`, squash-only merges, and the required checks | You are changing branch protection or CI checks |
| [`decisions/0002-task-history-personal-and-team.md`](decisions/0002-task-history-personal-and-team.md) | ADR-0002: personal history is a list of finished tasks, team history is a change log. Some details are marked as proposed | You are starting the teams slice (#8) |
| [`decisions/0003-teams-design.md`](decisions/0003-teams-design.md) | ADR-0003: teams, members, invite links, who can do what, and the timeline on the board. Settles most open questions of ADR-0002 | You are building any BE 7.x slice |
| [`decisions/0004-email-verification.md`](decisions/0004-email-verification.md) | ADR-0004: email verification, a register that answers the same for every email, and the 403 at login | You are changing register, login or anything that sends a link |
| [`issues-faced.md`](issues-faced.md) | The problems we hit, grouped by area: what happened, why, the fix, why that fix, and other options | Something breaks and you want to know if it has happened before |

Two other files live at the repository root:

- [`STATUS.md`](../STATUS.md): where the work stands now and what comes next. It changes with every slice, so read it first.
- [`CLAUDE.md`](../CLAUDE.md): the architecture and conventions, written for Claude Code but readable by anyone.

## Adding to the docs

- A new slice gets a section in `decisions.md`. A decision that spans slices or is hard to undo (the data model, security, branch policy) also gets an ADR in `decisions/`, numbered in order.
- A new problem and its fix go into `issues-faced.md`, under the area where it showed up.
- A new or changed endpoint is documented in the code (`@Operation`, `@ApiData`, `@Schema`), and `api.md` is updated if the client flow changes.
