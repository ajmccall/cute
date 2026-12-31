package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.play
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.OnlineEndpointFile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The wire client against every shared contract fixture, with no live service. */
@RunWith(AndroidJUnit4::class)
class OnlineServiceClientTest {
    @Test
    fun sessionPostsIdTokenAndNonceWithoutBearerAndReadsThePlayer() {
        val fixture = fixture("session-created")
        val transport = FixtureTransport(fixture)
        val client = OnlineServiceClient("https://example.test", transport)

        val reply = client.session("google-id-token-example", "nonce-example")

        assertEquals(SessionReply.SignedIn("player-token-example", null, "Ada"), reply)
        assertEquals("POST", transport.method)
        assertEquals("https://example.test/v1/sessions", transport.url)
        assertEquals(null, transport.credential)
        assertBodyMatches(fixture, transport.body!!)
    }

    @Test
    fun exactSessionRetrySendsTheSameBodyAndKeepsTheSameToken() {
        val fixture = fixture("session-retry")
        val bodies = mutableListOf<String?>()
        val transport = ServiceTransport { _, _, _, body ->
            bodies += body
            HttpResponse(fixture.getInt("status"), fixture.getJSONObject("response").toString())
        }
        val client = OnlineServiceClient("https://example.test", transport)

        val first = client.session("google-id-token-example", "nonce-example")
        val retry = client.session("google-id-token-example", "nonce-example")

        assertEquals(first, retry)
        assertEquals(bodies[0], bodies[1])
    }

    @Test
    fun rejectedGoogleCredentialIsInvalidCredential() {
        val fixture = fixture("session-invalid-credential")
        val client = OnlineServiceClient("https://example.test", FixtureTransport(fixture))

        assertEquals(
            SessionReply.Error(401, "invalidCredential"),
            client.session("invalid-google-id-token", "nonce-invalid")
        )
    }

    @Test
    fun signOutDeletesSessionWithPlayerTokenAndAcceptsNoContent() {
        for (name in listOf("sign-out", "sign-out-repeat")) {
            val transport = FixtureTransport(fixture(name), responseBody = "")
            val client = OnlineServiceClient("https://example.test", transport)

            client.signOut("player-token")

            assertEquals("DELETE", transport.method)
            assertEquals("https://example.test/v1/session", transport.url)
            assertEquals("player-token", transport.credential)
            assertEquals(null, transport.body)
        }
    }

    @Test
    fun lookupReadsTheSeatNamesPositionAndLegalMoves() {
        val fixture = fixture("lookup-playing")
        val transport = FixtureTransport(fixture)
        val client = OnlineServiceClient("https://example.test", transport)

        val reply = client.lookup("player-token") as ServiceReply.Game

        assertEquals(Side.White, reply.seat)
        assertEquals(1L, reply.game.revision)
        assertEquals(Position.Opening, reply.game.position)
        assertTrue(Move(Square.of("e2"), Square.of("e4")) in reply.game.legalMoves)
        assertEquals(SeatNames("Ada", "Grace"), reply.game.names)
        assertEquals("GET", transport.method)
        assertEquals("https://example.test/v1/me/game", transport.url)
        assertEquals("player-token", transport.credential)
    }

    /** The contract's game: castling, en passant and a promotion with capture among its moves. */
    @Test
    fun everyReplyGivesTheMoveHistory_whichPlaysToItsPosition() {
        for ((name, count) in listOf(
            "lookup-playing" to 0,
            "move-history-middle" to 8,
            "move-history-castling" to 9,
            "move-history-en-passant" to 11,
            "move-history-promotion" to 15
        )) {
            val game = read(name).game
            assertEquals(name, count, game.moveHistory.size)
            assertEquals(
                name,
                game.position?.board,
                game.moveHistory.fold(Position.Opening, Position::play).board
            )
        }
        val moves = read("move-history-promotion").game.moveHistory
        assertEquals(Move(Square.of("e2"), Square.of("e4")), moves.first())
        assertEquals(Move(Square.of("b7"), Square.of("a8"), PieceType.Knight), moves.last())
        assertEquals(0, read("next-game-started").game.moveHistory.size)
    }

    @Test
    fun waitingLookupExposesOnlyTheRequestsOwnCapturedName() {
        val fixture = fixture("lookup-waiting")
        val client = OnlineServiceClient("https://example.test", FixtureTransport(fixture))

        val game = (client.lookup("player-token") as ServiceReply.Game).game

        assertEquals(Snapshot.State.Waiting, game.state)
        assertEquals(0L, game.revision)
        assertEquals(SeatNames("Ada", null), game.names)
    }

