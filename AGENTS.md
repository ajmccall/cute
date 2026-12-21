# Cute

Cute is the codename of Chess Up to 11, a native iOS and Android chess app with a backgammon-style doubling cube. It is two apps built from one **schema**: `docs/schema/` says what a player sees, hears, does and has saved, in numbered acceptance criteria, and both apps match it. `docs/brief.md` says why. Players see the name Chess Up to 11, and "Up to 11" under the app icon. The repository, projects, targets, app identifier and code keep Cute.

Alasdair McCall (`@ajmccall`) is the product owner: he decides product and UX questions, approves each schema change, accepts each build and merges into `main`.

**Simplicity over completeness.** Unless explicitly required otherwise, prefer a simple solution for the common cases over a complex one for every case. In product decisions, business rules, code, scripts, documentation and processes, favour fewer states, transitions, rules and steps. Challenge complexity that buys little, even in the product owner's proposals. In review, flag unnecessary complexity rather than treating every uncovered edge case as a defect.

Leave even known edge cases unsupported without asking when the benefit doesn't justify the complexity and the consequences are minor. Prefer a clear, safe stop and manual intervention to elaborate recovery. Raise significant risks with the product owner. Preserve approved requirements and required checks.

**Online play is the default.** Scope new features, design decisions, prototypes and acceptance scenarios to online play. Take on pass-and-play work, including existing issues, only at the product owner's explicit request or when necessary to test an online feature. Keep any testing aid minimal. Shared functionality may benefit both modes without separate pass-and-play work.

This is a choice of play mode, not platform. Both native apps still follow the shared schema. Preserve existing functionality, approved criteria and required checks.

**Read `docs/process.md` before any work.** It holds parity, a feature from start to finish, a feature with a service, and how sessions share one machine. It and the files it lists under The template's files are copies from the template `ajmccall/dual-native`: change them there, never here. This file holds what is Cute's own.

## Where to look

