# Interaction checks

The checks every build runs on a simulator or emulator, beside its test suite. Give each scenario an isolated starting state, set up in the test harness only, with no debug controls in the shipped interface. Drive the real interface and assert what a person can see or select, not internal callbacks. The feature's schema file holds the expected behaviour.

- **The app's own scenarios:** the steps a person takes and what to check after each, written when the feature that needs one is specified. They are in the file `AGENTS.md` names under Where to look, never in this one.
- **Leave and return:** lock and unlock, leave the app and return, then relaunch; check that what was saved is shown again.
- **Failed save or read:** inject the failure through test setup, attempt the action, check the notice, then restore access and check the last saved state.
- **With a service:** where the feature calls a service (`docs/process.md`, A feature with a service), run the service-dependent checks against a local instance built from the same branch, with an empty data store for each scenario. Checks for functionality that does not use the service remain independent of it. A stand-in inside the app doesn't count as a service device check. Through test setup, make the service unreachable, then lose a reply after the service has acted: check that the app shows nothing as done that wasn't, and that trying again does it once.
- **Both apps together:** the closing review of a feature that changes a service runs the iOS app and the Android app against one instance, through each criterion where what one person does reaches another.
- **Showing the product owner:** `scripts/run-both <branch>` builds both apps from a branch and opens them, and `scripts/run-both --stop <branch>` removes what it made. Xcode 27 has no Simulator app: a simulator's window is in Device Hub, `Xcode.app/Contents/Applications/DeviceHub.app`.
- **Only a person can check:** at acceptance, hand the phone to someone who hasn't seen the feature and let them try it without explanation. Check what VoiceOver and TalkBack say aloud, or skip it explicitly.
