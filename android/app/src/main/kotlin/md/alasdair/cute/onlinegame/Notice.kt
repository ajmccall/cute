package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Tells screen readers alone these [words] once, as what they are [about] comes. They then go,
 * so that they are never found beside a later state.
 */
@Composable
internal fun Notice(words: String?, about: Any? = words) {
    var saying by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(about) {
        saying = words
        delay(NOTICE)
        saying = null
    }
    val said = saying
    // Always here, as only a live region that was there before announces what it now says.
    Box(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            if (said != null) contentDescription = said else hideFromAccessibility()
        }
    )
}

/** How long the words of a notice stay for a screen reader to take. */
private val NOTICE = 5.seconds
