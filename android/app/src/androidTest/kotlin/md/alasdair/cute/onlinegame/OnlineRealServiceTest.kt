package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.OnlineEndpointFile
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in real service test; runs against a disposable preassigned game, never a player's game. */
@RunWith(AndroidJUnit4::class)
class OnlineRealServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lostOfferIsRetriedOnceThenTakeAndResignationAreConfirmed() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceCube") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val blackCredential = json.getString("blackCredential")
        val name = "online-real-cube-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val real = HttpsServiceTransport()
        val drop = AtomicBoolean(true)
        val transport = ServiceTransport { method, url, credential, body ->
            val reply = real.request(method, url, credential, body)
            if (method == "POST" &&
                drop.getAndSet(false)
            ) {
                throw IOException("reply dropped")
            }
            reply
        }
        val client = OnlineServiceClient(seat.baseUrl, transport)
        try {
            store.save(seat)
            val model = onlineGameViewModel(store, transport)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Offer double").performScrollTo().performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Retry")).fetchSemanticsNodes().isNotEmpty()
            }
            val pending = requireNotNull(store.load()?.pending)
            assertEquals("offerDouble", pending.kind)
            rule.onNodeWithText("Retry").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Waiting for Black to answer the double")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val offered = client.getGame(seat.gameId, blackCredential) as ServiceReply.Game
            assertEquals(1L, offered.game.revision)
            assertEquals(PendingDouble(Side.White, Side.Black), offered.game.pendingDouble)
            val taken = client.move(
                seat.gameId,
                blackCredential,
                MoveAction(UUID.randomUUID().toString(), 1, kind = "take")
            ) as ServiceReply.Game
            assertEquals(2, taken.game.stake)
            assertEquals(Side.Black, taken.game.nextDoubler)
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Only Black can offer")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Resign").performScrollTo().performClick()
            rule.onNodeWithText("Confirm").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Black wins · Resignation")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val final = client.getGame(seat.gameId, blackCredential) as ServiceReply.Game
            assertEquals(3L, final.game.revision)
            assertEquals(GameResult(Side.Black, EndReason.Resignation), final.game.result)
            assertEquals(MatchScore(0, 4), final.game.award)
            assertEquals(null, store.load()?.pending)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun pendingDoubleReopensAndDeclineFinishesForOldStake() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceDecline") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val blackCredential = json.getString("blackCredential")
        val name = "online-real-decline-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val client = OnlineServiceClient(seat.baseUrl)
        try {
            store.save(seat)
            val offered = client.move(
                seat.gameId,
                seat.credential,
                MoveAction(UUID.randomUUID().toString(), 0, kind = "offerDouble")
            ) as ServiceReply.Game
            assertEquals(1L, offered.game.revision)
            var model by androidx.compose.runtime.mutableStateOf(
                onlineGameViewModel(store)
            )
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Waiting for Black to answer the double")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.runOnIdle {
                model =
                    onlineGameViewModel(store)
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Waiting for Black to answer the double")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val declined = client.move(
                seat.gameId,
                blackCredential,
                MoveAction(UUID.randomUUID().toString(), 1, kind = "decline")
            ) as ServiceReply.Game
            assertEquals(GameResult(Side.White, EndReason.DoubleDeclined), declined.game.result)
            assertEquals(MatchScore(2, 0), declined.game.award)
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("White wins · Double declined")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.runOnIdle {
                model =
                    onlineGameViewModel(store)
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("White wins · Double declined")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("square-e2").assertIsNotEnabled()
            assertEquals(
                2L,
                (client.getGame(seat.gameId, seat.credential) as ServiceReply.Game).game.revision
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun restartStageOneCommitWithoutDeliveringActionReply() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("realServiceRestart") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val name = "online-action-restart"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        check(store.load() == null)
        val action =
            MoveAction(UUID.randomUUID().toString(), 0, kind = args.getString("actionKind")!!)
        store.save(seat.copy(pending = action))
        val reply = OnlineServiceClient(seat.baseUrl).move(seat.gameId, seat.credential, action)
        assertTrue(reply is ServiceReply.Game && reply.game.revision == 1L)
        // Simulate loss after commit: do not resolve the saved action with the reply.
    }

    @Test
    fun restartStageTwoReopenAndResolveOriginalAction() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceRestart") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "online-action-restart"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        try {
            val seat = requireNotNull(store.load())
            val action = requireNotNull(seat.pending)
            val client = OnlineServiceClient(seat.baseUrl)
            val model = onlineGameViewModel(store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            val expected = if (action.kind ==
                "resign"
            ) {
                "Black wins · Resignation"
            } else {
                "Waiting for Black to answer the double"
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText(expected)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(null, store.load()?.pending)
            val snapshot = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(1L, snapshot.game.revision)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun resetSavedSeatAllowsFreshInviteWithoutReinstalling() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceReset") == "true")
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val file = target.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val folder = target.noBackupFilesDir.resolve("online-reset-test-${UUID.randomUUID()}")
        check(folder.mkdir())
        folder.resolve(
            "online-endpoint.json"
        ).writeText(JSONObject().put("baseUrl", json.getString("baseUrl")).toString())
        val name = "online-reset-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            target.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            target.dataDir.resolve("shared_prefs/$name.xml")
        )
        try {
            val oldSeat =
                OnlineSeat(
                    json.getString("baseUrl"),
                    json.getString("oldGameId"),
                    json.getString("oldBlack")
                )
            store.save(oldSeat)
            val repository = onlineSeatRepository(
                store,
                SecurePendingJoinStore(
                    folder.resolve("pending-join"),
                    OnlineStoreModule.PENDING_JOIN_KEY
                ),
                HttpsServiceTransport(),
                OnlineEndpointFile(folder.resolve("online-endpoint.json"))
            )
            runBlocking { repository.load() }
            val destination = OnlineGameSeatViewModel(repository)
            rule.setContent {
                val state by destination.uiState.collectAsStateWithLifecycle()
                val seat = (state as? OnlineEntryState.Ready)?.seat
                CuteTheme {
                    if (seat != null) {
                        val game =
                            remember(seat.gameId) { OnlineGameViewModel(seat.gameId, repository) }
                        OnlineGameScreen(game) { destination.removeConfirmedSeat(seat) }
                    } else {
                        OnlineEntryScreen(state, {}, destination::retry, destination::matchmake)
                    }
                }
            }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("This game is no longer available.")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Join game")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.onNodeWithText("Invite").performTextInput(json.getString("invite"))
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(10000) {
                val shown = destination.uiState.value as? OnlineEntryState.Ready
                shown?.seat?.gameId == json.getString("newGameId")
            }
            val fresh = requireNotNull(store.load())
            assertEquals(json.getString("newGameId"), fresh.gameId)
            assertTrue(fresh.credential != oldSeat.credential)
            assertEquals(
                "black",
                (
                    OnlineServiceClient(
                        fresh.baseUrl
                    ).getGame(fresh.gameId, fresh.credential) as ServiceReply.Game
                    ).seat
            )
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun foolsMateShowsSameCheckmateAndFinalBoardToBothSeats() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceMate") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val black = json.getString("blackCredential")
        val name = "online-real-mate-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val client = OnlineServiceClient(seat.baseUrl)
        try {
            store.save(seat)
            val moves =
                listOf(
                    Triple(seat.credential, "f2", "f3"),
                    Triple(black, "e7", "e5"),
                    Triple(seat.credential, "g2", "g4"),
                    Triple(black, "d8", "h4")
                )
            moves.forEachIndexed { revision, (credential, from, to) ->
                val reply = client.move(
                    seat.gameId,
                    credential,
                    MoveAction(UUID.randomUUID().toString(), revision.toLong(), from, to)
                )
                assertTrue(reply is ServiceReply.Game && reply.game.revision == revision + 1L)
            }
            val whiteState = (
                client.getGame(
                    seat.gameId,
                    seat.credential
                ) as ServiceReply.Game
                ).game
            val blackState = (client.getGame(seat.gameId, black) as ServiceReply.Game).game
            assertEquals(whiteState.position, blackState.position)
            assertEquals(GameResult(Side.Black, EndReason.Checkmate), whiteState.result)
            assertEquals(MatchScore(0, 2), whiteState.award)
            assertEquals(whiteState.result, blackState.result)
            val model = onlineGameViewModel(store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Black wins · Checkmate")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Black earns 1 point.").assertExists()
            rule.onNodeWithTag("square-h4").assertIsNotEnabled()
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun realCaptureAppearsBesideWhiteWithMaterialAdvantage() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceCapture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val seat =
            OnlineSeat(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential")
            )
        val black = json.getString("blackCredential")
        val name = "online-real-capture-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        val client = OnlineServiceClient(seat.baseUrl)
        try {
            store.save(seat)
            val moves =
                listOf(
                    Triple(seat.credential, "e2", "e4"),
                    Triple(black, "d7", "d5"),
                    Triple(seat.credential, "e4", "d5")
                )
            moves.forEachIndexed { revision, (credential, from, to) ->
                val reply = client.move(
                    seat.gameId,
                    credential,
                    MoveAction(UUID.randomUUID().toString(), revision.toLong(), from, to)
                )
                assertTrue(reply is ServiceReply.Game && reply.game.revision == revision + 1L)
            }
            val whiteState = (
                client.getGame(
                    seat.gameId,
                    seat.credential
                ) as ServiceReply.Game
                ).game
            val blackState = (client.getGame(seat.gameId, black) as ServiceReply.Game).game
            assertEquals(listOf(PieceType.Pawn), whiteState.captures.white)
            assertEquals(whiteState.captures, blackState.captures)
            val model = onlineGameViewModel(store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Black to move")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag(
                "captures-White"
            ).assertContentDescriptionEquals("Captured by White: 1 pawn")
            rule.onNodeWithTag(
                "advantage-White"
            ).assertContentDescriptionEquals("White ahead by 1 in material")
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun realServiceAllowsOfferingWhileInCheck() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceInCheck") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val base = json.getString("baseUrl")
        val gameId = json.getString("gameId")
        val white = json.getString("credential")
        val black = json.getString("blackCredential")
        val client = OnlineServiceClient(base)
        val moves = listOf(
            Triple(white, "e2", "e4"),
            Triple(black, "d7", "d5"),
            Triple(white, "e4", "d5"),
            Triple(black, "d8", "d5"),
            Triple(white, "f1", "b5")
        )
        moves.forEachIndexed { revision, (credential, from, to) ->
            val reply = client.move(
                gameId,
                credential,
                MoveAction(UUID.randomUUID().toString(), revision.toLong(), from, to)
            )
            assertTrue(reply is ServiceReply.Game && reply.game.revision == revision + 1L)
        }
        val name = "online-real-check-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        try {
            val seat = OnlineSeat(base, gameId, black)
            store.save(seat)
            val model = onlineGameViewModel(store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Black to move · Check")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Offer double").performScrollTo().performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Waiting for White to answer the double"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            val state = (client.getGame(gameId, white) as ServiceReply.Game).game
            assertEquals(6L, state.revision)
            assertEquals(PendingDouble(Side.Black, Side.White), state.pendingDouble)
            assertEquals(true, state.inCheck)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun realServiceMaximumStakeHasNoOfferControl() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceCap") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val base = json.getString("baseUrl")
        val gameId = json.getString("gameId")
        val white = json.getString("credential")
        val black = json.getString("blackCredential")
        val client = OnlineServiceClient(base)
        val moves = listOf(
            Triple(white, "e2", "e4"),
            Triple(black, "e7", "e5"),
            Triple(white, "g1", "f3"),
            Triple(black, "g8", "f6"),
            Triple(white, "b1", "c3")
        )
        var revision = 0L
        repeat(6) { index ->
            val offerer = if (index % 2 == 0) white else black
            val responder = if (index % 2 == 0) black else white
            assertTrue(
                client.move(
                    gameId,
                    offerer,
                    MoveAction(UUID.randomUUID().toString(), revision++, kind = "offerDouble")
                ) is ServiceReply.Game
            )
            assertTrue(
                client.move(
                    gameId,
                    responder,
                    MoveAction(UUID.randomUUID().toString(), revision++, kind = "take")
                ) is ServiceReply.Game
            )
            if (index < 5) {
                val (credential, from, to) = moves[index]
                assertTrue(
                    client.move(
                        gameId,
                        credential,
                        MoveAction(UUID.randomUUID().toString(), revision++, from, to)
                    ) is ServiceReply.Game
                )
            }
        }
        val name = "online-real-cap-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        try {
            val seat = OnlineSeat(base, gameId, black)
            store.save(seat)
            val model = onlineGameViewModel(store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Maximum stake reached")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Stake: 64 points").assertExists()
            rule.onNodeWithText("Offer double").assertDoesNotExist()
            val denied = client.move(
                gameId,
                black,
                MoveAction(UUID.randomUUID().toString(), revision, kind = "offerDouble")
            )
            assertTrue(denied is ServiceReply.Error && denied.code == "actionNotAllowed")
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun realServiceInsufficientMaterialShowsSameFinalDraw() {
        assumeTrue(
            InstrumentationRegistry.getArguments().getString("realServiceInsufficient") == "true"
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            check(file.delete())
        }
        val base = json.getString("baseUrl")
        val gameId = json.getString("gameId")
        val white = json.getString("credential")
        val black = json.getString("blackCredential")
        val client = OnlineServiceClient(base)
        val moves = (
            "f2f4 h7h6 b1c3 e7e5 f4e5 f8c5 d2d4 c5d4 d1d4 f7f6 d4a7 b8c6 " +
                "c1h6 c6a7 e5f6 g8f6 h6g7 h8h2 g7f6 d7d5 c3d5 d8f6 d5f6 e8e7 " +
                "h1h2 e7f8 g2g3 f8g7 e2e4 g7f6 g3g4 c8g4 f1g2 a8f8 a1d1 g4d1 " +
                "e1d1 f8a8 h2h5 a7b5 h5b5 a8a2 b5b7 a2b2 b7c7 b2c2 d1c2 f6e5 " +
                "c2b2 e5e6 c7c5 e6f6 b2c1 f6g7 c5d5 g7h6 c1b1 h6g6 b1b2 g6f6 " +
                "d5a5 f6e7 b2c1 e7e6 e4e5 e6f5 g2a8 f5f4 a5a4 f4e5 a4a6 e5d4 " +
                "a8d5 d4d5 a6e6 d5e6"
            ).split(" ")
        moves.forEachIndexed { revision, move ->
            val credential = if (revision % 2 == 0) white else black
            val reply = client.move(
                gameId,
                credential,
                MoveAction(
                    UUID.randomUUID().toString(),
                    revision.toLong(),
                    move.take(2),
                    move.drop(2)
                )
            )
            assertTrue(
                "move $revision",
                reply is ServiceReply.Game && reply.game.revision == revision + 1L
            )
        }
        val whiteGame = (client.getGame(gameId, white) as ServiceReply.Game).game
        val blackGame = (client.getGame(gameId, black) as ServiceReply.Game).game
        assertEquals(GameResult(null, EndReason.InsufficientMaterial), whiteGame.result)
        assertEquals(MatchScore(1, 1), whiteGame.award)
        assertEquals(whiteGame.result, blackGame.result)
        assertEquals(whiteGame.position, blackGame.position)
        val name = "online-real-insufficient-${UUID.randomUUID()}"
        val store = PreferencesOnlineSeatStore(
            context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$name.xml")
        )
        try {
            val seat = OnlineSeat(base, gameId, black)
            store.save(seat)
            val model = onlineGameViewModel(store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(
                    hasText("Draw · Insufficient material")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("status").assertContentDescriptionEquals(
                "Draw · Insufficient material. Each player earns half a point."
            )
            rule.onNodeWithTag("square-e6").assertIsNotEnabled()
            rule.onNodeWithText("Next game").assertDoesNotExist()
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun confirmedMoveSurvivesLostReplyAndWrongTurnIsRejected() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceBoard") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        assertTrue("Provision the private real-service test file", file.isFile)
        val contents = try {
            file.readText()
        } finally {
            check(file.delete())
        }
        val config = try {
            val json = JSONObject(contents)
            Pair(
                OnlineSeat(
                    json.getString("baseUrl"),
                    json.getString("gameId"),
                    json.getString("credential")
                ),
                json.getString("blackCredential")
            )
        } catch (_: Exception) {
            org.junit.Assert.fail("Invalid private real-service test configuration")
            return
        }
        val (seat, blackCredential) = config
        val name = "online-real-test-${UUID.randomUUID()}"
        val store =
            PreferencesOnlineSeatStore(
                context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
                context.dataDir.resolve("shared_prefs/$name.xml")
            )
        val real = HttpsServiceTransport()
        val drop = AtomicBoolean(true)
        val transport = ServiceTransport { method, url, credential, body ->
            val reply = real.request(method, url, credential, body)
            if (method == "POST" &&
                drop.getAndSet(false)
            ) {
                throw IOException("reply deliberately dropped")
            }
            reply
        }
        val client = OnlineServiceClient(seat.baseUrl, transport)
        try {
            store.save(seat)
            val model = onlineGameViewModel(store, transport)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("square-e2").performClick()
            rule.onNodeWithTag("square-e4").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Retry")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Retry").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Black to move")).fetchSemanticsNodes().isNotEmpty()
            }
            val current = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(1L, current.game.revision)
            val wrong = client.move(
                seat.gameId,
                seat.credential,
                MoveAction(UUID.randomUUID().toString(), 1, "e7", "e5")
            )
            assertTrue(wrong is ServiceReply.Error && wrong.status == 422)
            val black = client.getGame(seat.gameId, blackCredential) as ServiceReply.Game
            assertEquals(Side.Black, black.seat)
            val reply = client.move(
                seat.gameId,
                blackCredential,
                MoveAction(UUID.randomUUID().toString(), 1, "e7", "e5")
            )
            assertTrue(reply is ServiceReply.Game && reply.game.revision == 2L)
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            val white = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(2L, white.game.revision)
            assertEquals(null, store.load()?.pending)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
