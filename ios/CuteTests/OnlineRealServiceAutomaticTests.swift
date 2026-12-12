import Foundation
import Testing
@testable import Cute

/// Online automatic doubles against a real local HTTPS service built from the feature branch, one fresh
/// database per scenario (`docs/testing.md`, "With a service"). Opt-in: each test skips until its private
/// fixture, holding `endpoint`, `id`, `white` and `black`, is present. Those files contain credentials and are
/// never committed.
@MainActor @Suite struct OnlineRealServiceAutomaticTests {
    @Test(.enabled(if: fixture("real-automatic-continue") != nil))
    func bothContinueResumesTheSamePositionAtDoubleTheStake() async throws {
        let table = try RealTable("real-automatic-continue")
        try await table.triggerDecision()
        #expect(table.white.pendingAutomatic?.currentStake == 1)
        #expect(table.white.pendingAutomatic?.proposedStake == 2)

        await table.answer(.white, .continuePlay)
        #expect(table.white.pendingAutomatic?.yourAnswer == "continue")
        #expect(table.white.automaticOutcome == nil)
        // The other seat's answer is still open and this seat's choice is not disclosed to it.
        let observer = table.reopenedBlack()
        await observer.refresh()
        #expect(observer.pendingAutomatic?.yourAnswer == nil)
        #expect(observer.automaticOutcome == nil)
        #expect(observer.reply?.game.result == nil)
        #expect(observer.canAnswerAutomatic)

        // Black answers from the decision it already displayed, whose revision White's answer has moved past: an
        // eligible answer to the same live decision still counts.
        #expect(table.black.reply?.game.revision == 11)
        #expect(table.black.reply?.game.pendingAutomatic?.decisionId == table.white.pendingAutomatic?.decisionId)
        await table.answer(.black, .continuePlay)
        for seat in [table.white, table.black] {
            await seat.refresh()
            #expect(seat.reply?.game.state == "playing")
            #expect(seat.reply?.game.stake == 2)
            #expect(seat.reply?.game.nextDoubler == nil, "The voluntary right is unchanged")
            #expect(seat.position?.sideToMove == .black, "The position and side to move are kept")
            #expect(seat.automaticOutcome?.choices.white == "continue")
            #expect(seat.automaticOutcome?.choices.black == "continue")
            #expect(seat.automaticOutcome?.outcome == "bothContinued")
            #expect(seat.pendingAutomatic == nil)
        }
        #expect(table.black.canMove)
    }

    @Test(.enabled(if: fixture("real-automatic-first-stop") != nil))
    func aFirstStopWaitsPrivatelyAndTheSoleContinueWinsTheOldStake() async throws {
        let table = try RealTable("real-automatic-first-stop")
        try await table.triggerDecision()
        await table.answer(.black, .stop)
        // A committed Stop does not finish the game or reveal an outcome, even to the seat that stopped.
        #expect(table.black.reply?.game.state == "awaitingAutomatic")
        #expect(table.black.reply?.game.result == nil)
        #expect(table.black.automaticOutcome == nil)
        #expect(table.black.pendingAutomatic?.yourAnswer == "stop")
        await table.white.refresh()
        #expect(table.white.pendingAutomatic?.yourAnswer == nil)
        #expect(table.white.reply?.game.result == nil)
        #expect(table.white.canAnswerAutomatic)

        await table.answer(.white, .continuePlay)
        for seat in [table.white, table.black] {
            await seat.refresh()
            #expect(seat.reply?.game.state == "finished")
            #expect(seat.reply?.game.result?.winner == "white")
            #expect(seat.reply?.game.result?.reason == "opponentStopped")
            #expect(seat.reply?.game.result?.awardHalfPoints.white == 2, "Awarded at the old stake")
            #expect(seat.reply?.game.stake == 1)
            #expect(seat.automaticOutcome?.choices.white == "continue")
            #expect(seat.automaticOutcome?.choices.black == "stop")
            #expect(seat.automaticOutcome?.outcome == "whiteContinued")
            #expect(!seat.canResign)
            #expect(!seat.canOfferDouble)
        }
    }

