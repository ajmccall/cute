package md.alasdair.cute

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import md.alasdair.cute.localgame.BoardRoute
import md.alasdair.cute.onlinegame.OnlineEntryRoute
import md.alasdair.cute.onlinegame.OnlineGameRoute
import md.alasdair.cute.ui.theme.CuteTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CuteTheme {
                CuteNavigation(
                    local = { BoardRoute() },
                    online = { resume, up -> OnlineEntryRoute(onResume = resume, onUp = up) },
                    game = { OnlineGameRoute() }
                )
            }
        }
    }
}
