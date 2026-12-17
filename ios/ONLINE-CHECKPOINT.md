# iOS online play operator setup and live check

Online play signs in with Google, exchanges the ID token for a Player token and uses matchmaking
through the contract in [`server/contract/openapi.json`](../server/contract/openapi.json). There is
no game ID, seat credential, invite or endpoint form in the app.

## Machine-local configuration (never committed)

`ios/Config/Secrets.xcconfig` holds empty defaults and includes the gitignored
`ios/Config/Local.xcconfig`. Copy `Local.xcconfig.example` to `Local.xcconfig` and fill in:

- `DEVELOPMENT_TEAM` — the Apple Personal Team used for local simulator signing. Google Sign-In
  stores its auth state in the Keychain, which needs an Apple-issued
  `com.apple.application-identifier` entitlement; an unsigned ad-hoc simulator build fails sign-in.
- `GID_CLIENT_ID` — the iOS-type Google OAuth client ID whose bundle ID is `md.alasdair.cute`.
- `GID_SERVER_CLIENT_ID` — the web-type Google OAuth client ID; it becomes the ID token audience
  the service verifies.
- `GID_REVERSED_CLIENT_ID` — `com.googleusercontent.apps.<number>-<suffix>`, the callback URL scheme.
- `ONLINE_SERVER_ADDRESS` — the operator's HTTPS service address, for example
  `https://192.168.1.10:8443`.

`Config/Info.plist` reads these build settings. Empty values let Online play open, but Google
sign-in cannot complete and no service address is configured. Never commit `Local.xcconfig`, the
Team ID, client IDs, player tokens or private service files.

## Service and certificate

Follow [`server/README.md`](../server/README.md) to create a private CA and an IP-matched server
certificate, start the version 4 database and the HTTPS service bound to the Mac's Wi-Fi address
with `--google-client-id <web client ID>`. Start with an empty database: Players are created by
signing in and choosing a name; there is no provisioning or invite step. Trust only the public CA
on the device and keep normal system TLS validation; never disable ATS or hostname verification.

## Live check in the simulator

1. Open `ios/Cute.xcodeproj` with `Local.xcconfig` filled in, choose the Cute scheme and the
   session's simulator, and check the signed build has the keychain entitlement:
   `codesign -d --entitlements - <DerivedData>/Build/Products/Debug-iphonesimulator/Cute.app`
   lists `com.apple.application-identifier`.
2. Install the public CA for that simulator only:
   `xcrun simctl keychain <UDID> add-root-cert <ca.pem>`.
3. Launch Cute, choose **Online play**, **Sign in with Google** and complete the system Google
   sheet. On first sign-in choose a name, then use **Join game** and **Resume online game**.
4. Check the captured name and colour while waiting, the opponent's captured name and colour above
   the board, the final board, and have VoiceOver read them. A rename leaves captured Seat names
   unchanged. **Sign out** clears the local sign-in without giving up the Seat.

These live Google, signing, HTTPS and spoken VoiceOver results are the ticket's acceptance evidence;
simulated test inputs do not replace them.

## Automated checks

The ordinary unit and UI suites run without Google configuration through test-only scripted
sign-in inputs. `LostJoinReplyUITests` is opt-in through `scripts/check-lost-join ios` and signs in
through the real Google flow, so it needs the local configuration above and an interactive Google
account in the simulator; otherwise it skips.
