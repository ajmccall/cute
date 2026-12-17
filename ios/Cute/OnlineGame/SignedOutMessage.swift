import SwiftUI

/// Shown instead of game data once a check confirms the saved sign-in is invalid.
struct SignedOutMessage: View {
    let notice: OnlineAccess.SignedOutNotice

    var body: some View {
        Text(text)
    }

    private var text: String {
        switch notice {
        case .invalidSignIn: String(localized: "You’ve been signed out. Sign in again to continue.")
        case .signInFailed: String(localized: "Couldn’t sign in with Google. Try again.")
        case .serviceUnreachable: String(localized: "Couldn’t reach the online game service.")
        case .unreadable: String(localized: "Couldn’t open your saved sign-in.")
        }
    }
}
