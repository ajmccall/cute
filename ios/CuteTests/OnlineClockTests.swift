import Foundation
import Observation
import Testing
@testable import Cute

/// Each Player's Clock in an online game (online-game#C38, C39, C50 and C64 to C71): what each strip shows, how this
/// phone counts it down from the service's times, and what it does at 0:00, from the contract's own replies and a time
/// the tests control.
@MainActor @Suite struct OnlineClockTests {
    private let time = TestClock()

    // MARK: Showing the times and whose turn it is (online-game#C39, C64 to C66)

    @Test(arguments: [
        // Each phone's own strip, then the opponent's: the time and how it is marked.
        ("lookup-playing", "10:00", ClockContent.Look.outlined, "10:00", ClockContent.Look.plain),
        ("clock-none-running", "10:00", .outlined, "10:00", .plain),
        ("clock-white-running", "10:00", .plain, "10:00", .filled),
        ("clock-black-running", "9:48", .plain, "10:00", .filled),
        ("clock-stopped-by-double", "9:50", .outlined, "9:48", .plain),
        ("clock-running-after-take", "9:48", .plain, "9:50", .filled),
        ("clock-draw-offer-open", "9:50", .filled, "10:00", .plain),
        ("clock-draw-offer-open-opponent-read", "10:00", .plain, "9:45", .filled),
        ("clock-lost-by-black", "0:00", .plain, "9:48", .plain),
        ("clock-lost-by-white", "0:00", .plain, "10:00", .plain),
        ("clock-leave-after-loss", "0:00", .plain, "9:48", .plain),
    ])
    func eachStripShowsItsPlayersTimeAndTheSideToMovesIsMarked(
        name: String, own: String, ownLook: ClockContent.Look, theirs: String, theirLook: ClockContent.Look
    ) async throws {
        let game = try await openFixture(name, clock: time).game
        let seat = try #require(game.reply?.seat)
        #expect(game.clock(on: seat)?.time == own)
        #expect(game.clock(on: seat)?.look == ownLook)
        #expect(game.clock(on: seat.opponent)?.time == theirs)
        #expect(game.clock(on: seat.opponent)?.look == theirLook)
    }

    @Test func anAutomaticDoubleStopsBothClocksWithTheSideToMovesStillMarked() async throws {
        let game = try await openFixture("automatic-triggered", clock: time).game
        let toMove = try #require(game.position?.sideToMove)
        #expect(game.clock(on: toMove)?.look == .outlined)
        #expect(game.clock(on: toMove.opponent)?.look == .plain)
    }

    @Test(arguments: [
        (600_000, "10:00", "Your clock, 10 minutes left"),
        (522_000, "8:42", "Your clock, 8 minutes 42 seconds left"),
        (521_001, "8:42", "Your clock, 8 minutes 42 seconds left"),
        (247_000, "4:07", "Your clock, 4 minutes 7 seconds left"),
        (61_000, "1:01", "Your clock, 1 minute 1 second left"),
        (60_000, "1:00", "Your clock, 1 minute left"),
        (59_999, "1:00", "Your clock, 1 minute left"),
        (30_000, "0:30", "Your clock, 30 seconds left"),
        (1, "0:01", "Your clock, 1 second left"),
        (0, "0:00", "Your clock, 0 seconds left"),
    ])
    func aTimeIsMinutesAndSecondsRoundedUpAndReadInWords(milliseconds: Int, shown: String, spoken: String) async throws {
        let game = try await openFixture("clock-stopped-by-double", [
            "clocks": ["remainingMs": ["white": 365_000, "black": milliseconds], "running": NSNull()],
        ], clock: time).game
        #expect(game.clock(on: .black)?.time == shown)
        #expect(game.clock(on: .black)?.label == spoken)
        #expect(game.clock(on: .white)?.label == "White's clock, 6 minutes 5 seconds left")
    }

    // MARK: Counting down (online-game#C64, C65, C67)