- `docs/process.md`: the process, and where the convention references, the schema's rules and the commit checks are.
- `GLOSSARY.md`: use its terms in the schema, the code and the tests. Game and match are different things.
- `docs/scenarios.md`: Cute's own interaction scenarios, beside the checks in `docs/testing.md`.
- `docs/pr-checks.md`: what informational PR checks run, what they skip, and how to see runner use.
- **Design documents:** when a feature changes what a screen shows, or before touching the handoff, canvas or design system behind `docs/design/`, follow "How these design documents change" at the top of the [design handoff](https://claude.ai/artifact/NWAZ8myCkKnQaJLWtJVxhb). Engineering writes the feature's behaviour there; Design alone draws frames and changes the design system.
- **Manual Android playtest:** when the product owner asks to try a build on Android, follow [`docs/android-manual-playtest.md`](docs/android-manual-playtest.md) for the persistent emulator and matching local service.

## Agent skills

What Matt Pocock's skills ask a project to tell them:

- **Issue tracker:** GitHub Issues on `ajmccall/cute`, through `gh`. A ticket is a sub-issue of its feature, with GitHub's blocked-by links. See `docs/agents/issue-tracker.md`.
- **Claiming:** a ticket's assignee is its claim. Before building a ticket, assign it to yourself with `gh issue edit <n> --add-assignee @me`. If you are choosing work, choose only unassigned tickets: add `--search no:assignee` to the `gh issue list` you choose from. A ticket that `implement-spec` or the product owner hands you is yours to build, whoever it's assigned to. If you stop before the ticket is done, comment why on it and leave it assigned: the product owner unassigns it or hands it on.
- **Triage label:** `ready-for-agent` on a published feature or ticket. The five triage labels are in `docs/agents/triage-labels.md`.
- **Domain docs:** `GLOSSARY.md` at the root; decision records in `docs/adr/`, created when the first one is written. See `docs/agents/domain.md`.

Follow a named skill from its definition as your harness installed it: on Claude Code the `mattpocock-skills` plugin from Matt Pocock's own marketplace, on Pi its git package. If it isn't installed, stop and tell the product owner.

## App settings

- **Android emulator** (`docs/process.md`, Working in parallel): the shared emulator is `cute-api36`.
- **App identifier:** `md.alasdair.cute` for the iOS bundle ID and Android `applicationId` and `namespace`.
- **iOS:** minimum iOS 26; Xcode 27.0, iOS SDK 27.0.
- **Android:** minSdk 36, compileSdk 37 at minor release 2, targetSdk 36; Java 21.
- **Android JDK** (Android rule 7.1): set `JAVA_HOME` to Android Studio's bundled JBR, `/Applications/Android Studio.app/Contents/jbr/Contents/Home`. On the product owner's machine `~/.gradle/gradle.properties` points Gradle at JDK 17, so pass `-Dorg.gradle.java.home="$JAVA_HOME"` to every Gradle command.
- **Android colour** (Android rule 3.5): the design's one fixed paper theme, never dynamic colour (see Deviations).
- **Service** (`docs/process.md`, A feature with a service): `server/`, with its contract in `server/contract/` and its technical spec in `docs/online-game-service.md`. Test it with `npm ci && npm test` in `server/`. `server/README.md` says how to start a local instance over HTTPS and how each app is pointed at it. It isn't deployed: for a playtest it runs on the operator's Mac.
- **Online compatibility:** new features may require a fresh online game or database and coordinated server/app updates. Existing online games need not be preserved; add backwards compatibility or migration only when explicitly requested by the product owner. Running playtest data remains the operator's to reset.
- **Design:** the shared design in `docs/design/`, indexed by `docs/design/MANIFEST.md`. It owns how the app looks, lays out, moves and feels. The schema still owns behaviour, copy and accessibility labels, and copy in `docs/design/` is a proposal until the schema adopts it. A screen the design doesn't cover is built best effort from the design system: its tokens, its components and the rules of the nearest designed screen, with no new components or values, and with no change to what the screen does or says. The operating system's own surfaces, such as Google's sign-in, stay native. When no component fits, or a layout choice would change what a player sees or can do, it goes to the product owner. Each such screen is marked on its ticket, with captures from both platforms.
- **Android design system** (Android rule 3.6): extend `MaterialTheme` with the design's tokens. Material's dialogs, sheets, switches and buttons are restyled from the tokens, except where Deviations says otherwise. The cube, board and strips are custom and read their tokens through a `CompositionLocal`.

## Deviations

Each place where the whole app departs from a required rule of a convention reference, with what the app does instead and the product owner's decision behind it. A departure only one feature makes goes in that feature's schema file, under **Deliberate platform differences**.

- **Persistent manual Android playtest (Android rule 8.8).** The product owner chose a private writable device per host for manual handoffs so sign-in and certificate trust survive restarts. Automated and session-owned checks still use their own read-only devices.
- **One fixed theme.** Everything here follows from the design's one fixed paper theme, approved by Alasdair in [Which of three visual directions should Cute pursue?](https://github.com/ajmccall/cute/issues/140#issuecomment-7814699686) and [Can both native teams build from the approved design handoff?](https://github.com/ajmccall/cute/issues/150#issuecomment-7819457695):
  - Android uses no dynamic colour (Android rule 3.5).
  - iOS colour sets have one appearance, with no dark or increased-contrast variants (iOS rule 3.3).
  - The More sheet and confirmation dialogs are the design's own, not standard sheets and alerts, so they don't take Liquid Glass (iOS rule 3.2).
- **Android's More layer, confirmation panel and More switch are the design's own.** The More layer and the confirmation panel are custom, not Material's dialogs and sheets restyled from the tokens, and the More switch is the design's square track and knob, not Material's rounded pill. This departs from Android rule 3.6, as iOS's More sheet and dialogs depart from iOS rule 3.2. Alasdair approved it in [Redesign: Chess Up to 11's shared design on both apps](https://github.com/ajmccall/cute/issues/161#issuecomment-7864157049).
- **Board coordinates and the cube's numeral don't scale with text size.** They are sized with the board and the cube, as `docs/design/handoff.md` (Design values, "Not scaled") specifies, so they stay inside their squares and the cube at every text size. All other text scales. This departs from Android rule 5.4 and iOS rules 3.4 and 5.1. Alasdair approved the handoff that specifies it in [Can both native teams build from the approved design handoff?](https://github.com/ajmccall/cute/issues/150#issuecomment-7819457695).
