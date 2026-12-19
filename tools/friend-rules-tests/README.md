# Friends security rules tests

Use a local Firebase Realtime Database emulator, never production. From the repo root, start a local emulator with Firebase CLI (for example `firebase emulators:start --only database --project demo-droidlink`). In another terminal, run `cd tools/friend-rules-tests && npm install && npm test`.

The tests use synthetic user IDs and load the checked-in rules into the emulator. No app credentials are required. Run before deploying social rules.
