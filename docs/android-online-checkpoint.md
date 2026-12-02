# Android physical HTTPS checkpoint

This is a **debug-only test-build checkpoint**, not the online board or an invitation flow. It makes an authenticated GET from the actual Android app process, checks that a request without an Authorization header receives HTTP 401, and checks that the server certificate is rejected before its CA is installed. A passing fixture or emulator test is not the physical checkpoint. Both phones' real-service results are needed for the connection-first checkpoint in [the service spec](online-game-service.md).

## Prerequisites

- A real Android test phone, unlocked, with USB debugging enabled and on the same Wi-Fi as the Mac. Set `ANDROID_SERIAL` below to **that phone's** serial; never run device commands without it. This checkpoint does not need an emulator or `adb reverse`.
- The real service running on the Mac, listening on its Wi-Fi address, with a preassigned game and Android seat. Follow [the service operator instructions](../server/README.md) to create the dedicated CA, provision both seats and start HTTPS. The server certificate's SAN must match the host in `baseUrl`. Obtain the game's ID (`id`), the Android seat colour and its 32-byte seat credential (`white` or `black`) privately from the operator's `seats.json`. Do not display or share that file.
- Obtain only the CA **certificate** for the phone, not its private key. Initially, the phone must not already trust this CA; remove an earlier installation of this dedicated CA first if necessary. Do not remove other people's trust anchors.
- The debug build trusts the Android user CA store in addition to system CAs, **only in debug builds**. It does not turn off TLS certificate or hostname verification. Use a dedicated test phone and install only the intended playtest CA; all user-installed CAs are trusted by this debug app. The release build does not contain this override. Android target 36 does not require the later local-network runtime permission.

## Build and provision

From this worktree, select the phone explicitly and build with the project's JBR:

```sh
export ANDROID_SERIAL='<phone serial from adb devices>'
export JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
(cd android && ./gradlew -Dorg.gradle.java.home="$JAVA_HOME" assembleDebug assembleDebugAndroidTest)
adb -s "$ANDROID_SERIAL" install -r android/app/build/outputs/apk/debug/app-debug.apk
adb -s "$ANDROID_SERIAL" install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
```

If installation fails because an existing app has a different signing key, stop and resolve it with the operator. **Do not uninstall** an existing app to make the test install: that would delete its local match. The test APK is separately installed and the checkpoint test is explicitly invoked; the ordinary pass-and-play launch is unchanged.

