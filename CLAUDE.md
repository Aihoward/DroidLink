# DroidLink: instructions for every Claude session

Read these before changing anything, in this order:

1. `development/CURRENT_STATUS.md`: branch, commit, blockers, next action
2. `development/KNOWN_ISSUES.md`
3. `development/ROADMAP.md`
4. `development/TEST_RESULTS.md`: what has actually been run
5. `development/CHANGELOG.md`
6. For Friends work: `DROIDLINK_4.1_ARCHITECTURE.md`, `DROIDLINK_4.1_DATABASE_SCHEMA.md`, `DROIDLINK_4.1_SECURITY_REVIEW.md`
7. For voice chat: `development/v4.2/VOICE_CHAT.md`
8. For a release: `development/v4.1/STABLE_RELEASE.md`

Then run `git status -sb` and `git log --oneline -15`, and compare them with CURRENT_STATUS.
Update these files after each milestone and before ending a session.

## Fixed decisions (owner)

- Package `com.droidlink.app.stable`. Released: 4.1, code 49. In development: 4.2-alpha3, code 52, on `feat/v4.2-voice-chat`.
  Every build installs over the previous one and keeps user data.
- Sign only with the original 4.0 key. Never create a replacement. Never print, commit or copy credentials.
- No separate Ghost app and no public debug APK.
- Owner approval is required to publish, merge to main, deploy Firebase changes or change the billing plan.
- `main` holds the website and all of 4.1. Start new branches from it. Never push to it without approval.
- Room-code play must keep working without a Friends sign-in.
- Controller responsiveness comes before video quality. Preserve the Project Ghost latency work.
- No redesign, unrelated features or destructive Git operations.

## Voice chat rules

- Gameplay comes first. Voice code never runs on the main, game audio or controller threads, and never touches the game's
  WebRTC engine.
- The microphone opens only after the player's own action. Never save voice as on. Never log or store sound.
- Open the `droidlink-voice` channel only after `VOICE_CAP`. Raise `PLAY_VERSION` only for changes that break play with 4.1.

## Working rules

- Small commits. Run the tests after each change.
- Keep "implemented" separate from "verified". Never report a test that was not run.
- An API 36 source check is not an API 37 production build.
- `database.rules.json` is generated. Edit `tools/friend-rules-tests/rules.mjs` and regenerate.
- Test Friends only against the local emulators or an approved staging project.

## Checks

    ./gradlew :app:testDebugUnitTest :app:lintRelease :app:compileReleaseKotlin
    python3 -m pytest -q tools/voice-dsp-tests
    npm ci --prefix tools/friend-rules-tests
    npx --yes firebase-tools@16.0.1 emulators:exec --only database,auth --project demo-droidlink "npm test --prefix tools/friend-rules-tests"

Needs JDK 25, SDK 37 and NDK 27.0.12077973.