    @Test func theRunningClockCountsDownOnceASecondAndTheOtherStaysAsItIs() async throws {
        let (game, _, _) = try await openFixture("clock-black-running", Self.times(white: 587_655, black: 522_400, running: "black"),
                                                 clock: time)
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        #expect(game.clock(on: .black)?.time == "8:43")

        for (step, shown) in [(400, "8:42"), (999, "8:42"), (1, "8:41"), (1000, "8:40")] {
            await advance(.milliseconds(step))
            #expect(game.clock(on: .black)?.time == shown)
            #expect(game.clock(on: .black)?.look == .filled)
            #expect(game.clock(on: .white)?.time == "9:48")
        }
    }

    @Test(arguments: ["clock-none-running", "clock-stopped-by-double", "automatic-triggered", "clock-lost-by-black"])
    func whileNoClockRunsNeitherCountsDown(name: String) async throws {
        let game = try await openFixture(name, clock: time).game
        let before = [game.clock(on: .white), game.clock(on: .black)]
        time.advance(by: .seconds(5))
        await game.clocks.countDown()
        #expect([game.clock(on: .white), game.clock(on: .black)] == before)
    }

    @Test func eachNewerReplyReplacesBothTimesEvenAtTheSameRevision() async throws {
        let (game, service, _) = try await openFixture("clock-black-running", clock: time)
        time.advance(by: .seconds(3))
        service.game = try fixtureGame("clock-black-running", Self.times(white: 587_655, black: 595_800, running: "black"))
        await game.refresh(polling: true)
        #expect(game.clock(on: .black)?.time == "9:56")

        // Counted from that reply's arrival, not the one before it.
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        await advance(.seconds(2))
        #expect(game.clock(on: .black)?.time == "9:54")
    }

    @Test func aReplyWithOnlyNewerTimesAndEachSecondRedrawNothingButTheClocks() async throws {
        let (game, service, _) = try await openFixture("clock-black-running", clock: time)
        nonisolated(unsafe) var redrawn = false
        withObservationTracking {
            _ = (game.bandAbove, game.canMove, game.canResign, game.tag(on: .black), game.lowTimeAnnouncement?.text)
        } onChange: { redrawn = true }
        time.advance(by: .seconds(3))
        service.game = try fixtureGame("clock-black-running", Self.times(white: 587_655, black: 595_800, running: "black"))
        await game.refresh(polling: true)
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        await advance(.seconds(2))
        #expect(game.clock(on: .black)?.time == "9:54")
        #expect(!redrawn)
    }

    @Test func anOlderReplyNeverReplacesTheTimes() async throws {
        let (game, service, _) = try await openFixture("clock-running-after-take", clock: time)
        service.game = try fixtureGame("clock-white-running", ["seat": "white"])
        await game.refresh(polling: true)
        #expect(game.clock(on: .white)?.time == "9:48")
        #expect(game.clock(on: .black)?.time == "9:50")
        #expect(game.clock(on: .black)?.look == .filled)
    }

