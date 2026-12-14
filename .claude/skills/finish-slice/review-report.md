# The review report

After a `/code-review`, triage every finding, fix what should be fixed, then post one report as a comment on the PR. Post it once the fixes are pushed, so it already shows the verdicts and the commits. If more fixes follow, edit it:

    gh pr comment <number> --body-file report.md
    gh pr comment <number> --edit-last --body-file report.md

Write the report in plain, short sentences. The reviewer does not rate findings, so the severity is yours, and the report says so.

## Severity, and the order of the table

Sort the findings by severity, most serious first, and number them in that order.

| Marker | Level | Meaning |
|---|---|---|
| 🔴 | Major | Wrong behaviour, a security hole, data loss, or a test that passes while the thing is broken |
| 🟡 | Minor | Works today but will bite later: a drift risk, a weak assertion, misleading docs |
| ⚪ | Nit | Naming or tidiness, no effect on behaviour |

## Verdict of each finding

| Marker | Verdict | What it needs in the cell |
|---|---|---|
| ✅ | Fixed | the commit, what was done, and the proof (the test that failed when you broke it, or a note that there is none) |
| 📌 | Left on purpose | the reason, in a sentence or two |
| ❓ | Your call | the question, and what you would do |

## Overall verdict

✅ Merge, 🛠 Fix first (a Major is open), or 💬 Needs your call (a ❓ is open).

## The comment, in order

1. Title: `## Code review of #<n>: <PR title>`.
2. The overall verdict, then two small count tables: severity (🔴 🟡 ⚪) and verdict (✅ 📌 ❓).
3. Three lines: what was reviewed (the `/code-review` level and the commit, and the current head if it moved), the cost (tokens and time, from the review's usage line), and the tests (did the reviewer run them, and the result of your full build).
4. One sentence: whether the reviewer found a crash-level or functional bug, and that severity is your judgement.
5. The findings table, `#`, `Severity`, `Finding`, `Verdict`. In the Finding cell, a bold title, then `<br>`, then the file and what could go wrong. In the Verdict cell, the marker and verdict in bold, then one `<br>` line each for what was done and the proof.
6. A section called "Breaking it on purpose": the rules you broke and that a test caught.
7. A section called "Checked and fine": what the reviewer or you verified is correct.
8. A section called "Not covered": what nobody checked, such as the reviewer not running tests, the effort level, and anything tried in one environment only.
9. A `<sub>` legend for the three severity markers.

## Keep it readable

- Leave out a section that has nothing to say. A clean review has no findings table.
- Add a "For you to decide" line under the overall verdict only when a ❓ is open.
- The table gets cut off in a narrow window. Keep the Finding cell short, and when there are more than six findings, give each one a short block under the table instead of a long cell.
- Fold the "Breaking it on purpose" list when it is long.
- Do not paste raw reviewer output. Do not add severities or verdicts you did not decide.
