# Home

Players choose Pass-and-play or Online play before entering either mode. Home is the launch destination on both apps, under the Chess Up to 11 lockup, with the same content and behaviour in the app's own visuals from the design source on both platforms. Home also owns what is true of the whole app: its name, its launch, its one fixed theme and its native Back.

## Data

No new saved data. Home does not store a selected mode, a separate game, a preference to bypass the menu, or an appearance setting. The existing local match and online seat or pending requests remain separate and owned by their features. The current navigation location is kept when the app returns from the background; a fresh launch starts at Home instead.

## States

**Navigation.** States: launching, home, local board, online flow. Initial: launching on a fresh launch, then home, including when a local match or online seat already exists. Online play owns its destinations below the entry; this is not a new player mode.

| From | Event | Guard | To | Effect |
|---|---|---|---|---|
| launching | App ready | — | home | Replace the launch screen with Home. Launching never opens a mode or changes saved data. |
| home | Choose Pass-and-play | — | local board | Open the existing local board and restore its saved match, or the initial board when no save exists. Never replace a saved match merely by choosing the mode. |
| home | Choose Online play | — | online flow | Open the Online play entry. Online play decides what to offer there. Choosing the mode is not a join or a game action. |
| local board | Native back | — | home | Leave the board without changing its committed match or answering a pending double. |
| online flow | Native back towards Home | — | online flow or home | Go back one level through the existing online hierarchy; back from Online play entry reaches Home. Keep the saved seat and any pending join or action. |
| any | Return from background | App process and current navigation remain active | same | Keep the current screen, applying the existing mode's foreground refresh rules where relevant. |
| any | Fresh launch | — | launching | Show the launch screen, then Home, without discarding either mode's saved data. |

Leaving a mode is navigation, not resignation, decline, cancellation of a saved answer, or forfeiture. Native back remains available during a pending doubling decision. A return to local play restores the last committed step, including either automatic-answer step without revealing a saved first answer; returning to online play follows the existing checking and retry rules. Promotion choice, confirmations and the More sheet close on Back without acting; no unconfirmed choice becomes a game action through navigation.

## Screens and surfaces

| Destination | Kind | Opens from | Returns to |
|---|---|---|---|
| Home | root | Fresh launch, after the launch screen; native back from either mode | Platform-standard root behaviour |
| Board | destination | Home, Pass-and-play | Home |
| Online play | entry | Home, Online play | Home |

No dialog, sheet or overlay on Home. Online descendants retain their existing one-level back navigation towards Online play and then Home.

| Surface | Shown on | Shown while | Notes |
|---|---|---|---|
| Launch screen | Before Home | launching | iOS: a launch screen with the lockup centred on the app's ground. Android: the system splash screen on the app's ground, with the mark as its icon and the wordmark as its branding image. The design source holds both artworks. The hand-off to Home has no animation of its own. |
| Back | Every destination below Home | Always, including during a pending decision and while a request is unresolved | iOS: the system back button, a chevron with the previous screen's name, and the edge swipe. Android: the top app bar's up arrow, and system back, with predictive back where the system offers it. Each goes up one level; neither answers, resigns, cancels or confirms anything. |

## Component roles

| Element | Role | Meaning | Content and behaviour |
|---|---|---|---|
| Home.title | wordmark | The app's name as artwork | The Chess Up to 11 lockup from the design source, never re-set as text. It keeps its size at every text size. Screen readers read it as one heading, “Chess Up to 11”. |
| Home.local | mode-option | Play on one phone | The whole row is one button: the fixed Pass-and-play label and description, with a forward arrow. Opens the local board; does not create a replacement match. |
| Home.online | mode-option | Play on separate phones | As Home.local, with the fixed Online play label and description. Opens the existing online entry, not an invite form or board directly. |
| Home.layout | menu | Choose a mode | The lockup precedes the two vertically stacked choices, Pass-and-play first, in the app's own visuals from the design source. Neither mode is preselected. Text wraps and the screen scrolls as needed for accessibility. No game preview, score summary or dynamic Resume label. |

## Interface text

| Key | Text | Notes |
|---|---|---|
| title | Chess Up to 11 | The app's full name: the lockup's heading on Home, the name in About (local-game) and the store listings when there are any. |
| launcherLabel | Up to 11 | The app's name under its icon, on both platforms. |
| modes | Choose how to play | Accessibility label of the list of the two choices. |
| local | Pass-and-play | Fixed navigation label, even with an existing match. |
| localDescription | Two players on one phone. Play a match to 15 points. | Supporting text for Pass-and-play. |
| online | Online play | Fixed navigation label, even with a saved seat or pending join. |
| onlineDescription | Two players on separate phones using the same Wi-Fi. | Describes the current playtest, not internet matchmaking. |

## Deliberate platform differences

