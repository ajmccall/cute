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
- `ONLINE_SERVER_ADDRESS` — the service's HTTPS address, with no path, for a simulator or a phone
  ([Which service the app plays on](#which-service-the-app-plays-on)). `Local.xcconfig` reads `//` as a
  comment, so write it as `/$()/`, as the example does.

`Config/Info.plist` reads these build settings. Empty values let Online play open, but Google
sign-in cannot complete and no service address is configured. Never commit `Local.xcconfig`, the
Team ID, client IDs, a deployed service's address, player tokens or private service files.

## Which service the app plays on

**In a simulator, a local instance.** Follow [Run it on this Mac](../server/README.md#run-it-on-this-mac)
to create a private CA and certificate and start the service with the web client ID. The simulator
shares the Mac's own address, so set `ONLINE_SERVER_ADDRESS` to `https://127.0.0.1:8443`, with the port
the service was started on. A new data folder starts empty: Players are created by signing in and
choosing a name, with no provisioning or invite step. Trust only the public CA, in that simulator only,
and keep normal system TLS validation; never disable ATS or hostname verification.

**On a phone, the public address.** A local instance answers this Mac only. Set `ONLINE_SERVER_ADDRESS`
to the deployed service's address, a host name with no port, as [Deploy](../server/DEPLOY.md#iphone) says.
The phone can be on any network and has no certificate to install.

A saved sign-in keeps using the address it was made with, even in a build with another one. So choose
**Sign out** in Online play before changing the address, while that service still answers. Once it
doesn't, Online play offers only **Retry**.

## Live check

These steps are for a simulator. On a phone, build to the phone and skip step 2.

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
iOS app against the local HTTPS service. Create a fresh test store and two confirmed Players named Ada and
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
isolated local HTTPS service from the same worktree, with a disposable TLS proxy like the lost-join check:
the proxy drops Ada's first committed `POST /v1/me/joins` reply, then verifies the retry sends the identical join and
target, recovers the same waiting game and seat, and reads the recovered Seat. Seed two confirmed Players (Ada and
Grace), trust only the disposable public CA on the session simulator, and keep normal hostname and certificate
verification. Supply `TEST_RUNNER_CUTE_TARGET_ENDPOINT` (proxy), `TEST_RUNNER_CUTE_TARGET_SERVICE_ENDPOINT` (service),
`TEST_RUNNER_CUTE_TARGET_ADA` and `TEST_RUNNER_CUTE_TARGET_GRACE` (disposable Player tokens) to `xcodebuild`, and
select
`-only-testing:CuteUITests/OnlineTargetUITests/testRealServiceTargetChoiceLostReplyWaitingBoardAndPlayAgain`.
Keep tokens and raw requests out of evidence. Without those inputs the real-service scenario skips.

### Online draw and resignation device checks

`OnlineDrawUITests` checks the draw offer before and after the offerer moves, both answers, each way of declining, the
promotion choice, the automatic double that closes an offer, concession and a late answer; `OnlineResignUITests` checks
the resignation's confirmation while a move, a draw offer, a double or an automatic double arrives behind it, or the
connection is lost. Both use the shared contract fixtures.
`OnlineDrawScreensUITests` captures each draw screen in the position of its image in
`docs/design/system/assets/Screens/`, under the image's name, for comparing by eye. Run it on a phone of 390 × 844 or
larger, which keeps the band above the board as the images do, and on a 375 × 667 phone for 9.6.

The opt-in `OnlineDrawServiceUITests` drives the real iOS app in both roles against an isolated local HTTPS service from
the same worktree, by the scenarios in `docs/scenarios.md`: `testRealServiceDrawOffersInBothRoles` and
`testRealServiceDrawOffersAfterATakeAndAfterBothContinue` (Online draw offer), `testRealServiceResignationOnEitherTurn`
(Online resignation on either turn) and
`testRealServiceDrawInterruptionAndConcession` (Online draw interruption and concession). Before each one start the
service on a fresh, empty database and seed two confirmed Players named Ada and Grace. In front of it put a disposable
TLS proxy that forwards every request, except that `POST /proxy` with `{"do": "lose" | "hold", "kind": <action kind>}`
arms it for the app's next action of that kind: `lose` drops the reply once the service has committed the action and
restarts the service on the same database, and `hold` keeps the action on its way for eight seconds. Trust only that
disposable public CA on the session's simulator, and keep normal hostname and certificate verification.

`OnlineDragUITests/testRealServiceDraggedMovesCountOnceThroughALostReplyAnInterruptionAndAnOutage` (Dragging a piece,
online) takes the same service, Players, proxy and inputs, with the proxy's `offline` and `online` below.

Supply `TEST_RUNNER_CUTE_DRAW_ENDPOINT` (proxy), `TEST_RUNNER_CUTE_DRAW_PEER_ENDPOINT` (service),
`TEST_RUNNER_CUTE_DRAW_ADA` and `TEST_RUNNER_CUTE_DRAW_GRACE` (disposable Player tokens) to `xcodebuild`, and select
`-only-testing:CuteUITests/OnlineDrawServiceUITests/<test>`. Keep tokens and raw requests out of evidence. Without those
inputs the scenarios skip. Spoken VoiceOver output for the offer, its answers, the draw messages, the paused and live
actions, and results, and that a new offer leaves focus where it was, is checked by a person at acceptance or skipped
explicitly there.

### Online clock device checks

`OnlineClockTests` checks each Clock's time and look, the countdown, 0:00, late actions and the Clock's own lines from
the shared contract fixtures, on a time the tests control. `OnlineClockUITests` checks them on the board, with the largest
text size, the announcements and that Pass-and-play has no Clock, and captures each clock screen in the position of its
image in `docs/design/system/assets/Screens/`, under the image's name. For the comparison run it on a phone of 390 × 844
or larger.

The opt-in `OnlineClockServiceUITests` drives the real iOS app in both roles through the Online clocks scenario in
`docs/scenarios.md`. Before each one start the service on a fresh, empty database with the Clock length below, as a
[test-only instance](../server/README.md#instances-for-checks), and seed two confirmed Players named Ada and Grace:

| Test | Clock, in seconds |
| --- | --- |
| `testRealServiceClocksStartSwitchAndStopInBothRoles` | 600 |
| `testRealServiceALossOnTimeOnTheBoardInTheBackgroundAndOffline` | 30 |
| `testRealServiceWhatArrivesAfterZeroIsNotApplied` | 20 |
| `testRealServiceOneMinuteLeftIsAnnouncedOnceForYourOwnClockOnly` | 75 |

Put the disposable TLS proxy of the draw checks in front of it. It also takes `{"do": "offline"}`, which drops every
request until `{"do": "online"}`. Supply `TEST_RUNNER_CUTE_CLOCK_ENDPOINT` (proxy), `TEST_RUNNER_CUTE_CLOCK_PEER_ENDPOINT`
(service), `TEST_RUNNER_CUTE_CLOCK_ADA` and `TEST_RUNNER_CUTE_CLOCK_GRACE` (disposable Player tokens) to `xcodebuild`. The
rules above for trust, tokens and evidence apply. Without those inputs the scenarios skip. How VoiceOver reads a focused
Clock, that it says nothing as the Clock ticks, and “1 minute left on your clock.” are checked by a person at acceptance
or skipped explicitly there.

### Online move history device checks

`OnlineMoveHistoryTests` checks the last move, stepping, what brings the board back and when the arrows pause, from the
shared contract fixtures. `OnlineMoveHistoryBoardTests` checks, on the board in a window, how long a piece slides, Reduce
Motion, “Go to latest position” and an arrow activated without a finger. `OnlineMoveHistoryUITests` checks the board with
real touches, and `OnlineMoveHistoryScreensUITests` captures the screens that look back in the position of their images in
`docs/design/system/assets/Screens/`, under the images' names. For the comparison run it on a phone of 390 × 844 or
larger, and on a 375 × 667 phone for 9.7.

The opt-in `OnlineMoveHistoryServiceUITests` drives the real iOS app as each colour through the Online move history
scenario in `docs/scenarios.md`, with the service, proxy, Players and inputs of the draw checks. Start each on a fresh,
empty database. `testRealServiceALossOnTimeBringsTheBoardBackAsEachColour` needs Clocks of 20 seconds, from a
[test-only instance](../server/README.md#instances-for-checks), and `TEST_RUNNER_CUTE_SHORT_CLOCK=1`.

What VoiceOver says for each step, the board's summary and its “Go to latest position” action, and that nothing more is
said when the other player moves, are checked by a person at acceptance or skipped explicitly there.
