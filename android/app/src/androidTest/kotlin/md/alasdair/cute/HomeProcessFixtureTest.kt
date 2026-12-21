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
import md.alasdair.cute.onlinegame.OnlineTarget
import md.alasdair.cute.onlinegame.PendingRequest
import md.alasdair.cute.onlinegame.PendingRequestKind
import md.alasdair.cute.onlinegame.PlayerSignIn
import md.alasdair.cute.onlinegame.SecurePendingRequestStore
import md.alasdair.cute.onlinegame.SecurePlayerSignInStore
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
        val signInFile = context.noBackupFilesDir.resolve(OnlineStoreModule.SIGN_IN_FILE)
        val requestFile = context.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_REQUEST_FILE)
        val actionFile = context.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_ACTION_FILE)
        signInFile.delete()
        actionFile.delete()
        if (fixture == "seat") {
            requestFile.delete()
            SecurePlayerSignInStore(signInFile, OnlineStoreModule.SIGN_IN_KEY).save(
                PlayerSignIn("https://127.0.0.1:9", "fixture-player", "fixture-token", "Ada")
            )
        } else if (fixture == "pending") {
            SecurePlayerSignInStore(signInFile, OnlineStoreModule.SIGN_IN_KEY).save(
                PlayerSignIn("https://127.0.0.1:9", "fixture-player", "fixture-token", "Ada")
            )
            SecurePendingRequestStore(requestFile, OnlineStoreModule.PENDING_REQUEST_KEY).save(
                PendingRequest(
                    "fixture-player",
                    "https://127.0.0.1:9",
                    PendingRequestKind.Join,
                    "00000000-0000-4000-8000-000000000001",
                    OnlineTarget.Fifteen
                )
            )
        } else {
            requestFile.delete()
        }
        Unit
    }
}
