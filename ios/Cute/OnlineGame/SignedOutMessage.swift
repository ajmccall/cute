import SwiftUI

/// Shown instead of game data once a check confirms the saved sign-in is invalid: the message under Online play's
/// headline, laid out as a screen outside a game. Back returns to Online play, which offers signing in again.
struct SignedOutMessage: View {
    let notice: OnlineAccess.SignedOutNotice

    var body: some View {
        OutsideGameScreen(String(localized: "Online play")) {
            OutsideGameParagraph(Self.text(notice))
        }
    }

    static func text(_ notice: OnlineAccess.SignedOutNotice) -> String {
        switch notice {
        case .invalidSignIn: String(localized: "You’ve been signed out. Sign in again to continue.")
        case .signInFailed: String(localized: "Couldn’t sign in with Google. Try again.")
        case .serviceUnreachable: String(localized: "Couldn’t reach the online game service.")
        case .unreadable: String(localized: "Couldn’t open your saved sign-in.")
        }
    }
}
