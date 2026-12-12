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

@RunWith(AndroidJUnit4::class)
class OnlineServiceClientTest {
    @Test
    fun joinSendsInviteInBodyAndCandidateCredentialAsBearer() {
        val transport = FixtureTransport(fixture("preassigned-seat.json"))
        val client = OnlineServiceClient("https://example.test", transport)

        client.join("  private-invite  ", "candidate-credential")

        assertEquals("POST", transport.method)
        assertEquals("https://example.test/v1/game-joins", transport.url)
        assertEquals("candidate-credential", transport.credential)
        val body = JSONObject(transport.body!!)
        assertEquals(1, body.length())
        assertEquals("private-invite", body.getString("invite"))
    }

    @Test
    fun preassignedSeatReadsTheConfirmedPosition() {
        val fixture = fixture("preassigned-seat.json")
        val transport = FixtureTransport(fixture)
        val client = OnlineServiceClient("https://example.test", transport)

        val reply = client.getGame("game-example", "private-seat") as ServiceReply.Game

        assertEquals(Side.White, reply.seat)
        assertEquals(0L, reply.game.revision)
        assertEquals(Position.Opening, reply.game.position)
        assertTrue(Move(Square.of("e2"), Square.of("e4")) in reply.game.legalMoves)
        assertEquals("GET", transport.method)
        assertEquals("https://example.test/v1/games/game-example", transport.url)
        assertEquals("private-seat", transport.credential)
    }

