package md.alasdair.cute.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * A layer over the whole screen, top app bar included, in a window of its own, so screen
 * readers stay inside it while it is open (design: More, a sheet over the screen washed in
 * paper). It draws edge to edge: [content] keeps itself clear of the system bars and draws its
 * own wash, since the system's dim isn't the design's. The bars keep dark icons, as on paper
 * everywhere (home#C11). Back calls [onDismissRequest]; nothing else closes it.
 */
@Composable
fun ScreenLayer(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let {
                it.setDimAmount(0f)
                WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightStatusBars = true
                    isAppearanceLightNavigationBars = true
                }
            }
        }
        content()
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun ScreenLayerPreview() {
    CuteTheme {
        ScreenLayer(onDismissRequest = {}) {
            Box(
                Modifier.fillMaxSize().background(CuteTheme.colors.paper.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center
            ) {
                Text("Over the whole screen", style = CuteTheme.type.body)
            }
        }
    }
}
