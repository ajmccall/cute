# Android online playtest checkpoint

This is a **debug-only test-build checkpoint** for the current Player sign-in online flow: Google sign-in, choosing a name, and playing or resuming the signed-in Player's game and matchmaking requests. It is not an invite flow, and no game ID, seat colour or credential is pasted into the app. The service creates a Player only after Google sign-in and name confirmation. A passing fixture or emulator test is not a real Google or two-phone checkpoint. Real Google sign-in, live service checks and both-phone evidence need operator configuration and a Google account on the device; without them those checks cannot run and are operator-blocked.

## Prerequisites

- Android Studio's bundled JetBrains Runtime and a device of your own: an emulator instance on its own port with `ANDROID_SERIAL` set (Android rule 8.8), or a dedicated physical test phone with USB debugging enabled. Never address another session's device.
- The local service started from this worktree as [the operator instructions](../server/README.md) describe. Use a **fresh, empty SQLite database** ([Stored data](../server/README.md#stored-data)): there is no migration from earlier versions and no provisioning, invite or seat-script step. Set `--google-client-id` to the same web OAuth client ID the app uses. Create the dedicated local CA and a server certificate whose SAN matches the `https://<host>:<port>` the app will use. Keep the database, CA private key, server key and tokens private.
- The **web** Google OAuth client ID, configured at build time without committing it. Set the Gradle property `cuteGoogleWebClientId` in a local `~/.gradle/gradle.properties` or pass `-PcuteGoogleWebClientId=...`, or set the `CUTE_GOOGLE_WEB_CLIENT_ID` environment variable. The build writes it to `BuildConfig.GOOGLE_WEB_CLIENT_ID`; an unconfigured build leaves it blank, so Sign in with Google fails with “Couldn’t sign in with Google. Try again.” The Android OAuth client is registered against package `md.alasdair.cute` and the signing certificate's SHA-1 (the debug keystore by default). Do not put the client ID, tokens or Google account details in the repository, logs or reports.
- Only the dedicated CA **certificate** for the phone, not its private key. For an untrusted-CA check, remove any earlier installation of that CA first; do not remove other trust anchors.

## Build and point the debug app at the service

From this worktree, select the device explicitly and build with the project's JBR and the web client ID:

```sh
export ANDROID_SERIAL='emulator-<port>' # or the physical phone's serial
export JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
export CUTE_GOOGLE_WEB_CLIENT_ID='<web OAuth client ID>'
(cd android && ./gradlew -Dorg.gradle.java.home="$JAVA_HOME" assembleDebug)
adb -s "$ANDROID_SERIAL" install -r android/app/build/outputs/apk/debug/app-debug.apk
```

The debug build reads its HTTPS service address from the app-private file `files/online-endpoint.json`, containing only `{"baseUrl":"https://<host>:8443"}`. The host and port must match the server certificate's SAN. Stream the file into the sandbox with mode 600 rather than shared storage:

```sh
umask 077
ENDPOINT=$(mktemp -t cute-android-endpoint)
printf '{"baseUrl":"%s"}\n' 'https://192.0.2.10:8443' > "$ENDPOINT"
adb -s "$ANDROID_SERIAL" shell "run-as md.alasdair.cute sh -c 'umask 077; mkdir -p files; cat > files/online-endpoint.json'" < "$ENDPOINT"
rm -f "$ENDPOINT"
```

The endpoint file contains no Player token, name or credential. A release build has no server address and cannot import this debug configuration.

## Debug-only CA trust

The debug manifest sets `allowBackup="false"` and uses `src/debug/res/xml/playtest_network_security.xml`. Its `<debug-overrides>` trusts the Android **user** CA store in addition to system CAs, only in debug builds. It does not disable TLS certificate or hostname verification. The release build has no override. Install the dedicated CA in the phone's user CA store through Android Settings (Security & privacy → More security settings → Encryption & credentials → Install a certificate → CA certificate; exact labels vary). Android target 36 needs no later local-network runtime permission; `adb reverse` is not needed on the same Wi-Fi.

Before installing the CA, opening **Online play → Sign in with Google** with a configured client ID must fail to reach the service (“Couldn’t reach the online game service.”) rather than sign in or join. After installing the CA, the same flow can reach the service: Google returns an ID token, the service verifies it and returns a Player token, and the app opens **Choose your name** on first sign-in. An unexpected success before trusting the CA means the CA is already trusted or the setup differs; stop and investigate. Never disable certificate checking.

## Secure storage and Player scope

The current app stores the signed-in Player, any pending join or cancellation, and any unresolved action in `noBackupFilesDir` as AES-GCM records encrypted with Android Keystore keys (`cute-player-sign-in`, `cute-player-request`, `cute-player-action`). A damaged or unreadable record is kept and reported rather than overwritten or deleted. There is no migration from the old installation, seat-credential, invite or plaintext records; start with a fresh install and a fresh, empty database.

The Google ID token's `sub` is read locally as the stable Player key and saved with the sign-in. Pending join, cancellation and action records are scoped to that key, not to the ephemeral Player token. A newer sign-in for the same Player keeps their pending records and sends them with the current token; a different Player's sign-in clears the old Player's pending records and never shows or replays them. Sign-out and a confirmed invalid sign-in clear the local sign-in but keep pending records scoped to that Player so another Player never sees them. The app sends the current Player token as `Authorization: Bearer` on every online route.

The release build keeps the saved local match eligible for cloud backup; the online records live in the no-backup directory. `online_data_extraction.xml` excludes the debug endpoint and opt-in rotation test input from both backup transports. To verify the packaged debug and release policies after building both APKs, run from the repository root (adjust the build-tools version, here 37.0.0, if needed):

```sh
(cd android && ./gradlew -Dorg.gradle.java.home="$JAVA_HOME" assembleDebug assembleRelease)
python3 scripts/check-online-backup-policy.py \
  "$HOME/Library/Android/sdk/build-tools/37.0.0/aapt2" \
  android/app/build/outputs/apk/debug/app-debug.apk \
  android/app/build/outputs/apk/release/app-release-unsigned.apk
```

The check verifies the manifest references the packaged policy, both transports exclude the current online files, debug backup stays disabled, and release backup for the local match stays eligible. It does not simulate every Android backup transport or prove secure credential storage.

## Current checks and checkpoints

- **Local JVM tests:** from `android/`, `./gradlew -Dorg.gradle.java.home="$JAVA_HOME" testDebugUnitTest` covers sign-in exchange and Player scoping, name save, join/cancel/action retry, board connection states, automatic doubles and draw offers (offer, play on either player's turn while one is open, accept/decline by offer ID, an answer to a closed offer and exact retry). `ktlintCheck lintDebug` checks style and lint. These need no Google account, endpoint or CA.
- **Instrumented tests:** with `ANDROID_SERIAL` set to your device, `./gradlew -Dorg.gradle.java.home="$JAVA_HOME" connectedDebugAndroidTest` runs the fixture wire and client tests against `server/contract/fixtures`, secure store and storage-boundary tests, online entry/board/navigation/accessibility tests, draw offer board tests (offer, moving and answering while it is open, decline, automatic handoff, concession, announcements and largest text), and Home preservation checks. The tests inject fakes or fixtures and do not need a live Google sign-in. Rule 7.7 requires reading the result count from the XML under `build/outputs/androidTest-results/connected/`; a run of zero tests is a failure.
- **Lost join reply check:** `scripts/check-lost-join android` builds the app from this worktree, starts its own isolated HTTPS service and reply-dropping proxy, and drives the real UI on its own emulator; see [docs/lost-join-reply-check.md](lost-join-reply-check.md). The app must sign in and choose a name through Google before matchmaking, so this check is operator-blocked without configured `cuteGoogleWebClientId`/`CUTE_GOOGLE_WEB_CLIENT_ID` and a Google account available to Credential Manager on the emulator.
- **Real-service two-phone checkpoint:** after the local checks, run both apps against one service instance from this worktree with a fresh database and the dedicated CA, then record only outcomes, counts, device/API level and date. Keep the endpoint URL, Player tokens, Google ID tokens, names, game IDs and screenshots with private data out of reports. Without a configured web client ID, a Google account on the device and a trusted CA, real sign-in and live checks are operator-blocked and are not evidence.

## Cleanup

```sh
adb -s "$ANDROID_SERIAL" shell run-as md.alasdair.cute rm -f \
  files/online-endpoint.json files/rotation-test.json
```

Remove the dedicated playtest CA from the phone when the playtest ends. Destroy private host files (database, CA and server keys) when the playtest ends. Ordinary file deletion is not a guarantee of physical erasure. Do not include secrets in ticket comments or screenshots.