    @Test(.enabled(if: fixture("real-automatic-both-stop") != nil))
    func bothStopDrawsAndAwardsHalfTheOldStakeToEach() async throws {
        let table = try RealTable("real-automatic-both-stop")
        try await table.triggerDecision()
        await table.answer(.white, .stop)
        await table.answer(.black, .stop)
        for seat in [table.white, table.black] {
            await seat.refresh()
            #expect(seat.reply?.game.result?.reason == "bothStopped")
            #expect(seat.reply?.game.result?.winner == nil)
            #expect(seat.reply?.game.result?.awardHalfPoints.white == 1)
            #expect(seat.reply?.game.result?.awardHalfPoints.black == 1)
            #expect(seat.automaticOutcome?.outcome == "bothStopped")
        }
    }

    @Test(.enabled(if: fixture("real-automatic-move-loss") != nil))
    func aLostTriggeringMoveCommitsItsDecisionOnceAndOnlyOnce() async throws {
        let table = try RealTable("real-automatic-move-loss")
        try await table.nearlyTriggerDecision()
        table.whiteTransport.slipNextCommittedAction()
        try await table.move(.white, "c1", "d2")
        // The move committed, but this seat is not shown a decision it has not confirmed.
        #expect(table.white.connection == .disconnected)
        #expect(table.white.reply?.game.state == "playing")
        #expect(table.white.pendingAutomatic == nil)
        #expect(table.whiteStore.pending?.kind == "move")

        await table.white.refresh() // Reopen: the saved request is retried unchanged and accepted once.
        #expect(table.white.connection == .current)
        #expect(table.white.reply?.game.state == "awaitingAutomatic")
        #expect(table.white.reply?.game.revision == 11)
        #expect(table.whiteStore.pending == nil)
        #expect(table.whiteTransport.sentBodies.count == 2, "The original request and one retry, not a second move")
        #expect(table.whiteTransport.sentBodies.first == table.whiteTransport.sentBodies.last)
        await table.black.refresh()
        #expect(table.black.reply?.game.revision == 11, "No duplicated move")

        await table.answer(.white, .continuePlay)
        await table.answer(.black, .continuePlay)
        #expect(table.black.reply?.game.stake == 2, "Exactly one automatic double")
        #expect(table.black.position?.sideToMove == .black)
    }

    @Test(.enabled(if: fixture("real-automatic-answer-loss") != nil))
    func aLostFirstAnswerStaysPrivateAndIsRetriedOnce() async throws {
        let table = try RealTable("real-automatic-answer-loss")
        try await table.triggerDecision()
        table.whiteTransport.slipNextCommittedAction()
        await table.answer(.white, .stop)
        #expect(table.white.connection == .disconnected)
        #expect(table.white.pendingAutomatic?.yourAnswer == nil, "An unconfirmed answer is not shown")
        #expect(table.white.reply?.game.result == nil)
        #expect(table.whiteStore.pending?.kind == "answerAutomatic")
        let decision = try #require(table.whiteStore.pending?.decisionId)

        // The committed answer stays private to its own seat until both answer.
        await table.black.refresh()
        #expect(table.black.pendingAutomatic?.yourAnswer == nil)
        #expect(table.black.reply?.game.result == nil)
        #expect(table.black.automaticOutcome == nil)

        await table.white.refresh()
        #expect(table.white.pendingAutomatic?.yourAnswer == "stop")
        #expect(table.white.pendingAutomatic?.decisionId == decision)
        #expect(table.whiteStore.pending == nil)
        #expect(table.white.reply?.game.result == nil, "A first Stop does not finish the game")

        await table.answer(.black, .continuePlay)
        #expect(table.black.reply?.game.result?.winner == "black")
        #expect(table.black.reply?.game.result?.reason == "opponentStopped")
    }

