package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Target matchmaking and outcomes on the real local HTTPS service, with controlled Google
 * verification and the contract's own wire client as the peer (online-game#C2, C3, C4, C12,
 * C13, C34, C41, C42, C43, C48, C60, C61, C62). Run with a fresh service and fresh app data:
 * it reads the same files/online-match-test.json as OnlineMatchServiceTest.
 */
@RunWith(AndroidJUnit4::class)
class OnlineTargetServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    private fun input(): JSONObject? {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run with a fresh local HTTPS service", file.isFile)
        return JSONObject(file.readText())
    }

    private fun player(json: JSONObject, index: Int): PlayerSignIn =
        json.getJSONArray("players").getJSONObject(index).let {
            signedInPlayer(
                json.getString("baseUrl"),
                it.getString("playerKey"),
                it.getString("playerToken"),
                it.getString("name")
            )
        }

    private fun lookup(client: OnlineServiceClient, player: PlayerSignIn): ServiceReply.Game =
        client.lookup(player.playerToken) as ServiceReply.Game

    private fun openEntry() {
        await("Online play")
        rule.onNodeWithText("Online play").performClick()
    }

    private fun await(text: String) {
        rule.waitUntil(15_000) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitStatus(spoken: String) {
        rule.waitUntil(15_000) {
            rule.onAllNodes(hasTestTag("status")).fetchSemanticsNodes().any { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.joinToString().orEmpty() == spoken
            }
        }
    }

    private fun tap(text: String) {
        await(text)
        rule.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun assertStrip(side: Side, spoken: String) {
        rule.onNode(
            hasAnyAncestor(hasTestTag("strip-${side.name}")) and
                hasContentDescription(spoken)
        ).assertExists()
    }

    private fun answer(label: String) = rule.onNode(
        hasText(label) and hasClickAction() and !hasAnyAncestor(hasTestTag("actions"))
    )

    @Test
    fun aLostCommittedJoinReplyRetriesItsTargetAndTargetsWaitIndependently() {
        val json = input() ?: return
        val baseUrl = json.getString("baseUrl")
        val client = OnlineServiceClient(baseUrl)
        val live = HttpsServiceTransport()
        val dropping = DropFirstJoinReply(live)
        val ada = player(json, 0)
        val grace = player(json, 1)
        val amy = player(json, 2)
        val beth = player(json, 3)
        val requests = MemoryRequestStore()
        var repository by mutableStateOf(
            onlinePlayerRepository(
                signIns = MemorySignInStore(ada),
                requests = requests,
                transport = dropping
            )
        )
        rule.setContent { CuteTheme { key(repository) { TargetTestNavigation(repository) } } }
        openEntry()
        tap("7 points")
        tap("Play")

        await("Couldn’t reach the online game service.")
        rule.onAllNodes(hasText("Waiting for an opponent")).assertCountEquals(0)
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNode(hasTestTag("title") and hasText("Match to 7")).assertDoesNotExist()
        val dropped = checkNotNull(dropping.dropped)
        assertEquals(7, JSONObject(dropped).getInt("target"))
        val saved = checkNotNull(requests.saved) as PendingRequest.Join
        assertEquals(JSONObject(dropped).getString("joinId"), saved.requestId)
        assertEquals(OnlineTarget.Seven, saved.target)

        tap("Retry")
        await("Waiting for an opponent")
        assertEquals("Retry sends the identical join and target", dropped, dropping.retry)
        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
            .assertContentDescriptionEquals("Match to 7 points")
        rule.onNodeWithText("We’ll keep looking for up to 24 hours, even if you leave.")
            .assertExists()
        rule.onNodeWithText("Cancel waiting").assertExists()
        rule.onAllNodes(hasText("White", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Black", substring = true)).assertCountEquals(0)
        rule.onNodeWithTag("board").assertDoesNotExist()

        // Grace waits at 15 while Ada waits at 7; each pair then matches independently.
        val graceJoin = client.matchmake(
            grace.playerToken,
            UUID.randomUUID().toString(),
            OnlineTarget.Fifteen
        ) as ServiceReply.Game
        assertEquals(Snapshot.State.Waiting, graceJoin.game.state)
        assertEquals(15, graceJoin.game.match.target)
        val adaWaiting = lookup(client, ada)
        assertEquals(Snapshot.State.Waiting, adaWaiting.game.state)
        assertEquals(7, adaWaiting.game.match.target)
        assertNotEquals(adaWaiting.game.match.id, graceJoin.game.match.id)

        val amyJoin = client.matchmake(
            amy.playerToken,
            UUID.randomUUID().toString(),
            OnlineTarget.Seven
        ) as ServiceReply.Game
        assertEquals(Snapshot.State.Playing, amyJoin.game.state)
        assertEquals(7, amyJoin.game.match.target)
        assertEquals(adaWaiting.game.match.id, amyJoin.game.match.id)
        val bethJoin = client.matchmake(
            beth.playerToken,
            UUID.randomUUID().toString(),
            OnlineTarget.Fifteen
        ) as ServiceReply.Game
        assertEquals(Snapshot.State.Playing, bethJoin.game.state)
        assertEquals(15, bethJoin.game.match.target)
        assertEquals(graceJoin.game.match.id, bethJoin.game.match.id)
        assertNotEquals(amyJoin.game.match.id, bethJoin.game.match.id)
        assertEquals(7, lookup(client, ada).game.match.target)
        assertEquals(15, lookup(client, grace).game.match.target)

        // A fresh phone without the saved request recovers Ada's confirmed match and target.
        val adaSeat = lookup(client, ada).seat
        rule.runOnIdle {
            repository = onlinePlayerRepository(
                signIns = MemorySignInStore(ada),
                transport = live
            )
        }
        openEntry()
        tap("Resume online match")
        awaitStatus(if (adaSeat == Side.White) "Your move." else "White to move.")
        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
            .assertContentDescriptionEquals("Match to 7 points")
        rule.onAllNodes(hasText("Waiting for an opponent")).assertCountEquals(0)
    }

    @Test
    fun aTargetOneMatchEndsAtItsTargetOnTheBoardAndPlayAgainReturnsToTheChoice() {
        val json = input() ?: return
        val baseUrl = json.getString("baseUrl")
        val client = OnlineServiceClient(baseUrl)
        val live = HttpsServiceTransport()
        val first = player(json, 4)
        val second = player(json, 5)
        client.matchmake(first.playerToken, UUID.randomUUID().toString(), OnlineTarget.One)
        client.matchmake(second.playerToken, UUID.randomUUID().toString(), OnlineTarget.One)
        val firstView = lookup(client, first)
        val white = if (firstView.seat == Side.White) first else second
        val black = if (firstView.seat == Side.White) second else first
        val joins = mutableListOf<String?>()
        val counting = ServiceTransport { method, url, credential, body ->
            if (method == "POST" && url.endsWith("/v1/me/joins")) joins += body
            live.request(method, url, credential, body)
        }
        val repository = onlinePlayerRepository(
            signIns = MemorySignInStore(white),
            transport = counting
        )
        rule.setContent { CuteTheme { key(repository) { TargetTestNavigation(repository) } } }
        openEntry()
        tap("Resume online match")
        awaitStatus("Your move.")
        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
            .assertContentDescriptionEquals("Match to 1 point")
        assertStrip(Side.White, "You, White, 0 points")
        assertStrip(Side.Black, "${black.name} is Black, 0 points")

        rule.onNode(hasText("Resign") and hasAnyAncestor(hasTestTag("actions")))
            .performScrollTo().performClick()
        await("Resign as White?")
        rule.onNodeWithText("Black wins 1 point and the match.").assertExists()
        rule.onNodeWithTag("confirm-action").performClick()

        await("You lost the match")
        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
            .assertContentDescriptionEquals("Match to 1 point")
        assertStrip(Side.White, "You, White, 0 points")
        assertStrip(Side.Black, "${black.name} is Black, 1 point")
        rule.onAllNodes(hasText("Next game")).assertCountEquals(0)
        answer("Play again").assertIsDisplayed()
        assertEquals(Snapshot.State.MatchOver, lookup(client, white).game.state)
        assertEquals(
            MatchResult(Side.Black, MatchResult.Reason.TargetReached),
            lookup(client, white).game.match.result
        )
        assertEquals(
            MatchResult(Side.Black, MatchResult.Reason.TargetReached),
            lookup(client, black).game.match.result
        )

        tap("Play again")
        await("Resume online match")
        rule.onNodeWithText("15 points").assertIsSelected()
        rule.onAllNodes(hasText("Waiting for an opponent")).assertCountEquals(0)
        assertEquals("Play again sends no join", emptyList<String?>(), joins)
        assertEquals(
            "the opponent keeps the final result independently",
            Snapshot.State.MatchOver,
            lookup(client, black).game.state
        )
        assertEquals(
            MatchResult(Side.Black, MatchResult.Reason.TargetReached),
            lookup(client, black).game.match.result
        )
    }

    @Test
    fun anUnreachableServiceOffersRetryWithoutOfferingPlayOrTheTargetChoice() {
        val json = input() ?: return
        val player = player(json, 6)
        val live = HttpsServiceTransport()
        var offline = true
        val transport = ServiceTransport { method, url, credential, body ->
            if (offline) throw IOException("service unreachable")
            live.request(method, url, credential, body)
        }
        val repository = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            transport = transport
        )
        rule.setContent { CuteTheme { key(repository) { TargetTestNavigation(repository) } } }
        openEntry()

        await("Couldn’t reach the online game service.")
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
        rule.onAllNodes(hasText("15 points")).assertCountEquals(0)

        offline = false
        tap("Retry")
        await("Play")
        rule.onNodeWithContentDescription("First to").assertExists()
        rule.onNodeWithText("15 points").assertIsSelected()
    }

    @androidx.compose.runtime.Composable
    private fun TargetTestNavigation(repository: OnlinePlayerRepository) {
        CuteNavigation(
            local = {},
            online = { resume, chooseName, up ->
                val entry = remember { OnlineEntryViewModel(repository) }
                OnlineEntryRoute(resume, chooseName, entry, up)
            },
            name = {},
            game = { backToEntry, _, _ ->
                val destination = remember { OnlineGameSeatViewModel(repository) }
                val state by destination.uiState.collectAsStateWithLifecycle()
                val matchId = (state as? OnlineEntryState.Ready)?.matchId
                if (matchId != null) {
                    val model = remember(matchId) { OnlineGameViewModel(matchId, repository) }
                    OnlineGameScreen(
                        model,
                        onHome = {},
                        onCancel = destination::cancelWaiting,
                        onPlayAgain = backToEntry
                    )
                } else {
                    OnlineEntryScreen(
                        state = state,
                        onSignIn = { destination.signIn() },
                        onResume = destination::retry,
                        onRetry = destination::retry,
                        onJoin = destination::matchmake,
                        onSelectTarget = destination::selectTarget,
                        onSignOut = destination::signOut
                    )
                }
            }
        )
    }
}

/** Loses the first committed join reply after the real service has accepted it. */
private class DropFirstJoinReply(private val live: ServiceTransport) : ServiceTransport {
    @Volatile var dropped: String? = null

    @Volatile var retry: String? = null

    override fun request(
        method: String,
        url: String,
        credential: String?,
        body: String?
    ): HttpResponse {
        val reply = live.request(method, url, credential, body)
        if (reply.status == 200 && url.endsWith("/v1/me/joins") && body != null) {
            if (dropped == null) {
                dropped = body
                throw IOException("Test lost the committed join reply")
            }
            retry = body
        }
        return reply
    }
}