    @Test
    fun pendingDoubleIsReadFromTheConfirmedSnapshot() {
        val response = fixture("preassigned-seat.json")
        response.getJSONObject("response").getJSONObject("game")
            .put("state", "awaitingDouble")
            .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))
        val client = OnlineServiceClient("https://example.test", FixtureTransport(response))

        val game = (client.getGame("game-example", "private-seat") as ServiceReply.Game).game

        assertEquals(PendingDouble(Side.White, Side.Black), game.pendingDouble)
    }

    @Test
    fun finalResultIncludesEachSeatsAward() {
        val response = fixture("preassigned-seat.json")
        response.getJSONObject("response").getJSONObject("game")
            .put("state", "finished")
            .put(
                "result",
                JSONObject().put("winner", JSONObject.NULL).put("reason", "stalemate")
                    .put("awardHalfPoints", JSONObject().put("white", 1).put("black", 1))
            )
        val client = OnlineServiceClient("https://example.test", FixtureTransport(response))

        val game = (client.getGame("game-example", "private-seat") as ServiceReply.Game).game

        assertEquals(GameResult(null, EndReason.Stalemate), game.result)
        assertEquals(MatchScore(1, 1), game.award)
    }

    @Test
    fun aReplyThatCannotBeTranslatedIsAnsweredAsUncertain() {
        val response = fixture("preassigned-seat.json")
        response.getJSONObject("response").getJSONObject("game").put("state", "paused")
        val client = OnlineServiceClient("https://example.test", FixtureTransport(response))

        assertEquals(ServiceReply.Uncertain, client.getGame("game-example", "private-seat"))
    }

    @Test
    fun automaticDecisionIsReadWithItsOwnStakesAndNoAnswer() {
        val client =
            OnlineServiceClient(
                "https://example.test",
                FixtureTransport(fixture("automatic-triggered.json"))
            )

        val game = (client.getGame("game-example", "seat") as ServiceReply.Game).game

        assertEquals(Snapshot.State.AwaitingAutomatic, game.state)
        assertEquals(
            PendingAutomatic(
                "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
                1,
                2,
                null
            ),
            game.pendingAutomatic
        )
        assertEquals(null, game.automaticOutcome)
    }

    @Test
    fun answeredSeatReadsOnlyItsOwnAnswerAndTheOpponentReadsNone() {
        val answered = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("automatic-first-answer.json"))
        )
        val opponent = OnlineServiceClient(
            "https://example.test",
            FixtureTransport(fixture("automatic-opponent-read.json"))
        )

        val own = (answered.getGame("game-example", "seat") as ServiceReply.Game).game
        val other = (opponent.getGame("game-example", "seat") as ServiceReply.Game).game

        assertEquals("continue", own.pendingAutomatic?.yourAnswer)
        assertEquals(null, other.pendingAutomatic?.yourAnswer)
        assertEquals(own.pendingAutomatic?.decisionId, other.pendingAutomatic?.decisionId)
        assertEquals(null, other.result)
    }

    @Test
    fun resolvedDecisionPublishesBothChoicesAndTheOutcome() {
        val client =
            OnlineServiceClient(
                "https://example.test",
                FixtureTransport(fixture("automatic-resolution.json"))
            )

        val game = (client.getGame("game-example", "seat") as ServiceReply.Game).game

        assertEquals(
            AutomaticOutcome(
                "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
                1,
                2,
                "continue",
                "stop",
                "whiteContinued"
            ),
            game.automaticOutcome
        )
        assertEquals(1, game.stake)
        assertEquals(GameResult(Side.White, EndReason.OpponentStopped), game.result)
        assertEquals(MatchScore(2, 0), game.award)
    }

    @Test
    fun answerAutomaticSendsItsDecisionIdentityAndAnswer() {
        val fixture = fixture("automatic-first-answer.json")
        val transport = FixtureTransport(fixture)
        val client = OnlineServiceClient("https://example.test", transport)
        val action =
            MoveAction(
                "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b12",
                11,
                decisionId = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90",
                answer = "continue",
                kind = "answerAutomatic"
            )

        val reply = client.move("game-example", "private-seat", action) as ServiceReply.Game

        assertEquals(12L, reply.acceptedRevision)
        val body = JSONObject(transport.body!!)
        val expected = fixture.getJSONObject("request").getJSONObject("body")
        assertEquals(expected.length(), body.length())
        expected.keys().forEach {
            assertEquals(expected.get(it).toString(), body.get(it).toString())
        }
    }

    @Test
    fun missingCredentialIsSentAsAnUnauthenticatedRequest() {
        var sentCredential: String? = "unexpected"
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { _, _, credential, _ ->
                    sentCredential = credential
                    HttpResponse(401, "{\"error\":\"invalidCredential\"}")
                }
            )
        assertEquals(
            ServiceReply.Error(401, "invalidCredential"),
            client.getGame("game-example", null)
        )
        assertEquals(null, sentCredential)
    }

    @Test
    fun acceptedMoveUsesTheOriginalActionAndReturnsTheCommittedRevision() {
        val fixture = fixture("move-accepted.json")
        val transport = FixtureTransport(fixture)
        val client = OnlineServiceClient("https://example.test", transport)
        val action = MoveAction("8327a1aa-0f32-4ef3-bf91-d21bd80728a7", 0, "e2", "e4")

        val reply = client.move("game-example", "private-seat", action) as ServiceReply.Game

        assertEquals(1L, reply.acceptedRevision)
        assertEquals(1L, reply.game.revision)
        assertEquals("POST", transport.method)
        assertEquals("https://example.test/v1/games/game-example/actions", transport.url)
        val body = JSONObject(transport.body!!)
        val expected = fixture.getJSONObject("request").getJSONObject("body")
        assertEquals(expected.length(), body.length())
        expected.keys().forEach {
            assertEquals(expected.get(it).toString(), body.get(it).toString())
        }
    }

    @Test
    fun offerDoubleSendsOnlyItsOriginalIdentityRevisionAndKind() {
        val transport = FixtureTransport(fixture("move-accepted.json"))
        val client = OnlineServiceClient("https://example.test", transport)
        val action = MoveAction("offer-id", 4, kind = "offerDouble")

        client.move("game-example", "private-seat", action)

        val body = JSONObject(transport.body!!)
        assertEquals(3, body.length())
        assertEquals("offer-id", body.getString("actionId"))
        assertEquals(4L, body.getLong("expectedRevision"))
        assertEquals("offerDouble", body.getString("kind"))
    }

    @Test
    fun serverFailureDoesNotReportAnActionAsRejected() {
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport { _, _, _, _ ->
                    HttpResponse(503, "")
                }
            )
        val reply = client.move("game-example", "private-seat", MoveAction("id", 0, "e2", "e4"))
        assertEquals(ServiceReply.Uncertain, reply)
    }

    @Test
    fun wrongSeatAndStaleRevisionAreDistinguished() {
        val action = MoveAction("8327a1aa-0f32-4ef3-bf91-d21bd80728a7", 0, "e2", "e4")
        val wrongSeat =
            OnlineServiceClient(
                "https://example.test",
                FixtureTransport(fixture("wrong-seat.json"))
            )
        val stale =
            OnlineServiceClient(
                "https://example.test",
                FixtureTransport(fixture("stale-revision.json"))
            )
        assertEquals(
            ServiceReply.Error(422, "actionNotAllowed"),
            wrongSeat.move("game-example", "seat", action)
        )
        assertEquals(
            ServiceReply.Error(409, "staleRevision"),
            stale.move("game-example", "seat", action)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun cleartextBaseUrlIsRejected() {
        OnlineServiceClient("http://example.test")
    }

    @Test
    fun confirmedSnapshotIncludesStatusAndCaptures() {
        val client =
            OnlineServiceClient(
                "https://example.test",
                FixtureTransport(fixture("preassigned-seat.json"))
            )
        val game = (client.getGame("game-example", "seat") as ServiceReply.Game).game
        assertEquals(false, game.inCheck)
        assertEquals(1, game.stake)
        assertEquals(Captures.None, game.captures)
        assertEquals(null, game.nextDoubler)
    }

    @Test
    fun lostReplyRetryKeepsTheOriginalAction() {
        val fixture = fixture("lost-reply-retry.json")
        val bodies = mutableListOf<String?>()
        val transport = ServiceTransport { _, _, _, body ->
            bodies.add(body)
            if (bodies.size == 1) throw java.io.IOException("reply lost")
            HttpResponse(fixture.getInt("status"), fixture.getJSONObject("response").toString())
        }
        val client = OnlineServiceClient("https://example.test", transport)
        val action = MoveAction("8327a1aa-0f32-4ef3-bf91-d21bd80728a7", 0, "e2", "e4")
        assertEquals(ServiceReply.Uncertain, client.move("game-example", "seat", action))
        val retry = client.move("game-example", "seat", action) as ServiceReply.Game
        assertEquals(1L, retry.acceptedRevision)
        assertEquals(bodies[0], bodies[1])
    }

    private fun fixture(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open(
            name
        ).bufferedReader().use {
            it.readText()
        }
    )

    private class FixtureTransport(private val fixture: JSONObject) : ServiceTransport {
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
            return HttpResponse(
                fixture.getInt("status"),
                fixture.getJSONObject("response").toString()
            )
        }
    }
}
