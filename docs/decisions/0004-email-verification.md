# ADR-0004: Email verification and a register that does not leak

- **Status:** Accepted by the owner on 2026-12-28 (the login choice below)
- **Date:** 2026-12-28 (rules 3 to 5 changed the same day, after the owner's review: the password on verify and the mail cap)
- **Author:** Aiman Razak
- **Issues:** #115 (BE 8.0). Builds on #60 (login limits) and #123 (the mail sender)
- **Implementation:** BE 8.0 (#115)

## Context

`POST /api/auth/register` answered 409 for an email that had an account, so anyone could ask it which emails are
registered. The fix has to change what register says, and then nothing proves that the person who typed an email owns it,
so an email must be verified before the account is used. Both are hard to undo once people have accounts: they change the
data model, the login rule and what the API promises.

## Decision

1. **One answer.** Register returns 202 with no `data`, whether the email is free, waiting for its link, or taken. It runs
   BCrypt on every path and sends mail on another thread, so the status, the body and the time do not tell the cases apart.
2. **No login before the link is used.** `users.email_verified_at` is `NULL` until then. Login with the right password
   gives a 403 that says to verify. Login with a wrong password gives the usual 401, so the 403 is seen only by someone who
   knows the password. The check is in `AuthServiceImpl.login`, after the password check, because Spring's own
   `isEnabled()` check runs before the password and would answer the same way to a wrong password.
3. **The link, and the password to use it.** A 256-bit random token, stored as a SHA-256 hash, one row per user,
   24 hours, deleted when used. Used, expired, unknown, and a wrong password are one 404. `POST /api/auth/verify` takes the
   token and the password in the body (the token is also after `#` in the mailed URL, and the page asks for the password).
   The password must be the one the account holds now. A wrong password does not use the link up, and it counts against the
   login limit of that email (5 in 15 minutes, then a 429), so a link in the wrong hands cannot be used to guess it.
4. **A waiting registration is replaced by the next one, and the link dies with the old password.** Same email while
   unverified: the new name and password win, the token in the user's row is replaced by a new one, and it is mailed, in one
   transaction under the user row lock that `verify` also takes. Without the password check in rule 3, someone who registers
   second could get the owner to verify an account with the stranger's password. With it, the owner's own password does not
   match, and signing up again fixes it.
5. **At most 5 verification mails per address per hour, counted in the database** (in the row of rule 3: `send_count`,
   `window_started_at`, `last_sent_at`). At the cap a sign-up for a waiting address changes nothing: not the password, not
   the link, no mail. The cap is checked before anything is replaced. Resend has the same cap and also a one minute gap. A
   verified address gets no mail at all. So neither register nor resend can fill an inbox or churn a waiting account.
6. **Accounts that exist at the migration (V15) count as verified.**

## Alternatives

- **Let unverified accounts in with personal tasks only** (the owner considered it). Rejected: every team path, the invite
  join and the reminder job would need a gate, one missed gate is a hole, and a stranger could use another person's
  address from the start. It can be added later by relaxing rule 2 and adding the gates, so this choice closes nothing.
- **The same 401 for an unverified login.** Safer, but a person with the right password cannot tell why they are refused.
- **Keep the first registration and ignore later ones.** Leaves the stranger's password on the account.
- **Verify with the link only (no password).** The first version. A stranger who registers second makes the owner's link verify
  an account with the stranger's password. The password check closes it.
- **The mail cap in memory** (like the login limit of #60). Lost on restart and per instance. The row already exists, so the
  database costs nothing extra.
- **A "someone tried to sign up with your address" mail to verified accounts.** It needs its own throttle, and password
  reset does not exist yet to make the mail useful.

## Consequences

- Production needs `APP_FRONTEND_URL` (the link in the mail) and working mail settings. The deployment slice (#18) sets both.
- An unverified account holds its email until someone registers it again. Deleting old unverified accounts is not built.
- Rolling back one release is safe: V15 only adds a column and a table. The old app ignores them, and its new accounts
  would stay unverified for the next version.
- A stranger who registers an address five times in an hour caps it: the owner's own sign-up changes nothing until the hour
  ends. They can repeat it hourly. Password reset and a purge of accounts that never verify would reduce this.
- Password reset and changing an email are not built and must reuse the same token design.
