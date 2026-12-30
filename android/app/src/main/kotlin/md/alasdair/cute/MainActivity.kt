package md.alasdair.cute

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import java.util.UUID
import md.alasdair.cute.localgame.BoardRoute
import md.alasdair.cute.onlinegame.OnlineEntryRoute
import md.alasdair.cute.onlinegame.OnlineGameRoute
import md.alasdair.cute.onlinegame.OnlineNameRoute
import md.alasdair.cute.ui.theme.CuteTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Android can restore a stopped task after killing its process. That is a fresh
        // launch, not a foreground return: only restore UI state from this same process.
        super.onCreate(savedInstanceState?.takeIf { it.getString(PROCESS_KEY) == processInstance })
        // Dark bar icons on paper whatever the phone's appearance: the one fixed theme.
        val paperBars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = paperBars, navigationBarStyle = paperBars)
        setContent {
            CuteTheme {
                CuteNavigation(
                    local = { home -> BoardRoute(onHome = home) },
                    online = { resume, chooseName, up ->
                        OnlineEntryRoute(
                            onResume = resume,
                            onChooseName = chooseName,
                            onUp = up
                        )
                    },
                    name = { done -> OnlineNameRoute(onDone = done) },
                    game = { backToEntry, chooseName, home ->
                        OnlineGameRoute(
                            onSignedOut = backToEntry,
                            onPlayAgain = backToEntry,
                            onChangeName = chooseName,
                            onHome = home
                        )
                    }
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(PROCESS_KEY, processInstance)
        super.onSaveInstanceState(outState)
    }

    private companion object {
        const val PROCESS_KEY = "cute-process-instance"
        val processInstance = UUID.randomUUID().toString()
    }
}