    @Test
    fun confirmedAbsenceIsNoGameNotAnError() {
        val fixture = fixture("lookup-absent")
        val client = OnlineServiceClient("https://example.test", FixtureTransport(fixture))

        assertEquals(ServiceReply.NoGame, client.lookup("player-token"))
    }

    @Test
    fun removalAndCancellationLookupsKeepTheirDistinctCodes() {
        for (name in listOf("lookup-removed", "lookup-cancelled")) {
            val fixture = fixture(name)
            val code = fixture.getJSONObject("response").getString("error")
            val client = OnlineServiceClient("https://example.test", FixtureTransport(fixture))
            assertEquals(ServiceReply.Error(410, code), client.lookup("player-token"))
        }
    }

    @Test
    fun nameSaveReadsTheNormalisedNameAndDistinctRejections() {
        val accepted = fixture("name-accepted")
        val transport = FixtureTransport(accepted)
        val client = OnlineServiceClient("https://example.test", transport)
        assertEquals(NameReply.Saved("Ada"), client.setName("player-token", "  Ada  "))
        assertEquals("PUT", transport.method)
        assertEquals("https://example.test/v1/me/name", transport.url)
        assertEquals("player-token", transport.credential)
        assertBodyMatches(accepted, transport.body!!)

        val taken = fixture("name-taken")
        assertEquals(
            NameReply.Error(409, "nameTaken"),
            OnlineServiceClient("https://example.test", FixtureTransport(taken))
                .setName("player-token", "GRACE")
        )
        val invalid = fixture("name-invalid")
        assertEquals(
            NameReply.Error(422, "invalidName"),
            OnlineServiceClient("https://example.test", FixtureTransport(invalid))
                .setName("player-token", "Ada 😀")
        )
    }

    @Test
    fun joinSendsTheTargetAndReadsTheAssignedSeatNamesAndConfirmedTarget() {
        for (name in listOf(
            "join-waiting",
            "join-matched",
            "join-seven-waiting",
            "join-seven-retry",
            "join-seven-matched",
            "join-one-waiting",
            "join-one-matched"
        )) {
            val fixture = fixture(name)
            val transport = FixtureTransport(fixture)
            val client = OnlineServiceClient("https://example.test", transport)
            val body = fixture.getJSONObject("request").getJSONObject("body")
            val joinId = body.getString("joinId")
            val target = checkNotNull(OnlineTarget.of(body.getInt("target")))

            val reply = client.matchmake("player-token", joinId, target) as ServiceReply.Game

            assertEquals("POST", transport.method)
            assertEquals("https://example.test/v1/me/joins", transport.url)
            assertEquals("player-token", transport.credential)
            assertBodyMatches(fixture, transport.body!!)
            assertEquals(
                if (fixture.getJSONObject("response").getJSONObject("game")
                        .getString("state") == "waiting"
                ) {
                    Snapshot.State.Waiting
                } else {
                    Snapshot.State.Playing
                },
                reply.game.state
            )
            assertEquals(
                fixture.getJSONObject("response").getString("seat").lowercase(),
                reply.seat.name.lowercase()
            )
            assertEquals(target.points, reply.game.match.target)
        }
    }

    @Test
    fun joinRefusalsKeepTheirContractErrorCodes() {
        val changed = fixture("join-changed-target")
        val changedBody = changed.getJSONObject("request").getJSONObject("body")
        val changedTransport = FixtureTransport(changed)
        assertEquals(
            ServiceReply.Error(409, "joinIdReused"),
            OnlineServiceClient("https://example.test", changedTransport).matchmake(
                "player-token",
                changedBody.getString("joinId"),
                checkNotNull(OnlineTarget.of(changedBody.getInt("target")))
            )
        )
        assertBodyMatches(changed, changedTransport.body!!)
    }

