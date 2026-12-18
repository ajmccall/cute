package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.boardAccessibilityValidator
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run with check-online-match: real UI, real HTTPS service and a peer using the same wire client. */
@RunWith(AndroidJUnit4::class)
class OnlineMatchServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lostScoringAndReadinessRepliesRecoverAndPeerCanResumeConcessionAfterRequeue() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-match-test.json")
        assumeTrue("Run check-online-match for the isolated HTTPS fixture", input.isFile)
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val json = JSONObject(input.readText())
        val baseUrl = json.getString("baseUrl")
        val players = json.getJSONArray("players")
        fun player(index: Int): PlayerSignIn = players.getJSONObject(index).let {
            signedInPlayer(
                baseUrl,
                it.getString("playerKey"),
                it.getString("playerToken"),
                it.getString("name")
            )
        }
        val first = player(0)
        val peer = player(1)
        val client = OnlineServiceClient(baseUrl)
        val live = HttpsServiceTransport()
        val transport = DropAcceptedActionReply(live)
        val alias = "match-check-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(alias)
        val actions = SecurePendingActionStore(file, alias)
        fun phone(player: PlayerSignIn) = onlinePlayerRepository(
            signIns = MemorySignInStore(player),
            actions = actions,
            transport = transport
        )
        var repository by mutableStateOf(phone(first))
        try {
            rule.setContent {
                CuteTheme {
                    key(repository) { MatchTestNavigation(repository) }
                }
            }
            openEntry()
            tap("Join match")
            await("Waiting for an opponent")
            val paired = client.matchmake(
                peer.playerToken,
                UUID.randomUUID().toString()
            ) as ServiceReply.Game
            await("You 0 points · Opponent 0 points · First to 15")
            val initial = lookup(client, first)
            await("Ada is ${initial.seat}")
            await("Stake: 1 point")
            if (initial.seat == Side.Black) {
                client.move(peer.playerToken, action(paired, "move").copy(from = "e2", to = "e4"))
                    as ServiceReply.Game
            }
            tap("Resign game")
            await("Resign this game? Your opponent earns 1 point.")
            tap("Cancel", scroll = false)
            assertEquals(Snapshot.State.Playing, lookup(client, first).game.state)

            transport.arm("resign")
            tap("Resign game")
            tap("Confirm", scroll = false)
            await("Last confirmed position")
            await("Retry")
            await("You 0 points · Opponent 0 points · First to 15")
            rule.onNodeWithText("Leave match").assertIsNotEnabled()
            val scored = lookup(client, first)
            assertEquals(Snapshot.State.BetweenGames, scored.game.state)
            rule.runOnIdle { repository = phone(first) }
            openEntry()
            tap("Resume online match")
            await("You 0 points · Opponent 1 point · First to 15")
            await("${initial.seat.opponent} wins · Resignation")
            transport.assertRetriedExactly()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            rule.onNodeWithText("Join another match").assertDoesNotExist()
            assertVisible("Ada not ready", "Grace not ready")

            transport.arm("nextGame")
            tap("Next game")
            await("Retry")
            val firstReady = lookup(client, first)
            assertEquals(true, firstReady.game.match.ready?.of(initial.seat))
            assertVisible("Ada not ready", "Grace not ready")
            rule.onNodeWithText("Next game").assertIsNotEnabled()
            tap("Retry")
            assertVisible("Ada ready", "Grace not ready", "Waiting for your opponent")
            transport.assertRetriedExactly()
            rule.onNodeWithText("Next game").assertDoesNotExist()

            rule.runOnIdle { repository = phone(peer) }
            openEntry()
            tap("Resume online match")
            assertVisible("Ada ready", "Grace not ready", "Next game")
            rule.onNodeWithText("Waiting for your opponent").assertDoesNotExist()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()

            rule.runOnIdle { repository = phone(first) }
            openEntry()
            tap("Resume online match")
            assertVisible("Ada ready", "Grace not ready", "Waiting for your opponent")
            rule.onNodeWithText("Next game").assertDoesNotExist()
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()

            val advanced = client.move(
                peer.playerToken,
                action(scored, "nextGame")
            ) as ServiceReply.Game
            assertNotEquals(scored.game.id, advanced.game.id)
            assertEquals(scored.game.match.id, advanced.game.match.id)
            await("Ada is ${initial.seat.opponent}")
            await("Grace is ${initial.seat}")
            await("You 0 points · Opponent 1 point · First to 15")
            await("Stake: 1 point")
            await("White to move")
            rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
            assertEquals(
                ServiceReply.Error(409, "staleRevision"),
                client.move(peer.playerToken, action(scored, "leaveMatch"))
            )

            tap("Leave match")
            await(
                "Leave this match? You will lose the match. " +
                    "No points are awarded for an unfinished game."
            )
            tap("Cancel", scroll = false)
            assertEquals(Snapshot.State.Playing, lookup(client, first).game.state)
            if (initial.seat == Side.White) {
                client.move(peer.playerToken, action(advanced, "offerDouble")) as ServiceReply.Game
                await("Black, answer the double")
            } else {
                tap("Offer double")
                await("Waiting for Black to answer the double")
            }
            rule.onNodeWithText("Resign game").assertDoesNotExist()
            transport.arm("leaveMatch")
            tap("Leave match")
            tap("Confirm", scroll = false)
            await("Retry")
            val over = lookup(client, first)
            assertEquals(Snapshot.State.MatchOver, over.game.state)
            assertEquals(null, over.game.result)
            assertEquals(advanced.game.match.score, over.game.match.score)
            assertEquals(advanced.game.position, over.game.position)
            tap("Retry")
            await("You conceded the match")
            transport.assertRetriedExactly()
            rule.onNodeWithText("Next game").assertDoesNotExist()
            tap("Join another match")
            await("Waiting for an opponent")
            assertNotEquals(over.game.match.id, lookup(client, first).game.match.id)

            rule.runOnIdle { repository = phone(peer) }
            openEntry()
            tap("Resume online match")
            await("You won by concession")
            await("You 1 point · Opponent 0 points · First to 15")
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            rule.onNodeWithText("Join another match").performScrollTo().assertExists()
        } finally {
            file.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(alias)
            }
        }
    }

    private fun openEntry() {
        await("Online play")
        tap("Online play", scroll = false)
    }

    private fun await(text: String) {
        rule.waitUntil(15_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun assertVisible(vararg labels: String) {
        for (label in labels) {
            await(label)
            rule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
    }

    private fun tap(text: String, scroll: Boolean = true) {
        await(text)
        val node = rule.onNodeWithText(text)
        if (scroll) node.performScrollTo()
        node.performClick()
    }

    private fun lookup(client: OnlineServiceClient, player: PlayerSignIn): ServiceReply.Game =
        client.lookup(player.playerToken) as ServiceReply.Game

    private fun action(view: ServiceReply.Game, kind: String) = OnlineAction(
        UUID.randomUUID().toString(),
        view.game.revision,
        kind = kind,
        gameId = view.game.id
    )
}

/** Lose a reply only after normal TLS and the real service have confirmed its commit. */
private class DropAcceptedActionReply(private val live: ServiceTransport) : ServiceTransport {
    @Volatile private var kind: String? = null

    @Volatile private var dropped: String? = null

    @Volatile private var retry: String? = null

    fun arm(kind: String) {
        dropped = null
        retry = null
        this.kind = kind
    }

    fun assertRetriedExactly() {
        check(dropped != null && dropped == retry) { "The original action was not retried" }
    }

    override fun request(
        method: String,
        url: String,
        credential: String?,
        body: String?
    ): HttpResponse {
        val reply = live.request(method, url, credential, body)
        if (reply.status == 200 &&
            url.endsWith("/actions") &&
            body != null &&
            JSONObject(body).getString("kind") == kind
        ) {
            if (dropped == null) {
                dropped = body
                throw IOException("Test lost the successful action reply")
            }
            retry = body
        }
        return reply
    }
}

@androidx.compose.runtime.Composable
private fun MatchTestNavigation(repository: OnlinePlayerRepository) {
    CuteNavigation(
        local = {},
        online = { resume, chooseName, up ->
            val entry = remember { OnlineEntryViewModel(repository) }
            OnlineEntryRoute(resume, chooseName, entry, up)
        },
        name = {},
        game = {
            val destination = remember { OnlineGameSeatViewModel(repository) }
            val state by destination.uiState.collectAsStateWithLifecycle()
            val matchId = (state as? OnlineEntryState.Ready)?.matchId
            if (matchId != null) {
                val model = remember(matchId) { OnlineGameViewModel(matchId, repository) }
                OnlineGameScreen(model, destination::cancelWaiting, destination::joinAnother)
            } else {
                OnlineEntryScreen(
                    state,
                    { destination.signIn() },
                    destination::retry,
                    destination::retry,
                    destination::matchmake,
                    onSignOut = destination::signOut
                )
            }
        }
    )
}