    @Test func aBoardOpenedLaterCountsFromWhenItsTimesArrived() async throws {
        // Held on Online play for 90 seconds before its board opens, and offline by then.
        let service = ScreenTransport(game: try fixtureGame("clock-black-running"))
        let held = try JSONDecoder().decode(OnlineSnapshot.self, from: JSONSerialization.data(withJSONObject: service.game))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: service),
                              matchID: held.match.id, playerToken: "private-seat", pendingStore: DrawPendingStore(),
                              initialReply: OnlineGameReply(seat: held.seat, game: held), clock: time)
        time.advance(by: .seconds(90))
        service.failing = true
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        await game.refresh()
        await settle()
        #expect(game.connection == .disconnected)
        #expect(game.clock(on: .black)?.time == "8:30")
    }

    @Test func offlineAndWhileCheckingTheRunningClockGoesOnCounting() async throws {
        let (game, service, _) = try await openFixture("clock-draw-offer-open", clock: time)
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        service.failing = true
        await game.refresh(polling: true)
        await advance(.seconds(8))
        #expect(game.connection == .disconnected)
        #expect(game.clock(on: .white)?.time == "9:42")
        #expect(game.clock(on: .white)?.look == .filled)

        service.failing = false
        service.holdingLookups = true
        let retry = Task { await game.refresh() }
        await service.lookupArrived()
        await advance(.seconds(1))
        #expect(game.connection == .checking)
        #expect(game.clock(on: .white)?.time == "9:41")
        service.releaseLookup()
        await retry.value
        #expect(game.clock(on: .white)?.time == "9:50", "The service's time replaces this phone's count")
    }

    // MARK: At 0:00 on this phone, before the result (online-game#C69)

    @Test func at000OnYourTurnTheBoardAndTheGameActionsPauseUntilTheResultComes() async throws {
        let (game, service, _) = try await openFixture("clock-draw-offer-open", Self.times(white: 1_500, black: 600_000, running: "white").merging([
            "pendingDraw": NSNull(), "offerDrawAvailable": true,
        ]) { $1 }, clock: time)
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        let from = try #require(game.reply?.game.legalMoves.first?.from)
        game.tap(from)
        #expect(game.selection == from)
        #expect(game.canMove && game.canOfferDouble && game.canOfferDraw && game.canResign)

        await advance(.milliseconds(500))
        #expect(game.canMove, "Not while a part second is left")
        await advance(.seconds(1))
        #expect(game.clock(on: .white)?.time == "0:00")
        #expect(game.clock(on: .white)?.look == .outlined)
        #expect(game.selection == nil)
        #expect(!game.canMove && !game.canOfferDouble && !game.canOfferDraw && !game.canResign)
        #expect(game.canLeaveMatch)
        #expect(game.connection == .current)
        #expect(game.bandAbove.spoken == "Your move.", "No result until the service confirms one")

        time.advance(by: .seconds(4))
        await settle()
        #expect(game.clock(on: .white)?.time == "0:00", "It stops there")

        // The service still had time left: the board goes on.
        service.game = try fixtureGame("clock-draw-offer-open", Self.times(white: 700, black: 600_000, running: "white").merging([
            "pendingDraw": NSNull(), "offerDrawAvailable": true,
        ]) { $1 })
        await game.refresh(polling: true)
        #expect(game.clock(on: .white)?.time == "0:01")
        #expect(game.clock(on: .white)?.look == .filled)
        #expect(game.canMove && game.canResign)
    }

    /// A move made in time waits for a routine check already on its way, and the phone counts to 0:00 meanwhile: it is
    /// still sent, for the service to decide.
    @Test func aMoveMadeBefore000DuringARoutineCheckIsStillSent() async throws {
        let (game, service, store) = try await openFixture(
            "clock-draw-offer-open", Self.times(white: 1_000, black: 600_000, running: "white"), clock: time)
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        service.holdingLookups = true
        let poll = Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        let move = try #require(game.reply?.game.legalMoves.first)
        game.tap(move.from)
        let sending = Task { await game.tapSquare(move.to) }
        await settle()
        await advance(.seconds(1))
        #expect(game.clock(on: .white)?.time == "0:00")
        #expect(game.unconfirmedMove?.to == move.to)
        #expect(!game.canMove)
        service.releaseLookup(.lost)
        await poll.value
        await sending.value
        #expect(store.sent.map(\.to) == [move.to.coordinate])
    }

    @Test func at000OnTheOpponentsTurnResignationAndTheDrawAnswersPause() async throws {
        let game = try await openFixture("clock-draw-offer-open-opponent-read",
                                         Self.times(white: 1_000, black: 600_000, running: "white"), clock: time).game
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        #expect(game.canAnswerDraw && game.canResign)
        await advance(.seconds(1))
        #expect(game.clock(on: .white)?.time == "0:00")
        #expect(game.clock(on: .white)?.look == .outlined)
        #expect(!game.canAnswerDraw && !game.canResign)
        #expect(game.canLeaveMatch)
    }

    // MARK: A loss on time (online-game#C11, C66, C68, C69)

    @Test(arguments: [
        ("clock-lost-by-black", "black", "Game over. White wins 2 points. You ran out of time. Ada not ready, Grace not ready."),
        ("clock-lost-by-black", "white", "Game over. You win 2 points. Black ran out of time. Grace not ready, Ada not ready."),
        ("clock-lost-by-white", "white", "Game over. Black wins 1 point. You ran out of time. Grace not ready, Ada not ready."),
        ("clock-lost-by-white", "black", "Game over. You win 1 point. White ran out of time. Ada not ready, Grace not ready."),
    ])
    func eachPhoneShowsWhoRanOutOfTime(name: String, seat: String, status: String) async throws {
        let game = try await openFixture(name, ["seat": seat], clock: time).game
        #expect(game.bandAbove.spoken == status)
        #expect(game.answerRow == .betweenGames(nextGame: true))
    }

    @Test func aLossOnTimeCanEndTheMatch() async throws {
        let game = try await openFixture("clock-lost-by-black", [
            "state": "matchOver",
            "match": ["id": "00000000-0000-4000-8000-000000000201", "target": 1,
                      "scoreHalfPoints": ["white": 4, "black": 0], "ready": NSNull(),
                      "result": ["winner": "white", "reason": "targetReached"]],
        ], clock: time).game
        #expect(game.bandAbove.spoken == "Game over. You lost the match. You ran out of time.")
        #expect(game.answerRow == .nextSteps)
    }

    @Test func anActionThatWasTooLateShowsTheLossAndNotARejection() async throws {
        let (game, service, store) = try await openFixture("clock-draw-offer-open", ["pendingDraw": NSNull(), "offerDrawAvailable": true],
                                                           clock: time)
        service.rejecting = true
        service.game = try fixtureGame("clock-lost-by-white")
        await game.offerDraw()
        #expect(game.bandAbove.spoken == "Game over. Black wins 1 point. You ran out of time. Grace not ready, Ada not ready.")
        #expect(game.clock(on: .white)?.time == "0:00")
        #expect(store.pending == nil)
    }

    @Test func aTapOvertakenByTheLossShowsTheLossAndNotARejection() async throws {
        let (game, service, _) = try await openFixture("clock-draw-offer-open", ["pendingDraw": NSNull(), "offerDrawAvailable": true],
                                                       clock: time)
        service.game = try fixtureGame("clock-lost-by-white")
        service.holdingLookups = true
        let poll = Task { await game.refresh(polling: true) }
        await service.lookupArrived()
        let offer = Task { await game.offerDraw() }
        await settle()
        service.releaseLookup()
        await poll.value
        await offer.value
        #expect(service.actionsReceived == 0)
        #expect(game.bandAbove.spoken == "Game over. Black wins 1 point. You ran out of time. Grace not ready, Ada not ready.")
    }

    // MARK: What the band and Resume say about Clocks (online-game#C65, C67)

    @Test func yourFirstMoveSaysClocksStartAfterItOnceTheOtherPlayerHasMoved() async throws {
        let caption = "Clocks start after your first move"
        let second = try await openFixture("clock-none-running", clock: time).game
        #expect(second.bandAbove.headline == "Your move")
        #expect(second.bandAbove.caption == caption)
        #expect(second.bandAbove.spoken == "Your move. Clocks start after your first move.")

        // Not for the Player who moves first, before or after that move, nor once a Clock runs.
        #expect(try await openFixture("lookup-playing", clock: time).game.bandAbove.caption == nil)
        #expect(try await openFixture("clock-none-running", ["seat": "white"], clock: time).game.bandAbove.caption == nil)
        #expect(try await openFixture("clock-white-running", clock: time).game.bandAbove.caption == nil)
        #expect(try await openFixture("clock-white-running", ["seat": "white"], clock: time).game.bandAbove.caption == nil)
    }

    @Test func anyOtherCaptionShowsInsteadOfTheOneAboutClocks() async throws {
        let checked = try await openFixture("clock-none-running", ["inCheck": true], clock: time).game
        #expect(checked.bandAbove.caption == "Check")
        let offered = try await openFixture("clock-none-running", [
            "pendingDraw": ["offerId": "00000000-0000-4000-8000-000000000501", "offerer": "white", "responder": "black"],
        ], clock: time).game
        #expect(offered.bandAbove.caption?.contains("Clocks") != true)
    }

    @Test(arguments: [
        ("clock-draw-offer-open", "Your clock is still running."),
        ("clock-black-running", nil),
        ("clock-stopped-by-double", nil),
        ("clock-none-running", nil),
        ("clock-lost-by-black", nil),
    ] as [(String, String?)])
    func offlineTheBandSaysWhenYourOwnClockIsStillRunning(name: String, line: String?) async throws {
        let (game, service, _) = try await openFixture(name, clock: time)
        service.failing = true
        await game.refresh(polling: true)
        #expect(game.bandAbove.eyebrow == "Last confirmed position")
        #expect(game.bandAbove.headline == "Couldn’t confirm the latest game state.")
        #expect(game.bandAbove.reason == line)
    }

    @Test(arguments: ["clock-draw-offer-open", "clock-black-running"])
    func offlineTheBandSaysTheResultWaitsOnceEitherPlayersRunningClockIsAt000(name: String) async throws {
        let (game, service, _) = try await openFixture(name, clock: time)
        service.failing = true
        await game.refresh(polling: true)
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        await advance(.seconds(601))
        #expect(game.bandAbove.reason == "The result comes when you reconnect.")
        #expect(game.answerRow == .retry)
    }

    @Test(arguments: [
        // White's own offer is open, so its headline is still the turn's.
        ("clock-draw-offer-open", "Your move, and your clock is running."),
        ("clock-none-running", "Your move"),
        ("lookup-playing", "Your move"),
        ("clock-black-running", "Black to move"),
        ("clock-stopped-by-double", "Waiting for White"),
    ])
    func resumeSaysWhenYourClockIsRunning(name: String, status: String) async throws {
        let game = try await openFixture(name, clock: time).game
        #expect(game.resumeStatus == status)
    }

    /// The other Player's offer is on the board, but Resume still says that your Clock is running.
    @Test func resumeSaysYourClockIsRunningWithTheOtherPlayersOfferOpen() async throws {
        let game = try await openFixture("clock-black-running", ["pendingDraw": [
            "offerId": "00000000-0000-4000-8000-000000000501", "offerer": "white", "responder": "black"], "seat": "black"], clock: time).game
        #expect(game.bandAbove.headline == "White offered a draw.")
        #expect(game.resumeStatus == "Your move, and your clock is running.")
    }

    /// At 0:00 nothing runs by this phone's count, so Resume has the board's own headline until the service says more.
    @Test func resumeStopsSayingYourClockIsRunningAt000() async throws {
        for (offer, status) in [(NSNull() as Any, "Your move"),
                                (["offerId": "00000000-0000-4000-8000-000000000501", "offerer": "white", "responder": "black"],
                                 "White offered a draw.")] {
            let game = try await openFixture("clock-black-running", Self.times(white: 600_000, black: 2_000, running: "black").merging([
                "seat": "black", "pendingDraw": offer]) { $1 }, clock: time).game
            let counting = Task { await game.clocks.countDown(onBoard: false) }
            defer { counting.cancel() }
            await advance(.seconds(1))
            #expect(game.resumeStatus == "Your move, and your clock is running.")
            await advance(.seconds(1))
            #expect(game.resumeStatus == status)
        }
    }

    // MARK: One minute left (online-game#C71)

    @Test func yourOwnRunningClockReaching100IsSaidOnceAGame() async throws {
        let (game, service, _) = try await openFixture("clock-draw-offer-open", Self.times(white: 62_000, black: 600_000, running: "white"),
                                                       clock: time)
        let counting = Task { await game.clocks.countDown() }
        await advance(.seconds(1))
        #expect(game.lowTimeAnnouncement == nil)
        await advance(.seconds(1))
        #expect(game.clock(on: .white)?.time == "1:00")
        #expect(game.lowTimeAnnouncement?.text == "1 minute left on your clock.")
        let first = game.lowTimeAnnouncement?.gameID
        counting.cancel()

        // A reply that puts it back over 1:00 doesn't have it said again.
        service.game = try fixtureGame("clock-draw-offer-open", Self.times(white: 60_500, black: 600_000, running: "white"))
        await game.refresh(polling: true)
        #expect(game.clock(on: .white)?.time == "1:01")
        let countingAgain = Task { await game.clocks.countDown() }
        defer { countingAgain.cancel() }
        await advance(.milliseconds(500))
        #expect(game.clock(on: .white)?.time == "1:00")
        #expect(game.lowTimeAnnouncement?.gameID == first)
    }

    @Test(arguments: [
        ("clock-draw-offer-open", 60_000, 600_000, "white", "Already at 1:00 when the board opens"),
        ("clock-draw-offer-open", 45_000, 600_000, "white", "Already below 1:00 when the board opens"),
        ("clock-black-running", 600_000, 61_000, "black", "The opponent's Clock"),
        ("clock-stopped-by-double", 600_000, 60_000, nil, "A stopped Clock"),
    ] as [(String, Int, Int, String?, String)])
    func noOtherClockAt100IsSaid(name: String, white: Int, black: Int, running: String?, why: String) async throws {
        let game = try await openFixture(name, Self.times(white: white, black: black, running: running), clock: time).game
        let counting = Task { await game.clocks.countDown() }
        defer { counting.cancel() }
        await advance(.seconds(1))
        await advance(.seconds(1))
        #expect(game.lowTimeAnnouncement == nil, Comment(rawValue: why))
    }

    /// The count is behind the service's, so the next reply can take it past 1:00 without showing 1:00 itself.
    @Test(arguments: ["white", nil] as [String?])
    func aReplyThatTakesYourOwnClockPast100SaysSo(runningBefore: String?) async throws {
        let (game, service, _) = try await openFixture(
            "clock-draw-offer-open", Self.times(white: 60_500, black: 600_000, running: runningBefore), clock: time)
        let counting = Task { await game.clocks.countDown() }
        await settle()
        #expect(game.clock(on: .white)?.time == "1:01")
        #expect(game.lowTimeAnnouncement == nil)
        counting.cancel()

        service.game = try fixtureGame("clock-draw-offer-open", Self.times(white: 58_600, black: 600_000, running: "white"))
        await game.refresh(polling: true)
        let countingAgain = Task { await game.clocks.countDown() }
        defer { countingAgain.cancel() }
        await settle()
        #expect(game.clock(on: .white)?.time == "0:59")
        #expect(game.lowTimeAnnouncement?.text == "1 minute left on your clock.")
    }

    @Test func aBoardOpenedAgainBelow100SaysNothing() async throws {
        let (game, _, _) = try await openFixture("clock-draw-offer-open", Self.times(white: 65_000, black: 600_000, running: "white"),
                                                 clock: time)
        let firstVisit = Task { await game.clocks.countDown() }
        await advance(.seconds(1))
        firstVisit.cancel()
        let onResume = Task { await game.clocks.countDown(onBoard: false) }
        await advance(.seconds(9))
        #expect(game.lowTimeAnnouncement == nil)
        onResume.cancel()
        let secondVisit = Task { await game.clocks.countDown() }
        defer { secondVisit.cancel() }
        await advance(.seconds(1))
        #expect(game.clock(on: .white)?.time == "0:54")
        #expect(game.lowTimeAnnouncement == nil)
    }

    // MARK: Helpers

    /// Overrides with these times left, in milliseconds.
    private static func times(white: Int, black: Int, running: String?) -> [String: Any] {
        ["clocks": ["remainingMs": ["white": white, "black": black], "running": running.map { $0 as Any } ?? NSNull()]]
    }

    /// Moves time on once the countdown waits for it, and lets what that wakes happen.
    private func advance(_ duration: Duration) async {
        for _ in 0..<200 where time.sleepers == 0 { await Task.yield() }
        time.advance(by: duration)
        await settle()
    }

    private func settle() async {
        for _ in 0..<200 { await Task.yield() }
    }
}
