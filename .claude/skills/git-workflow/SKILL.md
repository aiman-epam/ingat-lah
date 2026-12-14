---
name: git-workflow
description: Use whenever creating a branch, staging, committing, pushing, or opening a pull request in this repo, including updating STATUS.md at the end of a slice. Defines branch names, commit format, allowed types and scopes, and pre-commit checks.
---

# Git workflow

## Before any git action
1. Run `git status` and `git branch --show-current`.
2. If on `main` and about to change code, create a branch first.

## Commit format
`type(scope): short description`

- **type**: required, from the table below
- **scope**: optional. Only use: `auth`, `task`, `history`, `db`, `frontend`, `backend`. Skip it if the description is already clear.
- **description**: lowercase, imperative ("add" not "added"), no period, max 72 characters

## Types

| Type | When to use | Example |
|---|---|---|
| `feat` | New feature or behavior the user/app can do | `feat(auth): add jwt login endpoint` |
| `fix` | Bug fix | `fix(task): correct null pointer on empty title` |
| `chore` | Setup, config, dependencies. No app behavior change | `chore: add flyway dependency` |
| `refactor` | Restructure code, same behavior | `refactor(task): extract mapping logic to mapper` |
| `docs` | Documentation only | `docs: update readme setup instructions` |
| `test` | Add or fix tests only | `test(task): add unit tests for task service` |

Do not use `build`, `ci`, `style`, or `perf`. Use `chore` for build and dependency changes.

## Choosing the type
- Adds something the user or app can do? Use `feat`. Only helps development? Use `chore`.
- Something is broken and you correct it? Use `fix`. Already works and you only improve structure? Use `refactor`.
- Only touches `.md` files? Use `docs`. Only touches test files? Use `test`.

## Bad commits (never write these)
- `update`, `fixed stuff`, `wip`
- `feat: Added filter.` (capital, past tense, period)
- One commit mixing backend and frontend changes (unless inseparable)

## Branching
- `main` must always work. Never commit to it directly (except the first setup commit).
- Start from the latest main:
  `git switch main && git pull && git switch -c feat/task-filter`
- Name: `<type>/<short-kebab-description>`, matching the commit type. Lowercase, max 4 words.
- Allowed prefixes: `feat/`, `fix/`, `chore/`, `refactor/`, `docs/`, `test/`
- One branch = one purpose. Delete it after merge.
- Good: `feat/task-history`, `fix/jwt-expiry`
- Bad: `my-branch`, `update`, `Feat/Task_History`

## Never commit
- Secrets: `.env`, real DB passwords, the JWT secret
- Generated folders: `node_modules/`, `target/`, `dist/`, `.idea/`
- Nested repos: any `.git` folder inside `backend/` or `frontend/`

Before every commit, run `git diff --staged` and check the list above.

## Before opening a PR (end of a slice)
1. Update `STATUS.md`: current state, decisions with reasons, dead ends, next step. Link issue numbers, don't repeat them.
2. Commit it on the same branch: `docs: update status after <slice>`.
3. Run the `git diff --staged` check before committing it.

## Pull requests
- Push with `git push -u origin <branch>`.
- PR title follows the commit format.
- Keep each PR focused on one feature.
- After a code review, post the report as a PR comment (see `review-report.md` in the `finish-slice` skill).
- PR body uses this template:

  ## What?
  Net change in 1-3 sentences. Never just a ticket link.
  ## Why?
  The business or engineering goal.
  ## How?
  Only key design decisions. Don't repeat what the diff shows.
  ## Testing?
  Tests added, how it was verified, edge cases not covered.
  ## Screenshots (optional)
  UI before/after, or CLI output.
  ## Anything else?
  Tech debt, alternatives, follow-ups.

- Keep the description short. If it needs to be long, the PR is too big.

## Hard rules for Claude
- Never force push or rewrite pushed history.
- Never use `--no-verify`.
- Never merge into `main`. Ask the user to merge.
- If the type, scope, or branch name is unclear, ask first.
- After finishing, report the branch name and the commits made.
- Never open a PR without updating `STATUS.md` first.
