# Cute

Cute (Chess Up To Eleven) is a native iOS and Android chess app with a backgammon-style doubling cube. It is two apps built from one **schema**: `docs/schema/` says what a player sees, hears, does and has saved, in numbered acceptance criteria, and both apps match it. `docs/brief.md` says why.

Alasdair McCall (`@ajmccall`) is the product owner: he decides product and UX questions, approves each schema change, accepts each build and merges into `main`.

Work follows Matt Pocock's skills (`github.com/mattpocock/skills`): `grill-with-docs` → `to-spec` → `to-tickets` → `implement-spec`. This file adds only what those skills don't know: the schema, parity, and how sessions share one machine.

## Parity

- **Parity is at the schema's level.** Both apps satisfy every acceptance criterion a feature names. Below that, each platform does what is simplest and most native for it.
- **Each platform is written fresh from the schema**, in its own folder: SwiftUI in `ios/`, Jetpack Compose in `android/`. A builder reads the schema, never the other platform's code.
- **A difference a player would notice in ordinary use** goes to the product owner as a question. Once decided, it is written in the schema file it belongs to, under **Deliberate platform differences**.
- **A difference only an unusual condition reaches**, such as storage failing or the system ending the app partway through, needs no question: record it there in one line, "Differs, not decided". Either way the app fails safely: it keeps the player's saved data and never shows something as done that wasn't.

## A feature, start to finish

A **feature** is the issue `to-spec` publishes; its **tickets** are the sub-issues `to-tickets` publishes under it. Issues live on `ajmccall/cute`, worked with `gh`. Each step ends where its last sentence says; the next starts in a fresh session or sub-agent.

1. **Spec**, started by the product owner: `grill-with-docs`, then `to-spec`. Beside the issue `to-spec` publishes, commit the schema change on a feature branch, `<issue number>-<short-name>` from `origin/main`, and open a draft pull request into `main` that the issue links. A new schema file takes the nine sections of `docs/schema/local-game.md`; each criterion takes a stable ID, `C<n>`. The issue cites criteria by ID, such as `local-game#C10`, and leaves their wording to the schema. Done when the product owner approves the schema commit on the issue.
2. **Tickets**, started by the product owner: `to-tickets` on the feature issue. Slice by platform: each ticket is one platform's complete path through a set of criteria, labelled `platform:ios` or `platform:android`, with those criterion IDs as its acceptance checkboxes. A criterion that cites another schema file's criterion, as `saved-items#C3` might cite `playback#C27`, puts that ID on the ticket as a checkbox of its own, so the build shows a test for it. Every criterion the feature names appears on one iOS ticket and one Android ticket; a small feature without a service is exactly two tickets. A ticket is blocked only by tickets of its own platform, or by a service ticket where the feature has one (A feature with a service). Done when the product owner approves the breakdown and the sub-issues exist.
3. **Build**, started by the product owner: `implement-spec` on the feature issue, from the main checkout. The feature branch is its integration branch and step 1's draft pull request is its pull request, so it creates neither. Each implementer builds one ticket on `<feature branch>-<ticket number>-<platform>`, reads this file first, and adds to what `tdd` says the interaction checks in `docs/testing.md` on a simulator or emulator. Before it reports done, it comments on its ticket each criterion with the test or device check that shows it, and the whole suite's result. A product or UX question stops that ticket and goes to the product owner with options and a recommendation. The closing `code-review` takes `origin/main` as its fixed point, checks each criterion against the schema and each platform against its convention reference, and reruns both suites; its findings go to one implementer per platform. Done when the feature's pull request is ready for review and the product owner has been told what to try and what only a person can check, such as spoken VoiceOver and TalkBack output.
4. **Accept**, by the product owner. `scripts/run-both <feature branch>` puts both apps in front of them. They accept, or return it naming the platform and the problem, and they squash-merge the feature's pull request into `main`. Done when `gh pr view` shows that pull request `MERGED` and the feature issue is closed.

A **follow-up** ticket names no criteria, such as a tidy-up, and has no feature above it. It skips steps 1 and 2: `implement` builds and reviews it on its own branch, `<issue number>-<short-name>` from `origin/main`, and step 4 ends it with a pull request into `main` that closes the ticket.

## A feature with a service

A **service** is code both apps reach over a network and neither app contains, such as a backend. Its **contract** is everything the apps and the service say to each other: each request, reply and error, and what repeating a request does. A feature that adds or changes a service follows the four steps with the additions below. Every other feature skips this section, including one whose apps call a service it leaves as it is.

