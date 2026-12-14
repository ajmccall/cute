# Current-app references

These are the existing apps at revision `f1fd9bb`, captured on an iPhone 17e simulator (iOS 27.2) and `cute-api36` Android emulator (API 36), using synthetic game state, portrait, light appearance and default text size. They show what exists today, not what should be copied. The [scene sheet](scenes.md) defines the shared input for proposals, including any details that scroll out of view in the existing apps.

| Current screen | iOS | Android |
|---|---|---|
| Home | [Home](images/ios-home.png) | [Home](images/android-home.png) |
| Active Pass-and-play | [Board and status](images/ios-active.png) | [Board and status](images/android-active.png) · [scrolled to actions](images/android-active-actions.png) |
| Pending voluntary double | [White's response](images/ios-pending.png) | [White's response](images/android-pending.png) |
| Online play entry (extra context, not a comparison scene) | [Join game](images/ios-online.png) | [Join game](images/android-online.png) |

## Existing assets

- [Android legacy launcher icon](assets/android-legacy-launcher.png) and [round variant](assets/android-legacy-launcher-round.png): stock Android artwork, included only to show what is being replaced. It is not Cute artwork or an asset to build on.
- iOS has an empty custom app-icon asset set and a system-generated launch screen. The current wordmark is text, the board is drawn in the UI, the pieces use platform Unicode chess glyph rendering, and the stake is displayed as text. There is no shared board, piece, cube, wordmark or logo artwork to supply. Don't extract and redistribute system font glyphs from these screenshots as final assets; propose original or appropriately licensed artwork and identify its source.
