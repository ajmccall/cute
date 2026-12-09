package md.alasdair.cute

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.data.AutomaticDecision
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.FileGameRepository
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.OnlineSeat
import md.alasdair.cute.onlinegame.PendingJoin
import md.alasdair.cute.onlinegame.PreferencesOnlineSeatStore
import md.alasdair.cute.onlinegame.SecurePendingJoinStore
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Save/request setup only. check-home-process.py drives the actual app in separate processes. */
@RunWith(AndroidJUnit4::class)
class HomeProcessFixtureTest {
    @Test fun seedLaunchState() = runBlocking {
        val fixture = InstrumentationRegistry.getArguments().getString("homeFixture")
        assumeTrue(
            fixture in
                listOf(
                    "local",
                    "seat",
                    "pending",
                    "voluntary",
                    "automatic-first",
                    "automatic-second"
                )
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = FileGameRepository(
            context.filesDir.resolve(FileGameRepository.FILE_NAME),
            Dispatchers.IO
        )
        repository.save(
            GameRecord(
                positionFromFen("4k3/8/8/8/4P3/8/8/4K2R b K - 0 1"),
                null,
                matchScore = MatchScore(6, 10),
                cube = DoublingCube(pending = fixture == "voluntary"),
                openingAvailable = fixture?.startsWith("automatic") != true,
                endgameAvailable = fixture?.startsWith("automatic") != true,
                automaticPending = when (fixture) {
                    "automatic-first" -> AutomaticDecision()
                    "automatic-second" -> AutomaticDecision(false)
                    else -> null
                }
            )
        )
        repository.saveAutomaticDoubles(true)
        val name = OnlineStoreModule.PREFERENCES_NAME
        context.deleteSharedPreferences(name)
        context.filesDir.resolve("online-seat.json").delete()
        val pendingFile = context.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_JOIN_FILE)
        pendingFile.delete()
        if (fixture == "seat") {
            PreferencesOnlineSeatStore(
                context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
                context.dataDir.resolve("shared_prefs/$name.xml")
            ).save(OnlineSeat("https://127.0.0.1:9", "home-process", "fixture"))
        } else if (fixture == "pending") {
            SecurePendingJoinStore(pendingFile, OnlineStoreModule.PENDING_JOIN_KEY).save(
                PendingJoin("https://127.0.0.1:9", "fixture-invite", "fixture-credential")
            )
        }
    }
}
