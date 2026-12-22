# Local Friends checks

Use the repository root, Node 22.13 or newer and JDK 25. The suite resets the isolated Realtime Database between cases and creates synthetic users. Never point it at live services. The checked-in emulator configuration binds only to loopback.

```sh
npm ci --prefix tools/friend-rules-tests
npx --yes firebase-tools@16.0.1 emulators:exec --only database,auth --project demo-droidlink "npm test --prefix tools/friend-rules-tests"
```

Edit `tools/friend-rules-tests/rules.mjs` and run `node tools/friend-rules-tests/rules.mjs` to regenerate `database.rules.json`. The suite checks for drift. Denied writes in negative tests are expected. `migration.mjs` transforms in-memory fixtures for review only. There is no deployment command or admin key.

## Android checks

Use a clean disposable Android emulator with no other attached device. Debug retains the stable package ID and cannot upgrade a signed stable install. Never remove a user's installation to make room. Tests use generated users and synthetic SDP, without screen capture or a live relay. Start with a fresh Auth and database emulator for each run.

```sh
adb devices
adb reverse tcp:9000 tcp:9000
adb reverse tcp:9099 tcp:9099
npx --yes firebase-tools@16.0.1 emulators:exec --only database,auth --project demo-droidlink "./gradlew --console=plain :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.droidlink.app.FriendsSmokeTest,com.droidlink.app.FriendsRoomTest"
```

Use the class filter. Other integration probes have different prerequisites. For interactive local development keep both emulators running with `npx --yes firebase-tools@16.0.1 emulators:start --only database,auth --project demo-droidlink`. Use synthetic accounts only. The debug app deliberately skips the external TURN worker. See the [test report](../../DROIDLINK_4.1_TEST_REPORT.md).
