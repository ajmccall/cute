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
certificate, start a fresh version 6 database and the HTTPS service bound to the Mac's Wi-Fi address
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
   sheet. On first sign-in choose a name, then choose a points target under **First to** and use **Play**, or
   **Resume online match**.
4. Check the waiting target and explanation with no colour or board, the opponent's captured name and
   colour above the board once paired, the final board and **Play again**, and have VoiceOver read them. A rename leaves captured Seat names
   unchanged. Before pairing, waiting shows the confirmed target and how long the search continues, with no colour or
   board. **Sign out** clears the local sign-in without giving up the Seat.

These live Google, signing, HTTPS and spoken VoiceOver results are the ticket's acceptance evidence;
simulated test inputs do not replace them.

## Automated checks

The ordinary unit and UI suites run without Google configuration through test-only scripted
sign-in inputs. `LostJoinReplyUITests` is opt-in through `scripts/check-lost-join ios` and signs in
through the real Google flow, so it needs the local configuration above and an interactive Google
account in the simulator; otherwise it skips.

### Online match device checks

`OnlineMatchUITests` checks the match board's accessibility labels and confirmed readiness using the shared
contract fixtures. Its opt-in `testRealServiceResignationReadinessRestartAndConcessionRequeue` runs the real
iOS app against the local version 6 HTTPS service. Create a fresh test store and two confirmed Players named Ada and
Grace through `POST /v1/sessions` and `PUT /v1/me/name`. The App uses its ordinary transport: only a test-only
Keychain account with a confirmed token is seeded. For automated setup, Google keys and ID tokens can be
controlled outside the app (as in the service suite); this does not show live Google sign-in.

For the lost-reply scenario, place a disposable verified HTTPS proxy in front of the service, as for the
lost-join check. The proxy must lose Ada's first successful `nextGame` reply, restart the service with the same
store, and withhold repeats of that receipt while the finished game has not changed. Once Grace is ready and
colours have swapped, allow the identical replay to return its original accepted revision and latest snapshot.
Trust only the disposable public CA on the test simulator, with normal hostname and certificate verification.
Supply `TEST_RUNNER_CUTE_MATCH_ENDPOINT` (proxy), `TEST_RUNNER_CUTE_MATCH_PEER_ENDPOINT` (service),
`TEST_RUNNER_CUTE_MATCH_ADA` and `TEST_RUNNER_CUTE_MATCH_GRACE` (disposable Player tokens) to `xcodebuild`,
and select `-only-testing:CuteUITests/OnlineMatchUITests/testRealServiceResignationReadinessRestartAndConcessionRequeue`.
Keep tokens and raw requests out of evidence. Without those inputs the real-service scenario skips.

For acceptance, listen with VoiceOver: check You–Opponent score order, whole and half point units, target,
current colours, the Next game and Leave match actions, readiness, and the match result. Automated audits and
label assertions check the accessibility tree, not spoken output or focus order.

### Online target device checks

`OnlineTargetUITests` checks choosing and changing the points target, waiting at the confirmed target, match
consequences at each target, the largest-text selector and unavailability at an outage, using the shared contract
fixtures. Its opt-in `testRealServiceTargetChoiceLostReplyWaitingBoardAndPlayAgain` drives the real iOS app against an
isolated local version 6 HTTPS service from the same worktree, with a disposable TLS proxy like the lost-join check:
the proxy drops Ada's first committed `POST /v1/me/joins` reply, then verifies the retry sends the identical join and
target, recovers the same waiting game and seat, and reads the recovered Seat. Seed two confirmed Players (Ada and
Grace), trust only the disposable public CA on the session simulator, and keep normal hostname and certificate
verification. Supply `TEST_RUNNER_CUTE_TARGET_ENDPOINT` (proxy), `TEST_RUNNER_CUTE_TARGET_SERVICE_ENDPOINT` (service),
`TEST_RUNNER_CUTE_TARGET_ADA` and `TEST_RUNNER_CUTE_TARGET_GRACE` (disposable Player tokens) to `xcodebuild`, and
select
`-only-testing:CuteUITests/OnlineTargetUITests/testRealServiceTargetChoiceLostReplyWaitingBoardAndPlayAgain`.
Keep tokens and raw requests out of evidence. Without those inputs the real-service scenario skips.

### Online draw device checks

`OnlineDrawUITests` checks the draw offer, private queued move, recipient answers, promotion choice, automatic
double handoff, concession and late-queue explanation with the shared contract fixtures. Its opt-in
`testRealServiceDrawOfferQueueDeclineAcceptAutomaticAndConcession` drives the real iOS app as both Players against
an isolated local HTTPS service from the same worktree. Start a fresh version 6 database, seed two confirmed
Players (Ada and Grace), and place a disposable TLS proxy in front of the service that forwards every request
but drops Ada's first successful `queueMove` reply after the service has committed it. Trust only that disposable
public CA on the session simulator, and keep normal hostname and certificate verification.

Supply `TEST_RUNNER_CUTE_DRAW_ENDPOINT` (proxy), `TEST_RUNNER_CUTE_DRAW_PEER_ENDPOINT` (service),
`TEST_RUNNER_CUTE_DRAW_ADA` and `TEST_RUNNER_CUTE_DRAW_GRACE` (disposable Player tokens) to `xcodebuild`, and
select `-only-testing:CuteUITests/OnlineDrawUITests/testRealServiceDrawOfferQueueDeclineAcceptAutomaticAndConcession`.
The scenario also opens the queued recovery and recipient offer views at the largest accessibility text size.
Keep tokens and raw requests out of evidence. Without those inputs the real-service scenario skips. Spoken
VoiceOver output for the draw controls, offers, awards, queue confirmation, waiting status and results is checked
by a person at acceptance or skipped explicitly there.