    @Test(.enabled(if: fixture("real-automatic-resolution-loss") != nil))
    func aLostResolvingAnswerRecoversItsOutcomeOnce() async throws {
        let table = try RealTable("real-automatic-resolution-loss")
        try await table.triggerDecision()
        await table.answer(.white, .continuePlay)
        table.blackTransport.slipNextCommittedAction()
        await table.answer(.black, .stop)
        #expect(table.black.connection == .disconnected)
        #expect(table.black.reply?.game.result == nil, "A lost reply is not shown as a result")
        #expect(table.blackStore.pending?.kind == "answerAutomatic")

        await table.black.refresh()
        #expect(table.black.reply?.game.result?.reason == "opponentStopped")
        #expect(table.black.reply?.game.result?.awardHalfPoints.white == 2)
        #expect(table.black.automaticOutcome?.choices.black == "stop")
        #expect(table.blackStore.pending == nil)
        let resolved = table.black.reply?.game.revision

        await table.black.refresh()
        #expect(table.black.reply?.game.revision == resolved, "The retry awards nothing twice")
        await table.white.refresh()
        #expect(table.white.reply?.game.result?.reason == "opponentStopped")
        #expect(table.white.automaticOutcome?.choices.white == "continue")
    }

    @Test(.enabled(if: fixture("real-automatic-at32") != nil))
    func atThirtyTwoTheDecisionProposesSixtyFourAndOnlyBothContinuingRaisesTheStake() async throws {
        let table = try RealTable("real-automatic-at32")
        try await table.escalate(takes: 5)
        try await table.reachOpeningMilestoneAtCap()
        #expect(table.white.pendingAutomatic?.currentStake == 32)
        #expect(table.white.pendingAutomatic?.proposedStake == 64)
        #expect(table.white.reply?.game.stake == 32, "The stake is unchanged while the decision is pending")
        await table.answer(.black, .continuePlay)
        await table.answer(.white, .continuePlay)
        #expect(table.white.reply?.game.stake == 64)
        #expect(table.white.reply?.game.state == "playing")
        #expect(!table.white.canOfferDouble, "No offer at the cap")
    }

    @Test(.enabled(if: fixture("real-automatic-at64") != nil))
    func atSixtyFourAMilestonePositionPausesNothing() async throws {
        let table = try RealTable("real-automatic-at64")
        try await table.escalate(takes: 6)
        #expect(table.white.reply?.game.stake == 64)
        try await table.reachOpeningMilestoneAtCap()
        #expect(table.white.reply?.game.state == "playing")
        #expect(table.white.pendingAutomatic == nil)
        #expect(table.black.reply?.game.state == "playing")
        #expect(table.black.pendingAutomatic == nil)
    }

    @Test(.enabled(if: fixture("real-automatic-restart") != nil))
    func aCommittedAnswerSurvivesAServiceRestart() async throws {
        let table = try RealTable("real-automatic-restart")
        try await table.triggerDecision()
        table.whiteTransport.slipNextCommittedAction(after: .seconds(25))
        await table.answer(.white, .stop) // An external supervisor restarts the service while this reply is lost.
        #expect(table.white.connection == .disconnected)
        #expect(table.whiteStore.pending?.kind == "answerAutomatic")

        // The committed answer is durable: a reopened seat sees its own answer, and nothing of the opponent's,
        // once the restarted service answers at all.
        let reopened = table.reopenedWhite()
        var attempts = 0
        while attempts < 20 {
            attempts += 1
            await reopened.refresh()
            if reopened.connection == .current { break }
            try await Task.sleep(for: .seconds(1))
        }
        #expect(reopened.connection == .current, "The restarted service answered after \(attempts) attempts")
        #expect(reopened.pendingAutomatic?.yourAnswer == "stop")
        #expect(reopened.automaticOutcome == nil)

        // Retrying the exact saved request after the restart commits nothing twice.
        await table.white.refresh()
        #expect(table.white.connection == .current)
        #expect(table.white.pendingAutomatic?.yourAnswer == "stop")
        #expect(table.whiteStore.pending == nil)
        await table.black.refresh()
        #expect(table.black.pendingAutomatic?.yourAnswer == nil)
        #expect(table.black.canAnswerAutomatic)
        await table.answer(.black, .continuePlay)
        #expect(table.black.reply?.game.result?.reason == "opponentStopped")
        #expect(table.black.reply?.game.result?.winner == "black")
    }
}