    @Test
    fun cancellationReadsCancelledOrMatchedOutcome() {
        val cancelled = fixture("cancel-waiting")
        val cancelledTransport = FixtureTransport(cancelled)
        val cancelledClient = OnlineServiceClient("https://example.test", cancelledTransport)
        val cancelId = cancelled.getJSONObject("request").getJSONObject("body")
            .getString("cancelId")
        assertEquals(CancelReply.Cancelled, cancelledClient.cancelWaiting("player-token", cancelId))
        assertEquals("POST", cancelledTransport.method)
        assertEquals("https://example.test/v1/me/cancel-waiting", cancelledTransport.url)
        assertEquals("player-token", cancelledTransport.credential)
        assertBodyMatches(cancelled, cancelledTransport.body!!)

        val matched = fixture("cancel-matched")
        val matchedClient = OnlineServiceClient("https://example.test", FixtureTransport(matched))
        val matchedId = matched.getJSONObject("request").getJSONObject("body")
            .getString("cancelId")
        val reply = matchedClient.cancelWaiting("player-token", matchedId) as CancelReply.Other
        val game = reply.reply as ServiceReply.Game
        assertEquals(Snapshot.State.Playing, game.stateOrNull())
        assertEquals(1L, game.game.revision)
        assertEquals(SeatNames("Ada", "Grace"), game.game.names)
    }

    @Test
    fun actionPostsTheActionBodyAndReadsAcceptedRevision() {
        val fixture = fixture("move-accepted")
        val transport = FixtureTransport(fixture)
        val client = OnlineServiceClient("https://example.test", transport)
        val action =
            OnlineAction(
                "8327a1aa-0f32-4ef3-bf91-d21bd80728a7",
                1,
                "e2",
                "e4",
                gameId = FIXTURE_GAME_ID
            )

        val reply = client.move("player-token", action) as ServiceReply.Game

        assertEquals(2L, reply.acceptedRevision)
        assertEquals(2L, reply.game.revision)
        assertEquals("POST", transport.method)
        assertEquals("https://example.test/v1/me/game/actions", transport.url)
        assertEquals("player-token", transport.credential)
        assertBodyMatches(fixture, transport.body!!)
    }

    @Test
    fun offerDoubleSendsOnlyItsIdentityRevisionAndKind() {
        val transport = FixtureTransport(fixture("move-accepted"))
        val client = OnlineServiceClient("https://example.test", transport)

        client.move(
            "player-token",
            OnlineAction("offer-id", 4, kind = "offerDouble", gameId = FIXTURE_GAME_ID)
        )

        val body = JSONObject(transport.body!!)
        assertEquals(4, body.length())
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        assertEquals("offer-id", body.getString("actionId"))
        assertEquals(4L, body.getLong("expectedRevision"))
        assertEquals("offerDouble", body.getString("kind"))
    }

    @Test
    fun automaticAnswerSendsDecisionIdentityAndChoice() {
        val fixture = fixture("automatic-first-answer")
        val transport = FixtureTransport(fixture)
        val client = OnlineServiceClient("https://example.test", transport)
        val action = OnlineAction(
            "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b12",
            12,
            decisionId = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
            answer = "continue",
            kind = "answerAutomatic",
            gameId = FIXTURE_GAME_ID
        )

        val reply = client.move("player-token", action) as ServiceReply.Game

        assertEquals(13L, reply.acceptedRevision)
        assertBodyMatches(fixture, transport.body!!)
    }

