# Manual Android playtest

When the product owner asks to try an Android build, use this workflow on the machine where they can interact with the emulator. “Run the tests” still means an isolated, read-only device as described in [the process](process.md) and [Android rule 8.8](conventions/android.md#8-command-line-emulator-screenshots). Use that device for automated and session-owned checks, never the persistent playtest device.

## Hand over the requested build

1. Use the feature checkout the operator wants to try. Run its `scripts/run-android-playtest`. If the feature branch predates this script, use the script from an up-to-date checkout with the feature checkout as the first argument. The script builds the debug APK, updates it in place on the private emulator, restores the local service connection, and opens Cute. If installation fails, report it; leave the existing app and its data intact.
2. For online play, start or verify the matching service below. Don’t present a build as ready for online play until that service responds over HTTPS. State the checkout and commit installed, whether the service is ready, and any one-time setup still needed.
3. Leave the emulator and service available for the operator. The emulator can be closed normally; its state persists. Tear down disposable test resources as usual, not the operator’s device, keys, or data.

## One device per host

The first run creates `cute-private-playtest` with hardware keyboard input if it doesn't exist. It needs a graphical macOS or Linux host with emulator acceleration, the project’s Android SDK and Java, and the **Android 36 Google APIs** system image for that host’s architecture. Install SDK Command-line Tools (latest), Android Emulator, and Platform-Tools if missing. On Linux, set `JAVA_HOME` to the project’s Java 21 JDK. If the session has no usable display or emulator, ask the operator to run the handoff on a suitable host; don't substitute a test emulator.

The AVD and its data live outside the repository: `~/Library/Application Support/Cute/Android Playtest` on macOS, `${XDG_DATA_HOME:-$HOME/.local/share}/cute/android-playtest` on Linux. Set `CUTE_ANDROID_PLAYTEST_HOME` to use a different local directory. This is a **local** path, not a shared or synced folder. Each machine has its own device, Google account setup, and trust store; never copy an AVD or its credentials between machines. If a handoff was interrupted and left `handoff.lock`, check no handoff is running before removing that empty directory.

The script uses a private ADB server on port `15038` and emulator ports `16584`/`16585`, outside the normal server’s scan range. Preserve that separation: if a port is occupied by something else, report it rather than connecting the playtest device to shared ADB or stopping someone else’s process.

## Online service

Both permanent devices play against a local instance of the service, at `https://127.0.0.1:18443`. A physical phone doesn't: it uses the service's public address and needs none of this section ([Android](android-online-checkpoint.md#on-a-physical-phone), [iPhone](../ios/ONLINE-CHECKPOINT.md)).

Use the service from the same checkout as the APK. Verify a running instance belongs to that checkout and revision before reusing it; if the port is in use and you cannot verify ownership and revision, stop the handoff and ask. At the operator’s request, stop only the instance you started, and stop it before its checkout is removed. Keep the operator’s data and TLS files outside the checkout, with private permissions, even when the feature worktree is removed.

The service's files live in one private folder on each machine, `service` under the local playtest directory above, and every session uses them:

- `server.pem` and `server.key`, `ca.pem` and `ca.key`: the certificates. If they are missing on a new host, follow [the service README](../server/README.md#run-it-on-this-mac) to generate a dedicated CA and leaf certificate there, using **`127.0.0.1`** as the leaf certificate’s IP SAN.
- `service.env`: the service's settings, made once (below).
- `data`: what the service stores. The same folder means the same Players from one build to the next. A build that stores games differently starts empty in the same folder by itself, and leaves the earlier build's data there ([Stored data](../server/README.md#stored-data)). Never delete or reset it as part of a handoff.

### Once on each machine

The service now runs on Cloudflare's runtime and keeps its data in a new form. The operator moves each machine over once. A machine that never ran the old service needs only steps 2 and 3.

1. Stop the old service if it is still running: it holds the same port.
2. Make `service.env` with the web OAuth client ID the Android debug build uses:

   ```bash
   umask 077
   PRIVATE="$HOME/Library/Application Support/Cute/Android Playtest/service"
   printf 'GOOGLE_CLIENT_ID=%s\n' "$(sed -n 's/^cuteGoogleWebClientId *= *//p' ~/.gradle/gradle.properties)" > "$PRIVATE/service.env"
   ```

3. For the optional [dashboard](../server/README.md#dashboard), add an `ADMIN_PASSWORD` line to `service.env` in an editor. It replaces the `admin-password` file.
4. Start the service (below) and hand over both apps. Online play in each then says “You’ve been signed out. Sign in again to continue.” Sign in with Google and choose a name again: the new service starts with no Players or matches, and the old ones don't move across.

No setting changes on either device. The address and the certificates are the same ones, so the installed CA stays trusted.

The old database files, `game.sqlite` and any `game-v<version>.sqlite`, stay where they are. The new service never opens them. They are the operator's to keep or delete.

### Start it

From the feature checkout, on macOS:

```bash
cd server
npm ci
umask 077
PRIVATE="$HOME/Library/Application Support/Cute/Android Playtest/service"
nohup npm run dev -- --port 18443 --persist-to "$PRIVATE/data" --env-file "$PRIVATE/service.env" \
  --https-key-path "$PRIVATE/server.key" --https-cert-path "$PRIVATE/server.pem" \
  > "$PRIVATE/service.log" 2>&1 < /dev/null &
service_pid=$!
```

Record the PID and checkout revision privately; `kill` with that PID stops the whole service. Check that this process started the listener: `service.log` says `Ready on https://127.0.0.1:18443`. Then run `curl --cacert "$PRIVATE/ca.pem" -sS -o /dev/null -w '%{http_code}\n' https://127.0.0.1:18443/v1/me/game`; an unauthenticated request should get **401**. Use the branch’s [contract and service notes](online-game-service.md) for compatibility.

On first use, the operator adds their Google account and installs the public CA certificate from Downloads as described in the [Android online checkpoint](android-online-checkpoint.md#trust-the-local-ca-in-an-emulator). Renew an expired leaf with the same CA if it is still valid, and put it in the same folder. Use normal TLS verification throughout. The HTTP check confirms the service listener, not live Google sign-in or matchmaking.

## Both apps

`scripts/run-both <branch>` hands over both apps on permanent devices: this emulator, through the script above, and one iPhone simulator, also named `cute-private-playtest`. It creates the simulator on its first run. A new build replaces the app and keeps its data and Google sign-in. `scripts/run-both --stop <branch>` removes only the branch's worktree. Never erase or delete either device without asking the operator, and never use them for automated checks.

Two private files outside the repository, under `~/Library/Application Support/Cute`, are used when they exist:

- `iPhone Playtest/Local.xcconfig`: the iPhone's settings from [the iOS checkpoint](../ios/ONLINE-CHECKPOINT.md), with `ONLINE_SERVER_ADDRESS` as `https:/$()/127.0.0.1:18443`.
- `Android Playtest/service/ca.pem`: the service's public CA certificate, or the file `CUTE_PLAYTEST_CA` names. The simulator trusts it at once. On Android the operator installs it once.

The script doesn't start the service. Start it as Online service says.