nonisolated private func fixture(_ name: String) -> [String: String]? {
    guard let url = Bundle(for: RealAutomaticFixtureBundle.self).url(forResource: name, withExtension: "json"),
          let fixture = try? JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: String],
          fixture["endpoint"] != nil, fixture["id"] != nil, fixture["white"] != nil, fixture["black"] != nil
    else { return nil }
    return fixture
}

nonisolated private final class RealAutomaticFixtureBundle: NSObject {}

/// Both seats of one real game, played through the app's own model. Each seat has its own transport so one
/// seat's reply can be lost without touching the other's.
@MainActor private final class RealTable {
    let white: OnlineGame
    let black: OnlineGame
    let whiteTransport: RealServiceTransport
    let blackTransport: RealServiceTransport
    let whiteStore = RealTablePendingStore()
    let blackStore = RealTablePendingStore()
    let endpoint: URL
    let gameID: String
    let whiteCredential: String
    let blackCredential: String
    private var turn: PieceColor = .white

    init(_ name: String) throws {
        let fixture = try #require(fixture(name))
        let endpointText = try #require(fixture["endpoint"])
        endpoint = try #require(URL(string: endpointText))
        gameID = try #require(fixture["id"])
        whiteCredential = try #require(fixture["white"])
        blackCredential = try #require(fixture["black"])
        whiteTransport = RealServiceTransport()
        blackTransport = RealServiceTransport()
        white = OnlineGame(service: OnlineService(baseURL: endpoint, transport: whiteTransport),
                           gameID: gameID, credential: whiteCredential, pendingStore: whiteStore)
        black = OnlineGame(service: OnlineService(baseURL: endpoint, transport: blackTransport),
                           gameID: gameID, credential: blackCredential, pendingStore: blackStore)
    }

    func reopenedBlack() -> OnlineGame {
        OnlineGame(service: OnlineService(baseURL: endpoint, transport: RealServiceTransport()),
                   gameID: gameID, credential: blackCredential, pendingStore: RealTablePendingStore())
    }

    /// A second view of White's seat with a transport of its own, as a reopen after a service restart.
    func reopenedWhite() -> OnlineGame {
        OnlineGame(service: OnlineService(baseURL: endpoint, transport: RealServiceTransport()),
                   gameID: gameID, credential: whiteCredential, pendingStore: RealTablePendingStore())
    }

    func game(_ seat: PieceColor) -> OnlineGame { seat == .white ? white : black }

