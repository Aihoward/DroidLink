# DroidLink 4.1 · Realtime Database schema

**Local candidate · 22 December 2026** · Source of truth in `tools/friend-rules-tests/rules.mjs` and generated `database.rules.json`. The local Android and Node tests use `demo-droidlink`. No live rules were changed.

## Identity and relationships

All social IDs are Firebase Auth UIDs matching `[A-Za-z0-9_-]{20,128}`. Server timestamps use milliseconds. A copyable UID is a public identifier. Email, credentials and verification status stay with Auth. Avatars stay in the existing app files.

| Path | Stored fields or value | Contract |
| --- | --- | --- |
| `friendProfiles/{uid}` | `displayName`, `revision`, optional `handle` | Owner writes. Name length 1–24. Changes increment revision. A connected peer or the holder of a permitted exact lookup can read. |
| `friendHandles/{handle}` | UID | Lowercase letter followed by 2–19 lowercase letters, digits or underscores. First claim wins. Both sides of reservation must match. |
| `friendPrefs/{uid}/{setting}` | Boolean | Owner only. Settings cover `requests`, `invites`, `visible`, `quiet`, `requestAlerts`, `inviteAlerts` and `acceptAlerts`. Missing keys default on except quiet. |
| `friendSearch/{uid}` | `term, at` | One current exact ID, @handle, or `~` plus the lower-case start of a name. A different lookup takes a new ticket. Six-second cooldown, 15-second read window. |
| `friendDirectory/{uid}` | `name, key`, optional `handle` | Name search. The owner writes it, it must match their profile, and it is refused while friend requests or name search are off. Reads need a matching `friendSearch` ticket, return at most 10 entries that start with the ticket text, and cannot list everything. |
| `friendSends/{uid}` | `peer, at, since, count` | One request per minute and 20 in an anchored 24-hour window. The owner cannot reset by deleting the ticket or canceling a request. |
| `friendLinks/{uid}/{peer}` | `sender, recipient, status, createdAt, updatedAt` | Two mirrors of the same pending or accepted relationship. The authenticated recipient accepts. Query by key with at most 26 records or by indexed `updatedAt` for the 25 latest. |
| `friendRemovals/{uid}` | `peer, status, createdAt, at` | Guards against a stale cancel, decline or removal deleting a successor. |
| `friendBlocks/{uid}/{peer}` | `true` | Private. Blocking clears both mirrors and both invitations. Unblocking deletes only the block. Same key pagination as roster. |
| `friendPresence/{uid}/{connection}` | `state, at` | Per-connection UUID. Listener reads up to five latest rows by indexed `at`. Only the owner or an accepted unblocked friend with visibility can read. |

Send creates both rows and the sender counter in one `updateChildren`. Accept updates both statuses and timestamps in one call. Removal clears both rows and invitations with a matching guard. A block clears the same data in the operation setting the block. RTDB rules compare the proposed root reached via `newData.parent()` with the existing `root`. Checks for deletions live in write conditions because removed values bypass validation.

## Room and invitation contract

| Path | Purpose and access |
| --- | --- |
| `rooms/{code}` | Existing guest grant for a known six-digit key. The generator issues 100000–999999. The database root listing is closed. This tree has no protected data. |
| `friendRooms/{code}/meta` | Create-only host UID, random `instance`, `createdAt`, `appVersion` and `protocolVersion`. Codes have a leading zero. Any signed-in user may delete a room over two hours old that has no live host. |
| `friendRooms/{code}/live` | Host heartbeat every 60 seconds, cleared when the host disconnects. New admission requires freshness within 150 seconds and room age under two hours. |
| `friendInvites/{recipient}/{sender}` | `roomCode, instance, createdAt` (private codes start with 0, ordinary room codes do not) plus optional `joined` and recovery markers. Inbox reads the newest 25 by indexed `createdAt`. Sender and recipient may close the row. |
| `friendInviteRate/{sender}` | One `peer, at` ticket per successful send. Minimum six seconds per sender. |
| `friendSeats/{uid}` | Private `code, slot, joinerId`. Points to one current protected claim. A stale pointer without its original claim may be replaced. |
| `friendRooms/{code}/claims/{slot}` | `uid, joinerId, claimedAt, inviteAt, displayName, appVersion, protocolVersion`. Only slots 2, 3 and 4. Host and eligible invitees can inspect occupancy. |
| `friendRooms/{code}/slots/{slot}` | Existing `offer`, `answer`, `hostCandidates` and `clientCandidates` shape. Host supplies offer and host candidates. Current occupant supplies answer and client candidates. Host clears signaling. |

**Accept.** A host must have at least one offered, unclaimed seat to send. A send never reserves it. Acceptance requires a matching unconsumed invite under 120 seconds old, compatible versions, a current host, friendship and permitted preferences. Atomically set the free claim, the private seat and `joined=true`. A collision can retry a different available slot. A room code by itself cannot authorize a protected claim.

**Recovery.** The existing recovery path can release a matching seat and record `recoverAt` plus its old `recoverToken` in the same operation. One replacement within 45 seconds clears both markers. Normal leave and cancellation issue no recovery permission. After a dropped connection the `friendSeats` pointer remains, and it lets the same player claim again while the host is live, the friendship stands and the invitation is unchanged. Leaving deletes the pointer.

**Retention.** Expiration removes UI visibility and authorization. It does not collect every old database row. Tickets overwrite per owner. Invitations overwrite per ordered pair. Disconnect hooks clean active sessions when registered. An approved retention plan for orphaned rooms, stale rows, inactive anonymous IDs and permanent names is still required.

## Upgrade review

4.0 stores profiles locally. Existing local files, profile preferences and guest codes keep their paths. The prior 4.1 PR used `friendRequests` with directional keys and numeric presence. The candidate closes the old request tree. `tools/friend-rules-tests/migration.mjs` provides an offline review using only supplied objects. It preserves existing IDs and names, adds missing revisions, derives endpoints from fields and skips conflicts, blocks and malformed records. Import time is synthetic. It never transfers old invites, presence or signaling. It cannot contact Firebase.

Before any live change, inventory real records and rule differences with permission, back them up, reconcile rejected rows and old client compatibility, prevent stale alerts, rehearse rollback on isolated data and retest denial cases. Do not apply the candidate file wholesale to a live database.
