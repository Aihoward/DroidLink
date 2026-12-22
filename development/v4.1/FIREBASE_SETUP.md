# Live Firebase setup for Friends

**Done on 22 December 2026 with the owner's approval.** Steps 1 to 6 are complete, step 7 is still open.

- Plan: Spark. Billing was not touched.
- Previous live rules: `live-rules-backup-2026-12-22.json` in this folder. To roll back, publish that file.
- Anonymous and Email/Password sign-in are on. **Keep anonymous auto clean-up off:** it deletes accounts after
  30 days, and with them unlinked Friend IDs.
- Published rules: `database.rules.json` from commit `75e42a2`, SHA-256 `5b9d1aba8251db0d...`.
- Checked live: a temporary room was created, joined, signaled and deleted without sign-in, as 4.0 does.
  Signed-out access to friend data was denied. No test accounts were created.

The original steps follow.

Project `droidlink-4142e`. **Every step changes production and needs the owner's approval.**

1. Confirm the project is still on the Spark plan. Do not add billing.
2. Realtime Database, Rules: copy the current rules to a safe file. This is the rollback.
3. Compare them with `database.rules.json`. The `rooms` section must still allow six-digit codes without
   sign-in, because 4.0 players depend on it. Stop if live has rules this file does not know about.
4. Authentication: enable **Anonymous**. Enable **Email/Password** too, which account linking uses.
5. Publish `database.rules.json`.
6. Check right away that a 4.0 room code still hosts and joins. If not, restore the saved rules.
7. With two signed 4.1 installs: connect Friends, send and accept a request, invite, join, block.

Spark allows 100 simultaneous connections, shared by room codes and Friends.
See `DROIDLINK_4.1_SECURITY_REVIEW.md` for the capacity model.
