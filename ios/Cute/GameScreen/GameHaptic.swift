import UIKit

/// The one haptic the game gives: a light impact, when a cube gesture acts (local-game#C29) and, in an online game,
/// when either Player moves or the opponent uses the cube (online-game#C86).
enum GameHaptic {
    static func give() {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        #if DEBUG
        UITestHarness.noteHaptic()
        #endif
    }
}
