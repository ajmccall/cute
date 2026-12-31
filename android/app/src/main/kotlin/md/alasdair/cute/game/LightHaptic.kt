package md.alasdair.cute.game

import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * Gives the app's one light haptic (local-game#C29, online-game#C86). It is the system's own
 * feedback, so the phone's haptics setting applies.
 */
internal fun HapticFeedback.light() = performHapticFeedback(HapticFeedbackType.Confirm)
