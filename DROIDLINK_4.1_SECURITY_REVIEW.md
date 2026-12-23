# DroidLink 4.1 · Security and operating limits

**Decision on 22 December 2026** · Continue isolated testing. Keep release Friends disabled. This review covers the candidate implementation, generated rules and emulator results. No production security certification is implied.

## Cost boundary

The signed-in [DroidLink console](https://console.firebase.google.com/project/droidlink-4142e/overview) displayed **Spark plan** for the project named in the Android resources. No billing account was linked and no plan change was made during this work. Current headroom, Auth provider settings and the deployed rule set have not been verified.

Firebase lists [Spark Realtime Database limits](https://firebase.google.com/pricing) of 100 simultaneous connections, 1 GB stored and 10 GB downloaded per month. Those limits are shared with existing room signaling if the two features run on the same database. [Spark quota exhaustion](https://firebase.google.com/docs/projects/billing/firebase-pricing-plans) can interrupt the affected product, including suspension for the rest of the month. This is the financial boundary while the project stays on Spark. A later switch to Blaze changes it. No client throttle can guarantee a project-wide bill on a metered plan.

This branch adds no paid services. Debug uses local Auth and Database emulators, with no external TURN credential request. Release excludes the Friends UI and social initialization. Normal release multiplayer retains its existing relay service. Its separate commercial terms and costs were outside the Firebase check. Do not link billing, enable paid providers, or run a production rollout as a response to an exhausted quota.

## Capacity model for planning

Assume one device per daily active user, 5% peak concurrency, 30 minutes foreground, 20 friends, two roster visits per day, two in-app events and zero pushes. A snapshot may carry multiple rows. Model 120 read results per user per day from 80 name/presence snapshots, 10 account/list/inbox results and 30 deltas or explicit actions. Budget 60 changed paths per day from 30 presence renewals, 10 lifecycle writes and 20 relationship, preference or invitation changes. An atomic write can change multiple paths. Use 16 KiB retained per account, 96 KiB daily downloaded per active user and 30 days per month. Assume retained accounts equal active users for this illustration.

| Daily active users | Peak connections | Read results/day | Changed paths/day | In-app events/day | Stored MB | Download GB/month |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 5 | 12,000 | 6,000 | 200 | 1.64 | 0.295 |
| 1,000 | 50 | 120,000 | 60,000 | 2,000 | 16.38 | 2.949 |
| 10,000 | 500 | 1,200,000 | 600,000 | 20,000 | 163.84 | 29.491 |

The 10,000-user case exceeds both simultaneous connections and monthly downloads. Neither smaller case guarantees adequate room for live signaling. Values are assumptions, with decimal MB and GB. The 1,000-link fixture verifies query bounds only. It cannot measure concurrent users, traffic or spend. [RTDB usage](https://firebase.google.com/docs/database/usage/billing) includes connection and encryption overhead. Reconnect bursts, old accounts, larger lists, multiple devices, abuse and SDP/ICE downloads can increase consumption. Media and TURN traffic are separate. Measure active connections, bytes, stored data, failed requests and baseline guest signaling with owner-approved tools before opening access.

## Controls and residual risk

| Area | Current protection | Remaining risk or test |
| --- | --- | --- |
| Identity | Firebase UID, explicit connection, optional email link, verification, reset, separate display name revision | Anonymous access can be lost after sign-out or uninstall. Email verification is offered and is not a condition of social use. Verify provider settings and recovery on real test devices. |
| Lookup | Exact case-sensitive UID or normalized handle, six-second ticket, 15-second matching read, no root listing | A permitted profile exposes its display name, handle, UID and revision. Repeated reads of the same permitted row and new anonymous identities can defeat aggregate traffic estimates. |
| Friendship | Mirrored atomic writes, endpoint checks, recipient acceptance, stale deletion guard, request opt-out, one send/minute and 20 per anchored day | Per-UID quotas cannot enforce a universal per-person limit. Multiple senders can still fill an inbox. Determine retention and abuse response before release. |
| Blocking | Server rejects both directions on future requests, lookup, visibility and invitations. Block removes links and both invite rows. | An existing WebRTC session may continue. Removing future social access does not tear down active gameplay. Guest rooms remain code-accessible. |
| Presence and alerts | Per-connection heartbeat, timeout, five latest devices, opt-out and quiet mode. Suppressed during active play. Latest 25 notifications per source, last 128 reviewed event keys per UID stored in app-private preferences. | Status is advisory. Disconnected users can briefly appear online. Reopen or refresh after a revoked permission. Older events can fall beyond the alert window. |
| Invitations | Fresh host, current relationship, instance nonce, indexed expiry, offer, role and version checks. Single-seat pointer, claim and consume in one write. 45-second recovery release binds to the prior owner token. | Eligible invitees can see the small claims list before joining. Claims include display names and joiner IDs. Publication needs review of this exposure, disclosure and simultaneous same-account disconnects. A missed recovery can need a new invitation. |
| Signaling | Protected RTDB sibling root, host-only offers, per-seat answers, candidate ownership, SDP and candidate size limits | Counts of candidate writes, new rooms, connections and accounts lack global caps. No automatic pruning service. Existing public guest grants still trust possession of a code. Never place sensitive data below them. |
| Device and logs | No credential writes into RTDB or profile storage. Avatars remain local. No background social permission added. | Audit legacy room and session logs before release. Synthetic accounts only in emulator logs. Do not publish raw logcat, Auth links or real identifiers. |

## Release gates

1. Validate actual provider configuration, approved staging rules, jurisdiction and data retention requirements, user deletion and account recovery. Review migrations on a backed-up copy. The [schema](DROIDLINK_4.1_DATABASE_SCHEMA.md) describes the offline preview.
2. Test abrupt host death, old disconnect callbacks, abusive churn, visibility changes, simultaneous devices, abandoned rooms and alert limits. Measure reduced access after blocking using clean clients.
3. Protect existing sessions when admission is suspended. Disable new enrollment and private starts, let active sessions drain, invalidate pending invitations and retain restrictive access to private records. Rehearse restoring the compatible client and original reviewed rules.
4. Use the [physical checklist](DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md) before a beta. No paid fallback or production rule deployment was authorized.

## Name search and open-room invitations, 23 December 2026

- Names are not unique. Results also show the @handle or Friend ID. A request still needs the other player's consent.
- A name can be found by any signed-in player who types its first two letters. Players can turn this off, and turning
  off friend requests has the same effect. One search every six seconds and ten results limit copying.
- A blocked player can still see the blocker's name in results. They cannot send a request, an invitation or read the
  profile. Closing this fully would need a trusted server.
- An invitation to an ordinary room proves that the room exists, not who hosts it. Only accepted friends can send one,
  and it carries nothing but a code that the friend could also send by chat.
