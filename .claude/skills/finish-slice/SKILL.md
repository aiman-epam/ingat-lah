---
name: finish-slice
description: Use when a slice or feature in this repo is built and about to go to review. Covers proving the tests catch the new rules, the decisions entry, STATUS.md, the PR, the code review level, and merging main into stacked branches. Not for starting a slice.
---

# Finish a slice

Run these in order once the code works. Commit format, branch names and the PR template are in the `git-workflow` skill, so this file does not repeat them. For a docs-only or chore PR, steps 1 to 4 usually do not apply: update `STATUS.md`, open the PR, and skip the review if it only changes docs.

## 1. Prove the tests can fail
For every new rule and every fix, break the code on purpose, run the test, and watch it fail. Then put the code back.
- Copy the file aside first (`cp f /tmp/f.bak`) and restore with `cp`. Do not use `git checkout` on a file that holds uncommitted work.
- Check `git diff --stat` on that file afterwards: it should show only your real change.
- Write down what you broke and which test failed. It goes into the decisions entry and into "Testing?" in the PR.

## 2. Run the full build
`cd backend && ./mvnw -B -ntp verify`. Tests need Docker. Report the number of tests that pass.

## 3. Measure before adding an index or a query
Use a throwaway PostgreSQL 17 container with generated data, about 150,000 rows. Check the row counts for the user you test with before you read the plan, because a bad generator once gave the heaviest user no finished tasks. Remove the container afterwards. An index goes in only if the plan shows it is needed (see the `db-migration` skill).

## 4. Write the decisions entry
Add a section to `docs/decisions.md`, in the shape of the existing slices:
- What we built.
- Why these choices, as a table: topic, choice, why, alternatives considered.
- Known limits, and what was left on purpose.
- How it is tested, including what you broke to check the tests.

Short, plain sentences. State numbers with what they were measured on. A decision that spans slices or is hard to undo also gets an ADR in `docs/decisions/`.

## 5. Update STATUS.md
Follow the `git-workflow` skill's step "Before opening a PR". Keep the current-state section true: merged slices, endpoints, migrations, open PRs, test count. Move anything we tried and dropped into "Dead ends". Set the next step. Link issue numbers instead of repeating them.

## 6. Open the PR
- Put `Closes #N` in the body when you create the PR. Adding it after the merge does nothing.
- Push normally. If SSH fails in this shell, push over HTTPS:
  `git -c url."https://github.com/".insteadOf="git@github.com:" -c credential.helper='!gh auth git-credential' push -u origin <branch>`

## 7. Review the PR
Whether a PR gets a review depends on what it changes:
- Code, tests or behaviour: run `/code-review`, `low` by default.
- `medium` for auth and tokens, concurrency, migrations that move data, and anything that touches security.
- No review for a PR that only changes docs, CI config, issue templates or skills, when automated checks and a proof cover it (`actionlint`, SonarCloud, and a deliberate break for a gate). A CI change that touches permissions, secrets or third-party actions still gets one.
- When you skip it, say so under "Testing?" in the PR, with the reason.

Run `/code-review` with the full PR URL, not a bare number: a bare number once ran against the wrong branch.

For each finding, decide a severity and a verdict, then fix it or record why not in the decisions entry. A fix gets a test that fails without it. Push the fixes to the same branch.

Then post the report as a comment on the PR, in the format in `review-report.md` (a findings table sorted by severity, a few lines of verdict for each finding, the cost, and what was not covered). Do this for every PR that gets a review.

## 8. If the branch sits on another unmerged PR
After the parent PR is squash-merged:
1. `git fetch origin`, then compare: `git diff --stat origin/main origin/<parent-branch>`. Empty means main has exactly the parent's files.
2. `git merge origin/main`. If it conflicts only in files where your branch is a superset of main, keep your side.
3. If main has an edit your branch does not (someone changed a file in between), resolve that file by hand. A blanket `-X ours` would erase their edit.
4. After resolving, `git diff --stat origin/main HEAD` should list only this slice's files.

Never push to a branch whose PR has merged: GitHub deletes the head branch, and a push brings it back. Check in the same command as the push, so a merged PR stops it:
`[ "$(gh pr view <n> --json state --jq .state)" = OPEN ] && git push origin <branch>`

## 9. Report, then stop
Tell the user: the branch, the commits, the PR link, which decisions to review, what was left on purpose, and what the tests do not cover. The owner merges. Never merge into `main` yourself.

After the merge: `git fetch`, check that CI on `main` passes, and remove the worktree and local branch you created.
