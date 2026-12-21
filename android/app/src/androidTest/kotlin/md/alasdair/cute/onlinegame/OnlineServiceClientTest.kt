package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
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
            val target = body.getInt("target")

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
            assertEquals(target, reply.game.match.target)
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
                changedBody.getInt("target")
            )
        )
        assertBodyMatches(changed, changedTransport.body!!)

        val unsupported = fixture("join-unsupported-target")
        val unsupportedBody = unsupported.getJSONObject("request").getJSONObject("body")
        val unsupportedTransport = FixtureTransport(unsupported)
        assertEquals(
            ServiceReply.Error(400, "invalidRequest"),
            OnlineServiceClient("https://example.test", unsupportedTransport).matchmake(
                "player-token",
                unsupportedBody.getString("joinId"),
                unsupportedBody.getInt("target")
            )
        )
        assertBodyMatches(unsupported, unsupportedTransport.body!!)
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

    @Test
    fun drawOfferFixturesReadTheSharedOfferAndOnlyTheOfferersQueuedMove() {
        val offered = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("draw-offered"))
        ).lookup("player-token") as ServiceReply.Game
        assertEquals(Snapshot.State.AwaitingDraw, offered.game.state)
        assertEquals(PendingDraw(Side.White, Side.Black), offered.game.pendingDraw)
        assertEquals(null, offered.game.queuedMove)
        assertEquals(false, offered.game.offerDrawAvailable)
        assertTrue(Move(Square.of("g1"), Square.of("f3")) in offered.game.legalMoves)

        val queued = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("draw-queued"))
        ).lookup("player-token") as ServiceReply.Game
        assertEquals(Snapshot.State.AwaitingDraw, queued.game.state)
        assertEquals(2L, queued.game.revision)
        assertEquals(Move(Square.of("g1"), Square.of("f3")), queued.game.queuedMove)
        assertEquals(emptyList<Move>(), queued.game.legalMoves)

        val recipient = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("draw-recipient-read"))
        ).lookup("player-token") as ServiceReply.Game
        assertEquals(PendingDraw(Side.White, Side.Black), recipient.game.pendingDraw)
        assertEquals(null, recipient.game.queuedMove)
        assertEquals(emptyList<Move>(), recipient.game.legalMoves)
        assertEquals(false, recipient.game.offerDrawAvailable)
    }

    @Test
    fun drawOfferActionsSendTheContractBodyAndReadTheReply() {
        for (name in listOf("draw-offered", "draw-accepted", "draw-declined")) {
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
            assertEquals(
                fixture.getJSONObject("response").getLong("acceptedRevision"),
                reply.acceptedRevision
            )
        }

        val queued = fixture("draw-queued")
        val transport = FixtureTransport(queued)
        val client = OnlineServiceClient("https://example.test", transport)
        val body = queued.getJSONObject("request").getJSONObject("body")
        val reply = client.move(
            "player-token",
            OnlineAction(
                body.getString("actionId"),
                body.getLong("expectedRevision"),
                body.getString("from"),
                body.getString("to"),
                kind = body.getString("kind"),
                gameId = body.getString("gameId")
            )
        ) as ServiceReply.Game
        assertBodyMatches(queued, transport.body!!)
        assertEquals(2L, reply.acceptedRevision)
        assertEquals(Move(Square.of("g1"), Square.of("f3")), reply.game.queuedMove)
    }

    @Test
    fun queuedPromotionSendsItsChosenPiece() {
        val transport = FixtureTransport(fixture("draw-queued"))
        val client = OnlineServiceClient("https://example.test", transport)
        client.move(
            "player-token",
            OnlineAction(
                "queue-promotion",
                2,
                "a7",
                "a8",
                "knight",
                "queueMove",
                gameId = FIXTURE_GAME_ID
            )
        )
        val body = JSONObject(transport.body!!)
        assertEquals("queueMove", body.getString("kind"))
        assertEquals("a7", body.getString("from"))
        assertEquals("a8", body.getString("to"))
        assertEquals("knight", body.getString("promotion"))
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
        for (name in listOf("draw-offer-wrong-seat", "draw-queue-by-responder")) {
            val fixture = fixture(name)
            val body = fixture.getJSONObject("request").getJSONObject("body")
            val client = OnlineServiceClient("https://example.test", FixtureTransport(fixture))
            val reply = client.move(
                "player-token",
                OnlineAction(
                    body.getString("actionId"),
                    body.getLong("expectedRevision"),
                    body.optString("from"),
                    body.optString("to"),
                    kind = body.getString("kind"),
                    gameId = body.getString("gameId")
                )
            )
            assertEquals(ServiceReply.Error(422, "actionNotAllowed"), reply)
        }
        val tooLate = fixture("draw-queue-too-late")
        val body = tooLate.getJSONObject("request").getJSONObject("body")
        val client = OnlineServiceClient("https://example.test", FixtureTransport(tooLate))
        assertEquals(
            ServiceReply.Error(409, "staleRevision"),
            client.move(
                "player-token",
                OnlineAction(
                    body.getString("actionId"),
                    body.getLong("expectedRevision"),
                    body.getString("from"),
                    body.getString("to"),
                    kind = body.getString("kind"),
                    gameId = body.getString("gameId")
                )
            )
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