    func move(_ seat: PieceColor, _ from: String, _ to: String) async throws {
        let game = game(seat)
        await game.refresh()
        game.tap(try #require(Square(from)))
        await game.move(to: try #require(Square(to)))
        turn = seat.opponent
    }

    func move(_ seat: PieceColor, _ square: (String, String)) async throws {
        try await move(seat, square.0, square.1)
    }

    func offer(_ seat: PieceColor) async {
        let game = game(seat)
        await game.refresh()
        await game.offerDouble()
    }

    func take(_ seat: PieceColor) async {
        let game = game(seat)
        await game.refresh()
        await game.answerDouble(take: true)
    }

    func answer(_ seat: PieceColor, _ choice: OnlineAutomaticAnswer) async {
        await game(seat).answerAutomatic(choice)
    }

    /// The opening milestone is met by the last of these clearing moves, at whatever the stake then is.
    private let oneStake: [(PieceColor, (String, String))] = [
        (.white, ("e2", "e4")), (.black, ("g8", "f6")), (.white, ("g1", "f3")), (.black, ("b8", "c6")),
        (.white, ("d2", "d4")), (.black, ("a7", "a6")), (.white, ("b1", "c3")), (.black, ("b7", "b6")),
        (.white, ("f1", "e2")), (.black, ("a6", "a5"))
    ]
    private let triggeringMove: (PieceColor, (String, String)) = (.white, ("c1", "d2"))
    private let pawnMoves: [(PieceColor, (String, String))] = [
        (.white, ("e2", "e4")), (.black, ("e7", "e5")), (.white, ("d2", "d4")), (.black, ("d7", "d5")),
        (.white, ("c2", "c4")), (.black, ("c7", "c5"))
    ]
    private let clearingFromBlack: [(PieceColor, (String, String))] = [
        (.black, ("g8", "f6")), (.white, ("g1", "f3")), (.black, ("b8", "c6")), (.white, ("b1", "c3")),
        (.black, ("a7", "a6")), (.white, ("f1", "e2")), (.black, ("b7", "b6")), (.white, ("c1", "d2"))
    ]
    private let clearingFromWhite: [(PieceColor, (String, String))] = [
        (.white, ("g1", "f3")), (.black, ("g8", "f6")), (.white, ("b1", "c3")), (.black, ("b8", "c6")),
        (.white, ("f1", "e2")), (.black, ("a7", "a6")), (.white, ("c1", "d2"))
    ]

    /// Play up to the move before the one that meets the opening milestone at a stake of one.
    func nearlyTriggerDecision() async throws {
        try await play(oneStake)
    }

    func triggerDecision() async throws {
        try await nearlyTriggerDecision()
        try await play([triggeringMove])
        await white.refresh()
        await black.refresh()
        #expect(white.reply?.game.state == "awaitingAutomatic")
        #expect(black.reply?.game.state == "awaitingAutomatic")
    }

    /// Voluntary doubles up to the named stake, each answered with a take and followed by a pawn move.
    func escalate(takes: Int) async throws {
        await white.refresh()
        turn = .white
        for index in 0..<takes {
            await offer(turn)
            #expect(game(turn).reply?.game.state == "awaitingDouble", "Offer \(index + 1) is pending")
            await take(turn.opponent)
            #expect(game(turn.opponent).reply?.game.state == "playing", "The take is confirmed to the responder")
            if index < pawnMoves.count {
                let (seat, square) = pawnMoves[index]
                #expect(seat == turn, "The pawn move that hands the turn back belongs to \(turn)")
                try await move(seat, square)
            }
        }
    }

    /// A milestone position at the cap: the same clearing moves, which pause for nothing at 64.
    func reachOpeningMilestoneAtCap() async throws {
        let list = turn == .black ? clearingFromBlack : clearingFromWhite
        #expect(list.first?.0 == turn, "The clearing moves start with the side to move, \(turn)")
        try await play(list)
        await white.refresh()
        await black.refresh()
    }

    private func play(_ moves: [(PieceColor, (String, String))]) async throws {
        for (seat, square) in moves { try await move(seat, square) }
    }
}

private final class RealTablePendingStore: OnlinePendingStore {
    private(set) var pending: OnlineAction?
    private(set) var saved: [OnlineAction] = []
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws { pending = action; saved.append(action) }
    func clear() throws { pending = nil }
}

/// The app's own HTTPS transport, except that one committed action's reply can be lost after the service has
/// acted (`docs/testing.md`, "With a service"): the request is sent, the service commits, and the reply never
/// reaches the app.
private final class RealServiceTransport: OnlineTransport {
    private let wrapped = URLSessionOnlineTransport()
    private var slipsLeft = 0
    private var delay: Duration = .zero
    private(set) var sentBodies: [Data] = []

    func slipNextCommittedAction(after delay: Duration = .zero) {
        slipsLeft = 1
        sentBodies.removeAll()
        self.delay = delay
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if request.httpMethod == "POST" { sentBodies.append(request.httpBody ?? Data()) }
        let (data, response) = try await wrapped.send(request)
        if slipsLeft > 0, request.httpMethod == "POST", response.statusCode == 200 {
            slipsLeft = 0
            if delay > .zero { try? await Task.sleep(for: delay) }
            throw URLError(.networkConnectionLost)
        }
        return (data, response)
    }
}