1. **Spec.** The feature issue says that the service changes and holds the product owner's decisions about it, such as what it keeps and for how long. The schema still holds only what a person sees, hears, does and has saved, and both apps still meet every criterion. A change the apps already released couldn't work with, in the contract or in what the service has stored, is a question for the product owner at this step.
2. **Tickets.** Add a service ticket, labelled `service`: the contract, the service's behaviour behind it, and its tests. Its checkboxes are the criteria whose outcome the service decides, each for the service's side of it, and that the contract is written. Those criteria stay on both platform tickets too, so a small feature is three tickets. A platform ticket is blocked by the service ticket only when its criteria can't be shown without what that ticket delivers; a platform ticket that never calls the service starts at once. A larger feature slices the service as it slices each platform, and each platform ticket waits only for the service ticket it calls.
3. **Build.** The service implementer builds on `<feature branch>-<ticket number>-service`, from the schema and the feature issue, and reads neither app's code. Its tests drive the service through the contract, as an app would, each with a data store of its own, and cover what a phone does to a service: the same request twice, a reply that is lost, two requests at once, and a restart. Each platform implementer reads the schema and the contract, never the service's code, and runs its device checks against a service instance started from its own worktree. A builder that finds the contract wrong or short stops and reports it: the contract changes in one service commit on the feature branch, which both platforms take in, and neither app works round it. The closing `code-review` also checks the service and each app against the contract, reruns the service's suite, and runs both apps together against one instance as `docs/testing.md` says; the service's findings go to one implementer of its own.
4. **Accept.** The product owner tries both apps against an instance built from the feature branch, started as App settings says before `scripts/run-both`. A build they return names a platform or the service.

- **One contract for both apps.** The service treats the two apps alike; a request or reply only one of them uses is a difference for **Deliberate platform differences**.
- **The service's own rules** are in the README in its folder: its stack, and how to test and run it. The feature that creates the service writes that file, and later builds and reviews follow it as each platform follows its convention reference.
- **A service people use belongs to the product owner.** Sessions run local instances only. Deploying, and changing or reading a deployed service's data, are the product owner's to do or to ask for by name. Keys, passwords and deployed addresses stay out of the repository, issues and logs.

## Working in parallel

Both platforms of a feature build at once, and several features may be in flight on this one machine. Every session and sub-agent therefore **isolates** its work:

- **A worktree of its own**, beside the repository and named after its branch: `../cute-<branch>`, or `../cute-<branch>-review` for a review. The main checkout stays on `main` with a clean tree; it is where `implement-spec` starts and nothing is edited.
- **A device of its own**, addressed by its ID in every command: an iOS simulator created for the session and named after its worktree, or a read-only instance of the shared Android emulator `cute-api36` on its own port, started and stopped as Android rule 8.8 says. Check the iOS runtime or that emulator exists before starting a ticket, and ask the product owner if it doesn't.
- **A service instance of its own**, when its work calls a service: started from its worktree on a free port, with its data inside the worktree.
- **Build output inside its worktree**: pass `-derivedDataPath <worktree>/.build/DerivedData` to `xcodebuild`. Gradle already builds per project folder.
- **It removes its worktree and simulator, and stops its emulator and service instances, when its step is done.** A worktree someone else left is reused if `git status` is clean, and otherwise raised with the product owner.
- **It stops only what it started.** Gradle daemons, the `adb` server and the Simulator service are shared by every session on the machine: leave them running, and leave Gradle daemons to expire. `./gradlew --stop` stops every session's daemons and ends their builds.

**Two features on one schema file.** Before adding a criterion, check open pull requests for other features changing the same file, and take criterion IDs none of them uses. The feature that merges second takes in `main` and resolves the schema before its builds are accepted.

## Where to look

- `docs/conventions/ios.md`, `docs/conventions/android.md`: read your platform's before building or reviewing it. Rule numbers below cite them.
- `docs/testing.md`: the interaction checks every build runs on a device.
- `scripts/hooks/`: the commit checks on whitespace and each schema file's shape. A new clone turns them on with `scripts/hooks/install`.
- `GLOSSARY.md`: use its terms in the schema, the code and the tests. Game and match are different things.

The process in this file, the convention references, `docs/schema-template.md` and `scripts/hooks/` came from the template `ajmccall/dual-native`. Change them there first; the change then arrives here as a pull request. The app's own description, settings, paths and deviations are changed here.

## Agent skills

What Matt Pocock's skills ask a project to tell them:

- **Issue tracker:** GitHub Issues on `ajmccall/cute`, through `gh`. A ticket is a sub-issue of its feature, with GitHub's blocked-by links.
- **Triage label:** `ready-for-agent` on a published feature or ticket.
- **Domain docs:** `GLOSSARY.md` at the root; decision records in `docs/adr/`, created when the first one is written.

## App settings

- **App identifier:** `md.alasdair.cute` for the iOS bundle ID and Android `applicationId` and `namespace`.
- **iOS:** minimum iOS 26; Xcode 27.0, iOS SDK 27.0.
- **Android:** minSdk 36, compileSdk 37 at minor release 2, targetSdk 36; Java 21.
- **Android JDK** (Android rule 7.1): set `JAVA_HOME` to Android Studio's bundled JBR, `/Applications/Android Studio.app/Contents/jbr/Contents/Home`. On the product owner's machine `~/.gradle/gradle.properties` points Gradle at JDK 17, so pass `-Dorg.gradle.java.home="$JAVA_HOME"` to every Gradle command.
- **Android colour** (Android rule 3.5): dynamic colour where supported.
- **Service** (A feature with a service): `server/`, with its contract in `server/contract/` and its technical spec in `docs/online-game-service.md`. Test it with `npm ci && npm test` in `server/`. `server/README.md` says how to start a local instance over HTTPS and how each app is pointed at it. It isn't deployed: for a playtest it runs on the operator's Mac.
- **Design:** each platform's standard components.
