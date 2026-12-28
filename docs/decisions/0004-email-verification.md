# ADR-0004: Email verification and a register that does not leak

- **Status:** Accepted by the owner on 2026-12-28 (the login choice below)
- **Date:** 2026-12-28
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
3. **The link.** A 256-bit random token, stored as a SHA-256 hash, one per user, 24 hours, deleted when used. Used, expired
   and unknown are one 404. It travels in the body of `POST /api/auth/verify` and after `#` in the mailed URL.
4. **A waiting registration is replaced by the next one.** Same email while unverified: the new name and password win, the
   old link is deleted and a new one is always sent (even inside the cooldown), under the user row lock that `verify` also takes. Otherwise a stranger who registers someone's email
   would keep a password that works on the account the owner later verifies.
5. **No mail to a verified address, and a one minute gap between resends to a waiting one** (stored in the database), so
   resend cannot be used to fill someone's inbox. A replacing sign-up always sends, and the register limit per address bounds it.
6. **Accounts that exist at the migration (V15) count as verified.**

## Alternatives

- **Let unverified accounts in with personal tasks only** (the owner considered it). Rejected: every team path, the invite
  join and the reminder job would need a gate, one missed gate is a hole, and a stranger could use another person's
  address from the start. It can be added later by relaxing rule 2 and adding the gates, so this choice closes nothing.
- **The same 401 for an unverified login.** Safer, but a person with the right password cannot tell why they are refused.
- **Keep the first registration and ignore later ones.** Leaves the stranger's password on the account.
- **A "someone tried to sign up with your address" mail to verified accounts.** It needs its own throttle, and password
  reset does not exist yet to make the mail useful.

## Consequences

- Production needs `APP_FRONTEND_URL` (the link in the mail) and working mail settings. The deployment slice (#18) sets both.
- An unverified account holds its email until someone registers it again. Deleting old unverified accounts is not built.
- Rolling back one release is safe: V15 only adds a column and a table. The old app ignores them, and its new accounts
  would stay unverified for the next version.
- Whoever registers last holds the password until password reset exists. If a stranger registers an email after its owner,
  and the owner uses the stranger's link, the account has the stranger's password. It holds no data.
- Password reset and changing an email are not built and must reuse the same token design.
