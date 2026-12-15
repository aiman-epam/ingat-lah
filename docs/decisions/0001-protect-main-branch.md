# ADR-0001: Protect the `main` branch with a GitHub ruleset

- **Status:** Accepted
- **Date:** 2026-12-09
- **Author:** Aiman Razak

## Context

`ingat-lah` is a solo project with a Spring Boot backend and an Angular frontend.
Even as a single developer, pushing directly to `main` makes it easy to:

- Accidentally push broken or unfinished work
- Lose history through force pushes or branch deletion
- End up with a messy, hard-to-read commit history

Working through pull requests also builds a habit that carries over to team projects
and gives a natural point to review changes before they land.

## Decision

Create a GitHub branch ruleset named **`protect-main`** targeting the `main` branch.

### Active rules

| Rule | Setting | Reason |
|---|---|---|
| Restrict deletions | Enabled | Prevents accidentally deleting `main` |
| Block force pushes | Enabled | Prevents rewriting or losing published history |
| Require a pull request before merging | Enabled, **0 approvals** | All changes go through a PR. Approvals are set to 0 because GitHub does not allow approving your own PR, so 1+ would block all merges |
| Require linear history | Enabled | Keeps `main` as a straight line of commits with no merge commits, making history easy to read and revert |

### Deferred rules

| Rule | Status | Reason |
|---|---|---|
| Require status checks to pass | **Not enabled yet** | No CI workflow exists yet. GitHub can only require checks that have run at least once, and requiring a non-existent check would block every PR |

### Additional settings

- **Bypass list:** Empty. Rules apply to the repository owner as well.
- **Merge methods:** Squash (and/or rebase). Merge commits are incompatible with
  "Require linear history".
- **"Require additional approval for unattributed Copilot PRs":** Enabled, but has no
  effect while required approvals is 0.

## Consequences

### Positive

- `main` always reflects intentional, reviewed changes
- History cannot be rewritten or deleted
- Clean, linear history works well with Conventional Commits
  (one squashed commit per PR, e.g. `feat: add reminder API (#12)`)
- Easy to add CI enforcement later without changing the workflow

### Negative

- Small changes (typos, docs) also require a branch and PR
- Until CI is added, nothing automatically verifies that a PR builds or passes tests.
  Manual checks are required before merging.

## Workflow

```bash
git switch -c <type>/<short-description>
# make changes
git commit -m "<type>: <description>"
git push -u origin <type>/<short-description>
gh pr create --fill
# review the diff, then squash and merge on GitHub
```

## Alternatives considered

| Option | Why not chosen |
|---|---|
| No protection | Too easy to break `main` or lose history |
| Classic branch protection rules | Rulesets are GitHub's newer approach, easier to manage and view |
| Require 1+ approvals | Impossible for a solo developer to satisfy |
| Add self to bypass list | Defeats the purpose. Rules would be easy to skip "just this once" |

## Follow-up

- [x] Add a GitHub Actions CI workflow for the backend (`./mvnw verify`), see Amendment 2026-12-13
- [ ] Add the frontend job (`ng lint`, `ng test`, `ng build`) when frontend work starts
- [x] Enable **Require status checks to pass**: done 2026-12-13 with `backend` and `SonarCloud Code Analysis`. `frontend` was added on 2026-12-15 (#53)
- [x] Restrict merge methods to squash only: done in the ruleset, see Amendment 2026-12-13
- [ ] Enable "Automatically delete head branches"
- [ ] Consider a tag ruleset (`v*`) when releases begin

## Amendment 2026-12-13

Facts checked against the live ruleset (`protect-main`), recorded here instead of rewriting the text above:

- **Linear history is enforced by squash-only merging, not by a separate rule.** The ruleset has three rules: `deletion`,
  `non_fast_forward` and `pull_request`. There is no `required_linear_history` rule. The `pull_request` rule only allows the
  `squash` merge method, so a PR cannot add a merge commit, and the effect is the same.
- **CI exists for the backend.** `.github/workflows/ci.yml` runs `./mvnw verify` as a job named `backend`. On 2026-12-13 the
  repository owner added the rule "Require status checks to pass" to the ruleset, with two checks: `backend` and
  `SonarCloud Code Analysis` (a SonarCloud app the owner added, not part of our workflow). The "require branches to be up to
  date" option is off (see `docs/decisions.md`, "CI for the backend").
- "Automatically delete head branches" is still off.

## References

- [GitHub Docs: About rulesets](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/about-rulesets)