Each follows the Native differences of the approved design handoff ([Pull and approve the round-three design handoff](https://github.com/ajmccall/cute/issues/158#issuecomment-7823332676)).

- iOS and Android: Back is each platform's own. iOS: the system back button, a chevron with the previous screen's name, and the edge swipe. Android: the top app bar's up arrow and system back, with predictive back where available. Both go up one level and never perform a game action (people already know their platform's Back; approved in the handoff's Behaviour changes and decisions).
- iOS and Android: on a cold start iOS shows a launch screen with the lockup centred; Android shows the system splash screen, with the mark as its icon and the wordmark as its branding image, which is what the platform's splash screen allows ([round-two decisions](https://github.com/ajmccall/cute/issues/140#issuecomment-7818595933)).
- iOS and Android: text follows Dynamic Type up to the largest accessibility size (AX5) on iOS, and the font scale up to 200%, nonlinearly, on Android. Each platform's largest size is where the stacked layouts and scrolling are checked (each platform's own text-size scale; handoff Native differences).
- iOS and Android: touch targets are at least 44 points on iOS and at least 48 dp on Android (each platform's minimum, iOS rule 5.2 and Android rule 5.2; [Can both native teams build from the approved design handoff?](https://github.com/ajmccall/cute/issues/150#issuecomment-7819457695)).

## Non-goals

Settings on Home, instructions or tutorials, additional play modes, new online hosting or internet capabilities, matchmaking, game-rule changes, save-format changes, Home game previews or score summaries, Home-level Resume labels, a theme setting or an appearance that follows the device's dark mode, increased-contrast setting or dynamic colour, an animated launch, and expanded phone/tablet support. Store listings are outside the apps.

## Links to other features

- [Local game](local-game.md): owns the board, match, saves, errors and pending doubling decisions, and the game screen that Online play shares, including More and About. Its board now opens from Home instead of launch.
- [Online game](online-game.md): owns what the entry offers, including sign-in, joining and resuming. Its entry opens from Home, not from the local board.

## Acceptance criteria

- **C1.** A fresh launch on either platform shall show Home, even with a saved local match, an online seat or a pending join. Returning from the background to an app that is still running shall keep the current screen rather than send the player Home; existing online foreground refresh behaviour still applies.
- **C2.** Home shall show the Chess Up to 11 lockup, read by screen readers as one heading, “Chess Up to 11”, then two vertically stacked choices in this order: Pass-and-play with “Two players on one phone. Play a match to 15 points.”, and Online play with “Two players on separate phones using the same Wi-Fi.” Neither shall be preselected. Labels and descriptions shall remain the same with or without saved games, without Resume labels, scores or board previews on Home.
- **C3.** Choosing Pass-and-play shall open the existing local board, restoring the saved match or showing the initial board when no save exists, as in local-game#C1. Choosing the mode shall not replace a match or alter its position, turn, stake, result, captures, match totals or testing setting. A saved-game read failure shall retain the existing safe failure behaviour of local-game#C5, not appear to be a fresh match.
- **C4.** Choosing Online play shall open the Online play entry, which determines the available actions as specified in online-game#C30 and online-game#C17. Home shall not bypass that entry or claim a seat merely because the mode was chosen.
- **C5.** Native back navigation shall lead from the local board to Home and one level at a time through online destinations to Home, including while a double is pending. Leaving shall not resign, decline, resolve or reset a game, forfeit a seat, or cancel a saved request. Returning shall restore local committed decisions without revealing a saved first automatic answer as in local-game#C25, and preserve online pending joins, unresolved actions and seats with the existing checking rules in online-game#C4, online-game#C8 and online-game#C12.
- **C6.** Both apps shall present the same Home content and behaviour in the app's own visuals from the design source, not each platform's standard-only look: the lockup over the two mode rows, each row one button.
- **C7.** At the platform's largest supported accessibility text size, the lockup shall keep its size while Home's labels and descriptions grow, remain readable without truncation, and both choices remain reachable and actionable, the screen scrolling as needed. VoiceOver and TalkBack shall read the heading “Chess Up to 11” first, then identify each choice by its label and description, in the displayed order, and allow activation without relying on decoration or colour.
- **C8.** Navigating Home → either mode → Home → the other mode, or relaunching between those steps, shall keep the saved local match separate from the online seat and pending requests. Choosing a mode shall neither replace the other mode's data nor change game state merely through navigation; online entry and return may fetch the latest committed server state as already specified.
- **C9.** The name under the app's icon shall be “Up to 11” on both platforms, and the app's full name, “Chess Up to 11”, shall appear on Home and in About (local-game#C34). Neither app shall show a player the name “Cute” or “Chess Up To Eleven”.
- **C10.** On a fresh launch, iOS shall show a launch screen with the lockup centred, and Android the system splash screen with the mark as its icon and the wordmark as its branding image, each on the app's ground as the design source draws it, before Home appears.
- **C11.** Every screen shall look the same whatever the device's light or dark appearance, increased-contrast or dynamic-colour setting: the app has one fixed theme, and no setting changes it.
- **C12.** Every screen below Home shall offer the platform's own Back: on iOS the system back button showing the previous screen's name, and the edge swipe; on Android the top app bar's up arrow, and system back, including predictive back where the system offers it. Back shall go up one level, closing an open More sheet, confirmation or promotion choice without acting, and shall never answer, resign, cancel or confirm anything.