    @Test
    fun answeredSeatReadsOnlyItsOwnAnswerAndTheOpponentReadsNone() {
        val answered = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("automatic-first-answer"))
        )
        val opponent = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("automatic-opponent-read"))
        )
        val own = answered.lookup("player-token") as ServiceReply.Game
        val other = opponent.lookup("player-token") as ServiceReply.Game

        assertEquals(AutomaticAnswer.Continue, own.game.pendingAutomatic?.yourAnswer)
        assertEquals(null, other.game.pendingAutomatic?.yourAnswer)
        assertEquals(own.game.pendingAutomatic?.decisionId, other.game.pendingAutomatic?.decisionId)
        assertEquals(null, other.game.result)
    }

    @Test
    fun resolvedDecisionPublishesBothChoicesAndTheOutcome() {
        val client = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("automatic-resolution"))
        )

        val game = (client.lookup("player-token") as ServiceReply.Game).game

        assertEquals(
            AutomaticOutcome(
                2,
                AutomaticAnswer.Continue,
                AutomaticAnswer.Stop,
                AutomaticOutcome.Outcome.WhiteContinued
            ),
            game.automaticOutcome
        )
        assertEquals(1, game.stake)
        assertEquals(GameResult(Side.White, EndReason.OpponentStopped), game.result)
        assertEquals(MatchScore(2, 0), game.award)
    }

    @Test
    fun readinessAndConcessionUseTheOriginalGameIdWhileReceiptsCanShowSwappedSeats() {
        for (name in listOf(
            "next-game-ready",
            "next-game-started",
            "next-game-retry",
            "leave-match"
        )) {
            val fixture = fixture(name)
            val transport = FixtureTransport(fixture)
            val client = OnlineServiceClient("https://example.test", transport)
            val body = fixture.getJSONObject("request").getJSONObject("body")
            val reply = client.move(
                "player-token",
                OnlineAction(
                    body.getString("actionId"),
                    body.getLong("expectedRevision"),
                    kind = body.getString("kind"),
                    gameId = body.getString("gameId")
                )
            ) as ServiceReply.Game
            assertBodyMatches(fixture, transport.body!!)
            assertEquals(FIXTURE_MATCH_ID, reply.game.match.id)
            when (name) {
                "next-game-ready" -> assertEquals(
                    MatchReadiness(true, false),
                    reply.game.match.ready
                )
                "next-game-started" -> assertEquals(Side.White, reply.seat)
                "next-game-retry" -> {
                    assertEquals(15L, reply.acceptedRevision)
                    assertEquals(16L, reply.game.revision)
                    assertEquals(Side.Black, reply.seat)
                    assertEquals(MatchScore(0, 2), reply.game.match.score)
                }
                "leave-match" -> {
                    assertEquals(
                        MatchResult(Side.White, MatchResult.Reason.Concession),
                        reply.game.match.result
                    )
                    assertEquals(null, reply.game.result)
                    assertEquals(null, reply.game.award)
                }
            }
        }
    }

    /** Both seats read one offer, before and after the offerer moves, while play goes on. */
    @Test
    fun drawOfferFixturesReadTheSharedOfferWhilePlayGoesOn() {
        for (name in listOf(
            "draw-offered",
            "draw-recipient-read",
            "draw-offer-moved",
            "draw-recipient-read-after-move"
        )) {
            val view = read(name)
            assertEquals(name, Snapshot.State.Playing, view.game.state)
            assertEquals(
                name,
                PendingDraw(FIXTURE_OFFER_ID, Side.White, Side.Black),
                view.game.pendingDraw
            )
            assertEquals(name, false, view.game.offerDrawAvailable)
            assertEquals(name, false, view.game.drawDeclined)
        }
        val g1f3 = Move(Square.of("g1"), Square.of("f3"))
        assertTrue(g1f3 in read("draw-offered").game.legalMoves)
        assertEquals(emptyList<Move>(), read("draw-recipient-read").game.legalMoves)
        assertEquals(emptyList<Move>(), read("draw-offer-moved").game.legalMoves)
        assertEquals(20, read("draw-recipient-read-after-move").game.legalMoves.size)
    }

    /** However it was declined, only the offerer reads that it was. */
    @Test
    fun declinedDrawFixturesTellOnlyTheOfferer() {
        for (name in listOf("draw-declined", "draw-declined-by-move", "draw-declined-by-double")) {
            assertEquals(name, false, read(name).game.drawDeclined)
            val offerer = read("$name-offerer-read")
            assertEquals(name, true, offerer.game.drawDeclined)
            assertEquals(name, null, offerer.game.pendingDraw)
        }
        val automatic = read("draw-closed-by-automatic").game
        assertEquals(Snapshot.State.AwaitingAutomatic, automatic.state)
        assertEquals(false, automatic.drawDeclined)
        assertEquals(null, automatic.pendingDraw)
    }

    /** An answer names its offer, and says so only for an answer. */
    @Test
    fun drawOfferActionsSendTheContractBodyAndReadTheReply() {
        for (name in listOf(
            "draw-offered",
            "draw-offer-moved",
            "draw-accepted",
            "draw-declined",
            "draw-move-sent-before-decline"
        )) {
            val fixture = fixture(name)
            val transport = FixtureTransport(fixture)
            val reply = OnlineServiceClient("https://example.test", transport)
                .move("player-token", actionOf(fixture)) as ServiceReply.Game
            assertBodyMatches(fixture, transport.body!!)
            assertEquals(
                fixture.getJSONObject("response").getLong("acceptedRevision"),
                reply.acceptedRevision
            )
        }
    }

    @Test
    fun agreedDrawAndConcessionReadTheirResultsAndScores() {
        val accepted = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("draw-accepted"))
        ).lookup("player-token") as ServiceReply.Game
        assertEquals(Snapshot.State.BetweenGames, accepted.game.state)
        assertEquals(GameResult(null, EndReason.AgreedDraw), accepted.game.result)
        assertEquals(MatchScore(1, 1), accepted.game.award)
        assertEquals(MatchScore(1, 1), accepted.game.match.score)
        assertEquals(MatchReadiness(false, false), accepted.game.match.ready)

        val conceded = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("draw-concession"))
        ).lookup("player-token") as ServiceReply.Game
        assertEquals(Snapshot.State.MatchOver, conceded.game.state)
        assertEquals(null, conceded.game.result)
        assertEquals(null, conceded.game.award)
        assertEquals(
            MatchResult(Side.White, MatchResult.Reason.Concession),
            conceded.game.match.result
        )
        assertEquals(MatchScore.Zero, conceded.game.match.score)
    }

    @Test
    fun drawActionRejectionsKeepTheirErrorCodes() {
        val rejections = mapOf(
            "draw-offer-wrong-seat" to ServiceReply.Error(422, "actionNotAllowed"),
            "draw-offerer-double-refused" to ServiceReply.Error(422, "actionNotAllowed"),
            "draw-answer-too-late" to ServiceReply.Error(409, "staleRevision")
        )
        for ((name, rejection) in rejections) {
            val fixture = fixture(name)
            val client = OnlineServiceClient("https://example.test", FixtureTransport(fixture))
            assertEquals(name, rejection, client.move("player-token", actionOf(fixture)))
        }
    }

    /** The Game fixture [name] replies with, as a lookup reads it. */
    private fun read(name: String) = OnlineServiceClient(
        "https://example.test",
        FixtureTransport(fixture(name))
    ).lookup("player-token") as ServiceReply.Game

    /** The action [fixture]'s request sends. */
    private fun actionOf(fixture: JSONObject): OnlineAction {
        val body = fixture.getJSONObject("request").getJSONObject("body")
        return OnlineAction(
            body.getString("actionId"),
            body.getLong("expectedRevision"),
            body.optString("from"),
            body.optString("to"),
            kind = body.getString("kind"),
            gameId = body.getString("gameId"),
            offerId = if (body.has("offerId")) body.getString("offerId") else null
        )
    }

    @Test
    fun wrongSeatAndStaleRevisionAreDistinguished() {
        val action =
            OnlineAction(
                "8327a1aa-0f32-4ef3-bf91-d21bd80728a7",
                1,
                "e2",
                "e4",
                gameId = FIXTURE_GAME_ID
            )
        val wrongSeat = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("wrong-seat"))
        )
        val stale = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("stale-revision"))
        )
        assertEquals(
            ServiceReply.Error(422, "actionNotAllowed"),
            wrongSeat.move("player-token", action)
        )
        assertEquals(
            ServiceReply.Error(409, "staleRevision"),
            stale.move("player-token", action)
        )
    }

    @Test
    fun lostReplyRetryKeepsTheOriginalActionAndPlayerToken() {
        val fixture = fixture("lost-reply-retry")
        val bodies = mutableListOf<String?>()
        val credentials = mutableListOf<String?>()
        val transport = ServiceTransport { _, _, credential, body ->
            bodies += body
            credentials += credential
            if (bodies.size == 1) throw java.io.IOException("reply lost")
            HttpResponse(fixture.getInt("status"), fixture.getJSONObject("response").toString())
        }
        val client = OnlineServiceClient("https://example.test", transport)
        val action =
            OnlineAction(
                "8327a1aa-0f32-4ef3-bf91-d21bd80728a7",
                1,
                "e2",
                "e4",
                gameId = FIXTURE_GAME_ID
            )
        assertEquals(ServiceReply.Uncertain, client.move("player-token", action))
        val retry = client.move("player-token", action) as ServiceReply.Game
        assertEquals(2L, retry.acceptedRevision)
        assertEquals(bodies[0], bodies[1])
        assertEquals(listOf("player-token", "player-token"), credentials)
    }

    @Test
    fun serverFailureDoesNotReportAnActionAsRejected() {
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ -> HttpResponse(503, "") }
        )
        assertEquals(
            ServiceReply.Uncertain,
            client.move("player-token", OnlineAction("id", 0, "e2", "e4", gameId = FIXTURE_GAME_ID))
        )
    }

    /** Both Clocks, and which one runs, counted from the reply's arrival, not the request. */
    @Test
    fun everyReplyGivesBothClocksCountedFromItsArrival() {
        for ((name, expected) in mapOf(
            "clock-none-running" to Triple(600_000, 600_000, null),
            "clock-white-running" to Triple(600_000, 600_000, Side.White),
            "clock-black-running" to Triple(587_655, 600_000, Side.Black),
            "clock-stopped-by-double" to Triple(587_655, 590_000, null),
            "clock-running-after-take" to Triple(587_655, 590_000, Side.Black),
            "clock-draw-offer-open" to Triple(590_000, 600_000, Side.White),
            "clock-lost-by-white" to Triple(0, 600_000, null)
        )) {
            val (white, black, running) = expected
            val time = TestTimeSource()
            val fixture = FixtureTransport(fixture(name))
            val slow = ServiceTransport { method, url, credential, body ->
                fixture.request(method, url, credential, body).also { time += 3.seconds }
            }

            val clocks = gameIn(OnlineServiceClient("https://example.test", slow, time)).clocks

            assertEquals(name, running, clocks.running)
            assertEquals(name, white.milliseconds, clocks.left(Side.White))
            assertEquals(name, black.milliseconds, clocks.left(Side.Black))
            time += 2.seconds
            for ((side, given) in listOf(Side.White to white, Side.Black to black)) {
                val left = if (side == running) given - 2_000 else given
                assertEquals("$name later", left.milliseconds, clocks.left(side))
            }
        }
    }

    @Test
    fun aLossOnTimeIsTheOtherSeatsWinWithTheStakesAward() {
        for ((name, winner, award) in listOf(
            Triple("clock-lost-by-white", Side.Black, MatchScore(0, 2)),
            Triple("clock-lost-by-black", Side.White, MatchScore(4, 0)),
            Triple("clock-retry-after-loss", Side.White, MatchScore(4, 0)),
            Triple("clock-leave-after-loss", Side.White, MatchScore(4, 0))
        )) {
            val client =
                OnlineServiceClient("https://example.test", FixtureTransport(fixture(name)))
            val game = gameIn(client)
            assertEquals(name, GameResult(winner, EndReason.OutOfTime), game.result)
            assertEquals(name, award, game.award)
        }
    }

    private fun gameIn(client: OnlineServiceClient) =
        (client.lookup("player-token") as ServiceReply.Game).game

    @Test
    fun aReplyThatCannotBeTranslatedIsAnsweredAsUncertain() {
        val response = fixture("lookup-playing").getJSONObject("response")
        response.getJSONObject("game").put("state", "paused")
        val client = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("lookup-playing"), response.toString())
        )
        assertEquals(ServiceReply.Uncertain, client.lookup("player-token"))
    }

    /** A local instance has a port of its own; the public address has none. */
    @Test
    fun theConfiguredAddressIsUsedWithAPortOrWithout() {
        val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("endpoint", ".json", cacheDir)
        try {
            for (address in listOf("https://127.0.0.1:18443", "https://play.example.test")) {
                file.writeText("""{"baseUrl":"$address"}""")
                val transport = FixtureTransport(fixture("lookup-playing"))

                OnlineServiceClient(OnlineEndpointFile(file).read(), transport)
                    .lookup("player-token")

                assertEquals("$address/v1/me/game", transport.url)
            }
        } finally {
            file.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun cleartextBaseUrlIsRejected() {
        OnlineServiceClient("http://example.test")
    }

    @Test
    fun confirmedSnapshotIncludesStatusCapturesStakeAndSeatNames() {
        val fixture = fixture("lookup-playing")
        val client = OnlineServiceClient("https://example.test", FixtureTransport(fixture))
        val game = (client.lookup("player-token") as ServiceReply.Game).game
        assertEquals(false, game.inCheck)
        assertEquals(1, game.stake)
        assertEquals(Captures.None, game.captures)
        assertEquals(null, game.nextDoubler)
        assertEquals(SeatNames("Ada", "Grace"), game.names)
    }

    private fun assertBodyMatches(fixture: JSONObject, sent: String) {
        val expected = fixture.getJSONObject("request").getJSONObject("body")
        val body = JSONObject(sent)
        assertEquals(expected.length(), body.length())
        expected.keys().forEach {
            assertEquals(expected.get(it).toString(), body.get(it).toString())
        }
    }

    private fun ServiceReply.Game.stateOrNull(): Snapshot.State = game.state

    private fun fixture(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
    )

    private class FixtureTransport(
        private val fixture: JSONObject,
        private val responseBody: String = fixture.getJSONObject("response").toString()
    ) : ServiceTransport {
        var method = ""
        var url = ""
        var credential: String? = ""
        var body: String? = null

        override fun request(
            method: String,
            url: String,
            credential: String?,
            body: String?
        ): HttpResponse {
            this.method = method
            this.url = url
            this.credential = credential
            this.body = body
            return HttpResponse(fixture.getInt("status"), responseBody)
        }
    }
}
