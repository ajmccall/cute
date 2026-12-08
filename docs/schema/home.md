# Home

Players choose Pass-and-play or Online play before entering either mode. Home is the launch destination on both apps, with the same content and behaviour presented through each platform's standard native controls.

## Data

No new saved data. Home does not store a selected mode, a separate game, or a preference to bypass the menu. The existing local match and online seat or pending requests remain separate and owned by their features. The current navigation location is kept when the app returns from the background; a fresh launch starts at Home instead.

## States

**Navigation.** States: home, local board, online flow. Initial: home on fresh launch, including when a local match or online seat already exists. Online flow contains the existing Online play entry, Join game, waiting and board destinations; this is not a new player mode.

| From | Event | Guard | To | Effect |
|---|---|---|---|---|
| home | Choose Pass-and-play | — | local board | Open the existing local board and restore its saved match, or the initial board when no save exists. Never replace a saved match merely by choosing the mode. |
| home | Choose Online play | — | online flow | Open the existing Online play entry with its Join game or Resume online game behaviour. Choosing the mode is not a join or a game action. |
| local board | Native back | — | home | Leave the board without changing its committed match or answering a pending double. |
| online flow | Native back towards Home | — | online flow or home | Go back one level through the existing online hierarchy; back from Online play entry reaches Home. Keep the saved seat and any pending join or action. |
| any | Return from background | App process and current navigation remain active | same | Keep the current screen, applying the existing mode's foreground refresh rules where relevant. |
| any | Fresh launch | — | home | Show the menu without discarding either mode's saved data. |

Leaving a mode is navigation, not resignation, decline, cancellation of a saved answer, or forfeiture. Native back remains available during a pending doubling decision. A return to local play restores the last committed step, including either automatic-answer step without revealing a saved first answer; returning to online play follows the existing checking and retry rules. Existing promotion and confirmation dialogs keep their native dismiss/cancel behaviour; no unconfirmed choice becomes a game action through navigation.

## Screens and surfaces

| Destination | Kind | Opens from | Returns to |
|---|---|---|---|
| Home | root | Fresh launch; native back from either mode | Platform-standard root behaviour |
| Board | destination | Home, Pass-and-play | Home |
| Online play | entry | Home, Online play | Home |

No new dialog, sheet or overlay. Online descendants retain their existing one-level back navigation towards Online play and then Home.

## Component roles

| Element | Role | Meaning | Content and behaviour |
|---|---|---|---|
| Home.title | heading | App name | Cute. |
| Home.subtitle | supporting text | Expanded app name | Chess Up To Eleven. |
| Home.local | navigation | Play on one phone | Fixed Pass-and-play label and description. Opens the local board; does not create a replacement match. |
| Home.online | navigation | Play on separate phones | Fixed Online play label and description. Opens the existing online entry, not an invite form or board directly. |
| Home.layout | menu | Choose a mode | Title and subtitle precede the two vertically stacked choices, Pass-and-play first. Neither mode is preselected. Standard native controls and typography, with text wrapping or scrolling as needed for accessibility. No game preview, score summary or dynamic Resume label. |

## Interface text

| Key | Text | Notes |
|---|---|---|
| title | Cute | App title. |
| subtitle | Chess Up To Eleven | Beneath the title. |
| local | Pass-and-play | Fixed navigation label, even with an existing match. |
| localDescription | Two players on one phone. Play a match to 15 points. | Supporting text for Pass-and-play. |
| online | Online play | Fixed navigation label, even with a saved seat or pending join. |
| onlineDescription | Two players on separate phones using the same Wi-Fi. | Describes the current playtest, not internet matchmaking. |

## Deliberate platform differences

None at the schema's level. Both apps use their platform's standard controls, appearance and native back navigation. iOS keeps system Back and edge-swipe back; Android keeps native Up/Back and predictive back. Both navigate one level at a time towards Home without performing game actions.

## Non-goals

Settings, instructions or tutorials, additional play modes, new online hosting or internet capabilities, matchmaking, game-rule changes, save-format changes, Home game previews or score summaries, Home-level Resume labels, decorative artwork, animation, a custom cross-platform visual skin, and expanded phone/tablet support.

## Links to other features

- [Local game](local-game.md): owns the board, match, saves, errors and pending doubling decisions. Its board now opens from Home instead of launch.
- [Online game](online-game.md): owns joining, resuming, waiting, connection status, seats and pending requests. Its entry now opens from Home instead of the local board. The existing Join game and Resume online game labels stay within that flow.

## Acceptance criteria

- **C1.** A fresh launch on either platform shall show Home, even with a saved local match, an online seat or a pending join. Returning from the background to an app that is still running shall keep the current screen rather than send the player Home; existing online foreground refresh behaviour still applies.
- **C2.** Home shall show Cute, then Chess Up To Eleven, then two vertically stacked choices in this order: Pass-and-play with “Two players on one phone. Play a match to 15 points.”, and Online play with “Two players on separate phones using the same Wi-Fi.” Neither shall be preselected. Labels and descriptions shall remain the same with or without saved games, without Resume labels, scores or board previews on Home.
- **C3.** Choosing Pass-and-play shall open the existing local board, restoring the saved match or showing the initial board when no save exists, as in local-game#C1. Choosing the mode shall not replace a match or alter its position, turn, stake, result, captures, match totals or testing setting. A saved-game read failure shall retain the existing safe failure behaviour of local-game#C5, not appear to be a fresh match.
- **C4.** Choosing Online play shall open the existing online entry screen, with Join game when appropriate and Resume online game for a saved seat or pending join. Home shall not bypass that entry to open the invite form or board, and shall not claim a seat merely because the mode was chosen.
- **C5.** Native back navigation shall lead from the local board to Home and one level at a time through online destinations to Home, including while a double is pending. Leaving shall not resign, decline, resolve or reset a game, forfeit a seat, or cancel a saved request. Returning shall restore local committed decisions without revealing a saved first automatic answer as in local-game#C25, and preserve online pending joins, unresolved actions and seats with the existing checking rules in online-game#C4, online-game#C8 and online-game#C12.
- **C6.** Both apps shall present the same Home content and behaviour using standard native components and typography, without decorative artwork, animation or a custom matching visual skin. iOS system Back and edge-swipe back, and Android native Up/Back and predictive back, shall remain available within the mode hierarchy.
- **C7.** At the platform's largest supported accessibility text size, Home's title, subtitle, labels and descriptions shall remain readable and both choices reachable and actionable, with wrapping or scrolling rather than truncated content. VoiceOver and TalkBack shall identify each choice by its label and description, in the displayed order, and allow activation without relying on decoration or colour.
- **C8.** Navigating Home → either mode → Home → the other mode, or relaunching between those steps, shall keep the saved local match separate from the online seat and pending requests. Choosing a mode shall neither replace the other mode's data nor change game state merely through navigation; online entry and return may fetch the latest committed server state as already specified.
