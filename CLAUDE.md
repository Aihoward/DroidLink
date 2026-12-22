# DroidLink: instructions for every Claude session

Read these before changing anything, in this order:

1. `development/CURRENT_STATUS.md`: branch, commit, blockers, next action
2. `development/KNOWN_ISSUES.md`
3. `development/ROADMAP.md`
4. `development/TEST_RESULTS.md`: what has actually been run
5. `development/CHANGELOG.md`
6. For Friends work: `DROIDLINK_4.1_ARCHITECTURE.md`, `DROIDLINK_4.1_DATABASE_SCHEMA.md`, `DROIDLINK_4.1_SECURITY_REVIEW.md`
7. For a release: `development/v4.1/STABLE_RELEASE.md`

Then run `git status -sb` and `git log --oneline -15`, and compare them with CURRENT_STATUS.
Update these files after each milestone and before ending a session.

## Fixed decisions (owner)

- Package `com.droidlink.app.stable`, version 4.1, code 48. It installs over 4.0 Stable and keeps user data.
- Sign only with the original 4.0 key. Never create a replacement. Never print, commit or copy credentials.
- No separate Ghost app and no public debug APK.
- Owner approval is required to publish, merge to main, deploy Firebase changes or change the billing plan.
- `main` holds the website and older app source. Do not develop from it.
- Room-code play must keep working without a Friends sign-in.
- Controller responsiveness comes before video quality. Preserve the Project Ghost latency work.
- No redesign, unrelated features or destructive Git operations.

## Working rules

- Small commits. Run the tests after each change.
- Keep "implemented" separate from "verified". Never report a test that was not run.
- An API 36 source check is not an API 37 production build.
- `database.rules.json` is generated. Edit `tools/friend-rules-tests/rules.mjs` and regenerate.
- Test Friends only against the local emulators or an approved staging project.

## Checks

    ./gradlew :app:testDebugUnitTest :app:lintRelease :app:compileReleaseKotlin
    npm ci --prefix tools/friend-rules-tests
    npx --yes firebase-tools@16.0.1 emulators:exec --only database,auth --project demo-droidlink "npm test --prefix tools/friend-rules-tests"

Needs JDK 25, SDK 37 and NDK 27.0.12077973.
