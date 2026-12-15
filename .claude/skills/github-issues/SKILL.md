---
name: github-issues
description: Use when creating, editing, or retrofitting GitHub issues in this repo. Sets the title format and numbering, the labels, and the body headings, and says how to pick the next number.
---

# GitHub issues

Rules for every issue. They do not cover pull requests (see `git-workflow`). The body skeleton is in `template.md`.

## Title
`<PREFIX> <N.x>: <Verb> <what>`, under about 70 characters, verb first (Add, Fix, Refactor, Update).
- The prefix is the layer only: CI, CD, BE, FE. Use the digit zero, never the letter O.
- Each prefix has its own counter: BE 1.0, BE 2.0, FE 1.0. Never share a number across prefixes: there is no BE 7.0 together with FE 7.0.
- A new issue is N.0. A follow-up keeps its parent's number and bumps the decimal: BE 2.0, BE 2.1, BE 2.2. Always flat, never BE 2.1.1.
- A feature that spans BE and FE is two issues, each numbered in its own prefix, linked in Related.
- Domain and type go in labels, never in the prefix.

## Labels
Layer (always one): `backend`, `frontend`, `ci`, `cd`. Domain (one, if one fits): `auth`, `tasks`, `teams`, `history`.
Type (always one): `feature`, `bug`, `test`, `refactor`, `docs`, `chore` (setup, config, dependencies, hardening with no new behavior).
`epic` marks a tracking issue that is bigger than one PR on purpose. Check `gh label list` first. Do not invent labels.

## Body
Use `##` for every heading, in this order:
- Goal: 1-2 sentences that stay true forever. No status, no test counts.
- Scope: one line per feature, describing what. Keep a constraint only if it stops a wrong guess.
- Done when: `- [ ]` checkboxes, each one a testable behavior.
- Out of scope: what this issue deliberately does not cover.
- Technical notes (optional): inside `<details><summary>Details</summary>`. Link `docs/decisions.md` instead of copying it.
- Related: the branch name, a `Closes #N` reminder for the PR, and parent, follow-up or blocked-by issues.

A small issue (a typo, a one-line fix) has only Goal and Done when.
If you change the body structure, update .github/ISSUE_TEMPLATE/feature.yml too.

## Principles
- One issue is one PR that can be reviewed in under an hour. If it is bigger, split it.
- Write the issue before the code, as a contract. Status lives on the project board, not in the body.

## Pick the next number
1. Run `gh issue list --state all --search "BE in:title" --limit 100`. The search matches words anywhere in a title, so it can return other issues. For the real list use
   `gh issue list --state all --limit 200 --json number,title --jq '.[] | select(.title | startswith("BE ")) | .title'`.
2. Take the highest number for that prefix. A new issue is the next whole number with `.0`. A follow-up reuses its parent's number.

## Example
Title: `BE 2.0: Add task status endpoint` (labels: `backend`, `tasks`, `feature`)

    ## Goal
    Let a client set a task's status without sending the whole task.

    ## Scope
    - `PATCH /api/tasks/{id}/status` with `{"status": "..."}` returns the task
    - Same access rules as the other task endpoints

    ## Done when
    - [ ] The owner can set each of the three statuses, and `completedAt` follows
    - [ ] Another user's task and a deleted task give 404
    - [ ] A missing or unknown status gives 400

    ## Out of scope
    - Removing `PATCH /api/tasks/{id}/complete`

    ## Related
    - Branch: `feat/task-status-endpoint`
    - PR: `Closes #<this issue>`
    - Follow-up of: BE 1.0
