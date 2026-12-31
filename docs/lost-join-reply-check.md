# Check a lost matchmaking join reply on a device

From your session's Cute worktree on a Mac, install the service dependencies and run either check. Use Node 24.15 or newer within major 24, Python 3, OpenSSL, full Xcode with a compatible iOS simulator runtime, or Android Studio's JBR and the existing `cute-api36` AVD, as appropriate. Ask the product owner if the required runtime or AVD is missing.

```sh
(cd server && npm ci)
DEVELOPER_DIR=/path/to/Xcode.app/Contents/Developer scripts/check-lost-join ios
scripts/check-lost-join android
```

Use `CUTE_NODE=/absolute/path/to/node` if Node 24 is not first on `PATH`. iOS defaults to an iPhone 17 and the newest compatible installed iOS runtime; use `CUTE_IOS_DEVICE` and `CUTE_IOS_RUNTIME` to select other `simctl` identifiers. Android uses `ANDROID_HOME` or `~/Library/Android/sdk`. Append `--full-suite` to also run the platform's normal tests (plus Android ktlint and lint); private-fixture tests other than this scenario remain opt-in. Run the service suite separately with `npm test` in `server/`.

## Google client configuration

Both apps sign in with Google against the check's local service, which verifies the ID token audience. Set the same Google **web** OAuth client ID in all three places before running:

- `CUTE_GOOGLE_CLIENT_ID` in the environment of `scripts/check-lost-join`; the runner preflight and `server/test-support/run-lost-join-service.ts` fail fast when it is missing.
- `GID_SERVER_CLIENT_ID` in `ios/Config/Local.xcconfig` (copy `Local.xcconfig.example`), the web client ID the iOS app requests its Google ID token for.
- `cuteGoogleWebClientId` in a local `android/gradle.properties`, or `CUTE_GOOGLE_WEB_CLIENT_ID` in the environment, the web client ID the Android build uses for its Google ID token audience.

If any of these is missing or they do not match, app sign-in fails with `401 invalidCredential` before matchmaking starts.

The Android check also needs a Google account already on the `cute-api36` AVD. It runs on a read-only copy with no window, so nobody can sign in during the run, and without an account it stops at “Couldn’t sign in with Google. Try again.” before any request reaches the service.

## What it checks

Both apps navigate from Home, sign in with Google, choose a name and start real matchmaking over verified HTTPS. The proxy forwards sign-in and the Player join to this worktree's real service over HTTPS, reads the full successful join reply after commit, then closes the app connection without delivering that reply. The device check must show the unconfirmed state, offer Retry and not show a waiting game. iOS taps Retry, then terminates and relaunches the app to resume the game; Android taps Retry, then recreates the activity. Both must show the confirmed waiting game with **Cancel waiting** visible.

After the UI check, the proxy verifies that the app retried with the identical Player authorization and join fields, got the original seat, game and revision, and successfully read that game with the recovered Player token. The service suite separately checks a fresh peer taking the opposite Seat in that game and another Player starting a new waiting game, never a duplicate waiter. Only the outcome and counts are recorded; tokens, game IDs, and raw HTTP messages aren't evidence. This is the lost-join check, not a way to inject other races, a substitute for both apps playing together, or a check of physical-device networking or spoken VoiceOver/TalkBack.

## Isolation and diagnosis

Each command creates its own short-lived CA, service and proxy that answer this Mac only on free ports, stored data, and new test device. The service is the real one in Workers' runtime, started through its [test-only entry](../server/README.md#instances-for-checks) with Google's own keys. iOS installs the public CA into that simulator's trust store. Android forwards the emulator's loopback port with `adb reverse` on its own serial and trusts the public CA using a generated debug-only network security resource. Normal debug builds still use the ordinary playtest configuration; release builds do not take the generated resource. Neither path disables certificate or hostname verification. Android boots without snapshots and removes any inherited Cute installation on its read-only instance before installing the test build. Its test-specific build output is temporary. Neither command changes the user's playtest data, app data, certificates, or devices.

The runner prints a private evidence directory under `~/Library/Caches/cute/evidence/lost-join/` (override its parent with `CUTE_LOST_JOIN_EVIDENCE`). `stages.log` identifies the failing step, `service.log` records redacted commit/retry events, and platform logs and the iOS result bundle carry native test diagnostics. Keep those diagnostics local; share only redacted summaries. No keys or stored data are kept as evidence. On success, failure, or Ctrl-C, the runner deletes its simulator or stops only the emulator process it started, closes its service, and removes the temporary files in the worktree. It leaves the shared emulator base, the ADB server, and Gradle daemons alone. Use separate worktrees for concurrent sessions. A forced kill or machine crash can prevent cleanup; remove only the resources identified by that run, never all booted devices or other processes.