In the same private terminal session, create a mode-600 temporary configuration file. The credential prompt is hidden; none of its content is placed in a shell command, command-line argument, source file, ordinary log or test report. Enter the actual HTTPS base URL (for example `https://192.0.2.10:8443`, using the certificate's matching SAN), game ID and `white` or `black`; then paste the seat credential at the hidden prompt.

```sh
umask 077
CONFIG=$(mktemp -t cute-android-checkpoint)
python3 - "$CONFIG" <<'PY'
import getpass, json, sys
config = {
    'baseUrl': input('HTTPS base URL: ').strip(),
    'gameId': input('Game ID: ').strip(),
    'seat': input('Seat (white/black): ').strip(),
    'credential': getpass.getpass('Seat credential (hidden): ').strip(),
}
with open(sys.argv[1], 'w') as f:
    json.dump(config, f)
PY
```

Keep the file and terminal private. The following command streams it over USB into the debug app's private sandbox with mode 600, not onto shared phone storage. It must be repeated before **each** stage because the test deletes its private copy before making a request. The debug manifest disables app backup. This is ephemeral checkpoint provisioning, not the eventual secure persisted online seat. A rooted/compromised phone or a user with debugging access can still read debug-app data; do not use production secrets.

```sh
adb -s "$ANDROID_SERIAL" shell "run-as md.alasdair.cute sh -c 'umask 077; mkdir -p files; cat > files/online-checkpoint.json'" < "$CONFIG"
```

## Stage 1: untrusted CA

Before installing the dedicated CA, run:

```sh
adb -s "$ANDROID_SERIAL" shell am instrument -w \
  -e class md.alasdair.cute.onlinegame.PhysicalHttpsCheckpointTest \
  -e onlineCheckpoint untrusted \
  md.alasdair.cute.test/androidx.test.runner.AndroidJUnitRunner
```

Require `OK (1 test)`. This stage accepts only an `SSLHandshakeException`, not a timeout or other connectivity error. It makes the request without a credential. A pass demonstrates that this connection's certificate was rejected; it does not by itself prove a valid hostname or correct CA. An unexpected successful connection means the CA is already trusted or the setup differs; stop and investigate. Never disable certificate checking.

## Stage 2: trusted CA and authentication

Install the dedicated CA certificate in the phone's user CA store through Android Settings (Security & privacy → More security settings → Encryption & credentials → Install a certificate → CA certificate; exact labels vary). The device may require a screen lock. Re-provision the private file with the same `adb ... run-as ...` command above, then run:

```sh
adb -s "$ANDROID_SERIAL" shell am instrument -w \
  -e class md.alasdair.cute.onlinegame.PhysicalHttpsCheckpointTest \
  -e onlineCheckpoint trusted \
  md.alasdair.cute.test/androidx.test.runner.AndroidJUnitRunner
```

Require `OK (1 test)`. The app's ordinary HTTPS transport first sends a GET with **no Authorization header** and requires 401. It then uses the app's service client for an authenticated GET, requires a successful snapshot for the provisioned seat and verifies the game ID. Normal TLS chain and hostname checks remain on. Report the phone model, Android version, date, stage outcomes and whether the other phone passed, **without** the URL, game ID, credential, configuration or provisioning output. A failed test or no test is not a pass; `adb shell am instrument` exit status alone is not reliable evidence.

## Provision the preassigned online board

After the connection-first emulator or physical checkpoint, the same debug build can import the preassigned seat for board testing. Reuse the private `$CONFIG` file above and stream it into a different app-private input file:

```sh
adb -s "$ANDROID_SERIAL" shell "run-as md.alasdair.cute sh -c 'umask 077; mkdir -p files; cat > files/online-seat.json'" < "$CONFIG"
```

In the app, open **Online play**, then **Resume online game**. The debug build imports the input only if no saved seat exists. It commits the seat before deleting the input. It never overwrites an existing or unreadable seat with a new input. This is a preassigned-seat checkpoint, not the invited-game flow; do not give another phone this seat credential. For this intermediate checkpoint only, the product owner chose to show “No preassigned online seat.” when there is no seat; #81 replaces that temporary message with the schema's Join game flow.

**Security gate:** the owner allowed simple app-private key/value storage for this slice, with encryption deferred. The seat credential and pending action are stored in plaintext inside the app sandbox; this is not a secure credential store and does not satisfy the later secure-join criterion. The app excludes the online preference, its `.bak` companion, and temporary provisioning files from cloud backup and device transfer in both release and debug builds; debug cloud backup is disabled entirely. Local match backup eligibility is unchanged. A compromised/rooted device or debugger can still read the credential. Use only throwaway playtest credentials on a dedicated device. Address secure credential storage before a production-ready feature.

To verify the actual packaged debug and release policies after building both APKs, run from the repository root (adjust the build-tools version if needed):

```sh
(cd android && ./gradlew -Dorg.gradle.java.home="$JAVA_HOME" assembleDebug assembleRelease)
python3 scripts/check-online-backup-policy.py \
  "$HOME/Library/Android/sdk/build-tools/36.1.0/aapt2" \
  android/app/build/outputs/apk/debug/app-debug.apk \
  android/app/build/outputs/apk/release/app-release-unsigned.apk
```

The check verifies the manifest references the packaged policy, both backup transports exclude only the online preference, its backup companion and private provisioning files, debug backup stays disabled, and release backup for the local match stays eligible. It does not simulate every Android backup transport or prove secure credential storage.

## Configure Black's invite build

The operator configures the service endpoint separately from the invite. On the dedicated **debug** build, create a private JSON file containing only `{"baseUrl":"https://<host>:<port>"}` and stream it into the app sandbox (with `ANDROID_SERIAL` set to this device):

```sh
adb -s "$ANDROID_SERIAL" shell "run-as md.alasdair.cute sh -c 'umask 077; mkdir -p files; cat > files/online-endpoint.json'" < "$ENDPOINT_CONFIG"
```

The HTTPS hostname must match the certificate; the same debug-only CA trust and normal TLS checks apply. The file contains no seat or invite credential. The player opens Online play, chooses Join game, pastes the invite and explicitly taps Join. Do not place an invite or credential in the endpoint file. A release build does not import this debug configuration. An existing or unreadable seat is not overwritten. Pending joins are encrypted using Android Keystore in the app's no-backup directory before a request is sent; the preassigned/accepted seat remains in the separately excluded app-private preference described above.

## Cleanup

```sh
rm -f "$CONFIG"
unset CONFIG
adb -s "$ANDROID_SERIAL" shell run-as md.alasdair.cute rm -f files/online-checkpoint.json files/online-seat.json
```

Remove the dedicated playtest CA from the phone when the playtest ends. The host's temporary file is deleted, but ordinary file deletion is not a guarantee of physical erasure. The checkpoint test deletes its sandbox copy even on parse failure; board provisioning retains unreadable input to avoid discarding a seat. After an interrupted provisioning or process kill, run the cleanup command above. Do not include secrets in ticket comments or screenshots. This test does not implement durable seat storage, online play, polling, moves, or the separate two-phone shared-board checkpoint.
