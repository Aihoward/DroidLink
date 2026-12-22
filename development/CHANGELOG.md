# Development changelog

## 22 December 2026: Claude takeover

Recovered 10 unpushed Codex commits and one uncommitted change set. Nothing was discarded.

| Commit | Change |
| --- | --- |
| `cc11b65` | Checkpoint of Codex's uncommitted `sparkPilot` work, unchanged |
| `1fcb9f0` | A late TURN reply can no longer create a second peer and stop the statistics |
| `b23a726` | The video line leaves "Measuring" after 15 seconds and shows decoded FPS |
| `d8dd33f` | Automatic recovery is available again after a minute of real playback |
| `1336b2e` | Enabling Friends no longer turns off the TURN relay |
| `64b6671` | A device clock up to five minutes slow can still join and connect |
| `41f7de5` | A brief signaling drop no longer makes the host close a working player |

## 22 December 2026: Codex, `a4abba7` to `5ffadcc`

Friends rebuilt with atomic relationships, account linking, private rooms, presence, alerts and
bounded queries. See `DROIDLINK_4.1_PROGRESS.md`.

## 19 to 22 December 2026: Codex, PR #16

First Friends version, bounded video recovery, capture-stop handling and quality adaptation.
