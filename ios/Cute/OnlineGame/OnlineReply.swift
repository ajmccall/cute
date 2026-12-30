import Foundation

// The one place a reply from the online game service becomes the app's Game concepts: colour, `Position`, result
// reason, award, `Captures`, legal moves and stake. It is the only check of what a reply says. A reply holding a
// value it can't translate, such as an unknown state, reason, piece kind or colour, is invalid: decoding it throws
// `OnlineServiceError.invalidResponse`, and nothing guesses a fallback.

/// A game as the service confirmed it. The server is authoritative: snapshots and legal moves are never computed
/// by this client.
struct OnlineSnapshot: Equatable {
    enum State { case waiting, playing, awaitingDouble, awaitingAutomatic, betweenGames, matchOver }

    struct DoubleOffer: Equatable {
        let offerer: PieceColor
        let responder: PieceColor
    }

    /// An answer names the offer it answers, so it can't affect a later one.
    struct DrawOffer: Equatable {
        let offerId: String
        let offerer: PieceColor
        let responder: PieceColor
    }

    /// The live automatic decision, as this seat sees it: only its own committed answer, never the other seat's.
    struct AutomaticDecision: Equatable {
        let decisionId: String
        let currentStake: Int
        let proposedStake: Int
        let yourAnswer: OnlineAutomaticAnswer?
    }

    /// The most recent resolved decision, kept on return and replaced by the next one.
    struct AutomaticOutcome: Equatable {
        struct Choices: Equatable {
            let white: OnlineAutomaticAnswer
            let black: OnlineAutomaticAnswer
        }

        /// What resolving both choices did to the game.
        enum Outcome: Equatable {
            case bothContinued, whiteContinued, blackContinued, bothStopped
        }

        let proposedStake: Int
        let choices: Choices
        let outcome: Outcome
    }

    /// The time each Seat had left when the reply was made, and the Seat whose Clock runs, if any. Which Clock runs
    /// changes only with the revision; the times are newer in every reply.
    struct Clocks: Equatable {
        let white: Duration
        let black: Duration
        let running: PieceColor?

        subscript(color: PieceColor) -> Duration { color == .white ? white : black }
    }

    /// The names captured on each occupied Seat when it was taken. An open Seat is nil.
    struct CapturedNames: Equatable {
        let white: String?
        let black: String?

        func name(for color: PieceColor) -> String? {
            color == .white ? white : black
        }

        func opponentName(of color: PieceColor) -> String? {
            name(for: color.opponent)
        }
    }

    /// The highest stake. Once a game is played for it, neither player can offer a double.
    static let maximumStake = 64

    let id: String
    let match: OnlineMatch
    let revision: Int
    /// The requesting Player's Seat.
    let seat: PieceColor
    let state: State
    /// Nil only while the game is waiting for an opponent.
    let position: Position?
    let inCheck: Bool?
    let captures: Captures
    let stake: Int
    let nextDoubler: PieceColor?
    let pendingDouble: DoubleOffer?
    /// The open draw offer, the same for both seats. Play goes on while it is open, so the state is `playing`.
    let pendingDraw: DrawOffer?
    /// Whether this seat may offer a draw now: only on its turn in play, with no offer open, before offering once this
    /// turn. It says nothing about whether an offer was declined.
    let offerDrawAvailable: Bool
    /// Whether this seat's own latest draw offer was declined, however it was, until the seat next moves or offers. It
    /// stays through a double and a take.
    let drawDeclined: Bool
    let clocks: Clocks
    /// How the game ended, once it has. It comes with `award`.
    let result: GameResult?
    let award: PointAward?
    let legalMoves: [Move]
    /// Every confirmed move of this game, oldest first, ending at `position`. It only grows until the next game starts.
    let moveHistory: [Move]
    let pendingAutomatic: AutomaticDecision?
    let automaticOutcome: AutomaticOutcome?
    let names: CapturedNames

    var isAtMaximumStake: Bool { stake >= Self.maximumStake }
}

/// Match totals and readiness use the colours in this snapshot, not a Player's original seat.
struct OnlineMatch: Equatable {
    struct Readiness: Decodable, Equatable {
        let white: Bool
        let black: Bool

        subscript(color: PieceColor) -> Bool { color == .white ? white : black }
    }

    enum Result: Equatable {
        case targetReached(winner: PieceColor?)
        case concession(winner: PieceColor)
    }

    let id: String
    let target: Int
    let white: Points
    let black: Points
    let readiness: Readiness?
    let result: Result?

    subscript(color: PieceColor) -> Points { color == .white ? white : black }
}

struct OnlineGameReply {
    let seat: PieceColor
    let game: OnlineSnapshot
}

/// The reply to `POST /v1/sessions`.
struct OnlineSessionReply: Decodable {
    struct Player: Decodable {
        let name: String?
    }

    let playerToken: String
    let player: Player
    let suggestedName: String?
    let game: OnlineSnapshot?

    private enum CodingKeys: CodingKey { case playerToken, player, suggestedName, game }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        playerToken = try container.decode(String.self, forKey: .playerToken)
        guard !playerToken.isEmpty else { throw OnlineServiceError.invalidResponse }
        player = try container.decode(Player.self, forKey: .player)
        suggestedName = try container.decodeIfPresent(String.self, forKey: .suggestedName)
        game = try container.decodeIfPresent(OnlineSnapshot.self, forKey: .game)
    }
}

/// The reply to `PUT /v1/me/name`.
struct OnlineNameReply: Decodable {
    struct Player: Decodable {
        let name: String
    }

    let player: Player
    let game: OnlineSnapshot?

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        player = try container.decode(Player.self, forKey: .player)
        guard !player.name.isEmpty else { throw OnlineServiceError.invalidResponse }
        game = try container.decodeIfPresent(OnlineSnapshot.self, forKey: .game)
    }

    private enum CodingKeys: CodingKey { case player, game }
}

/// The reply to `GET /v1/me/game`. `game` is nil only for confirmed absence.
struct OnlineGameLookup: Decodable {
    let game: OnlineSnapshot?
}

struct OnlineActionReply {
    let seat: PieceColor
    let acceptedRevision: Int
    let game: OnlineSnapshot
}

struct OnlineCancellationReply {
    let outcome: String
    let seat: PieceColor?
    let game: OnlineSnapshot?
}

extension OnlineSnapshot: Decodable {
    init(from decoder: any Decoder) throws {
        let wire = try WireGame(from: decoder)
        guard !wire.id.isEmpty, wire.revision >= 0 else { throw OnlineServiceError.invalidResponse }
        id = wire.id
        revision = wire.revision
        seat = try Translate.color(wire.seat)
        state = try Translate.state(wire.state)
        match = try Translate.match(wire.match, state: state)
        if let fen = wire.fen {
            guard let parsed = Position(fen: fen) else { throw OnlineServiceError.invalidResponse }
            position = parsed
        } else {
            guard state == .waiting else { throw OnlineServiceError.invalidResponse }
            position = nil
        }
        inCheck = wire.inCheck
        captures = Captures(white: try wire.captures.white.map(Translate.capturedKind),
                            black: try wire.captures.black.map(Translate.capturedKind))
        stake = wire.stake
        nextDoubler = try wire.nextDoubler.map(Translate.color)
        pendingDouble = try wire.pendingDouble.map {
            DoubleOffer(offerer: try Translate.color($0.offerer), responder: try Translate.color($0.responder))
        }
        pendingDraw = try wire.pendingDraw.map {
            DrawOffer(offerId: $0.offerId, offerer: try Translate.color($0.offerer), responder: try Translate.color($0.responder))
        }
        if let pendingDraw {
            guard state == .playing, !pendingDraw.offerId.isEmpty else { throw OnlineServiceError.invalidResponse }
        }
        offerDrawAvailable = wire.offerDrawAvailable
        drawDeclined = wire.drawDeclined
        clocks = try Translate.clocks(wire.clocks)
        if let wireResult = wire.result {
            let ending = try Translate.result(winner: wireResult.winner, reason: wireResult.reason)
            result = ending
            award = try Translate.award(for: ending, white: wireResult.awardHalfPoints.white,
                                        black: wireResult.awardHalfPoints.black)
        } else {
            result = nil
            award = nil
        }
        legalMoves = try wire.legalMoves.map(Translate.move)
        moveHistory = try wire.moveHistory.map(Translate.move)
        pendingAutomatic = try wire.pendingAutomatic.map {
            AutomaticDecision(decisionId: $0.decisionId, currentStake: $0.currentStake,
                              proposedStake: $0.proposedStake,
                              yourAnswer: try $0.yourAnswer.map(Translate.answer))
        }
        automaticOutcome = try wire.automaticOutcome.map {
            AutomaticOutcome(proposedStake: $0.proposedStake,
                             choices: .init(white: try Translate.answer($0.choices.white),
                                            black: try Translate.answer($0.choices.black)),
                             outcome: try Translate.outcome($0.outcome))
        }
        names = CapturedNames(white: wire.names.white, black: wire.names.black)
    }
}

extension OnlineGameReply: Decodable {
    private enum CodingKeys: CodingKey { case seat, game }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        seat = try Translate.color(container.decode(String.self, forKey: .seat))
        game = try container.decode(OnlineSnapshot.self, forKey: .game)
        guard seat == game.seat else { throw OnlineServiceError.invalidResponse }
    }
}

extension OnlineActionReply: Decodable {
    private enum CodingKeys: CodingKey { case seat, acceptedRevision, game }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        seat = try Translate.color(container.decode(String.self, forKey: .seat))
        acceptedRevision = try container.decode(Int.self, forKey: .acceptedRevision)
        game = try container.decode(OnlineSnapshot.self, forKey: .game)
        guard seat == game.seat else { throw OnlineServiceError.invalidResponse }
    }
}

extension OnlineCancellationReply: Decodable {
    private enum CodingKeys: CodingKey { case outcome, seat, game }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        outcome = try container.decode(String.self, forKey: .outcome)
        seat = try container.decodeIfPresent(String.self, forKey: .seat).map(Translate.color)
        game = try container.decodeIfPresent(OnlineSnapshot.self, forKey: .game)
    }
}

/// Each value of a reply as the service writes it.
private enum Translate {
    static func color(_ name: String) throws -> PieceColor {
        switch name {
        case "white": .white
        case "black": .black
        default: throw OnlineServiceError.invalidResponse
        }
    }

    /// The one choice an automatic decision gives each seat, as an answer or as a recorded choice.
    static func answer(_ name: String) throws -> OnlineAutomaticAnswer {
        switch name {
        case "continue": .continuePlay
        case "stop": .stop
        default: throw OnlineServiceError.invalidResponse
        }
    }

    /// What resolving both choices did to the game.
    static func outcome(_ name: String) throws -> OnlineSnapshot.AutomaticOutcome.Outcome {
        switch name {
        case "bothContinued": .bothContinued
        case "whiteContinued": .whiteContinued
        case "blackContinued": .blackContinued
        case "bothStopped": .bothStopped
        default: throw OnlineServiceError.invalidResponse
        }
    }

    static func state(_ name: String) throws -> OnlineSnapshot.State {
        switch name {
        case "waiting": .waiting
        case "playing": .playing
        case "awaitingDouble": .awaitingDouble
        case "awaitingAutomatic": .awaitingAutomatic
        case "betweenGames": .betweenGames
        case "matchOver": .matchOver
        default: throw OnlineServiceError.invalidResponse
        }
    }

    static func clocks(_ wire: WireGame.Clocks) throws -> OnlineSnapshot.Clocks {
        guard wire.remainingMs.white >= 0, wire.remainingMs.black >= 0 else { throw OnlineServiceError.invalidResponse }
        return OnlineSnapshot.Clocks(white: .milliseconds(wire.remainingMs.white),
                                     black: .milliseconds(wire.remainingMs.black), running: try wire.running.map(color))
    }

    static func match(_ wire: WireGame.Match, state: OnlineSnapshot.State) throws -> OnlineMatch {
        guard !wire.id.isEmpty, OnlineTarget(rawValue: wire.target) != nil, wire.scoreHalfPoints.white >= 0,
              wire.scoreHalfPoints.black >= 0, (wire.ready != nil) == (state == .betweenGames),
              (wire.result != nil) == (state == .matchOver) else { throw OnlineServiceError.invalidResponse }
        let result: OnlineMatch.Result?
        if let ending = wire.result {
            let winner = try ending.winner.map(color)
            switch ending.reason {
            case "targetReached": result = .targetReached(winner: winner)
            case "concession":
                guard let winner else { throw OnlineServiceError.invalidResponse }
                result = .concession(winner: winner)
            default: throw OnlineServiceError.invalidResponse
            }
        } else {
            result = nil
        }
        return OnlineMatch(id: wire.id, target: wire.target,
                           white: Points(halves: wire.scoreHalfPoints.white), black: Points(halves: wire.scoreHalfPoints.black),
                           readiness: wire.ready, result: result)
    }

    /// A win reason needs a winner, and a draw reason has none.
    static func result(winner: String?, reason: String) throws -> GameResult {
        guard let winner else {
            switch reason {
            case "stalemate": return .draw(.stalemate)
            case "insufficientMaterial": return .draw(.insufficientMaterial)
            case "bothStopped": return .draw(.automaticDouble)
            case "agreedDraw": return .draw(.agreement)
            default: throw OnlineServiceError.invalidResponse
            }
        }
        let color = try color(winner)
        switch reason {
        case "checkmate": return .win(color, .checkmate)
        case "resignation": return .win(color, .resignation)
        case "doubleDeclined": return .win(color, .doubleDeclined)
        case "opponentStopped": return .win(color, .automaticDouble)
        case "outOfTime": return .win(color, .outOfTime)
        default: throw OnlineServiceError.invalidResponse
        }
    }

    /// The winner's whole stake, or the same half of it to each player.
    static func award(for result: GameResult, white: Int, black: Int) throws -> PointAward {
        guard white >= 0, black >= 0 else { throw OnlineServiceError.invalidResponse }
        switch result {
        case .win(let winner, _):
            let halves = winner == .white ? white : black
            guard halves.isMultiple(of: 2) else { throw OnlineServiceError.invalidResponse }
            return .win(winner, halves / 2)
        case .draw:
            guard white == black else { throw OnlineServiceError.invalidResponse }
            return .split(white)
        }
    }

    static func capturedKind(_ name: String) throws -> PieceKind {
        switch name {
        case "pawn": .pawn
        case "knight": .knight
        case "bishop": .bishop
        case "rook": .rook
        case "queen": .queen
        default: throw OnlineServiceError.invalidResponse
        }
    }

    static func move(_ wire: WireGame.Move) throws -> Move {
        Move(from: try square(wire.from), to: try square(wire.to), promotion: try wire.promotion.map(promotion))
    }

    static func promotion(_ name: String) throws -> PieceKind {
        switch name {
        case "queen": .queen
        case "rook": .rook
        case "bishop": .bishop
        case "knight": .knight
        default: throw OnlineServiceError.invalidResponse
        }
    }

    static func square(_ coordinate: String) throws -> Square {
        guard let square = Square(coordinate) else { throw OnlineServiceError.invalidResponse }
        return square
    }
}

/// A game exactly as the service writes it.
private struct WireGame: Decodable {
    struct Move: Decodable {
        let from: String
        let to: String
        let promotion: String?
    }
    struct Captures: Decodable {
        let white: [String]
        let black: [String]
    }
    struct DoubleOffer: Decodable {
        let offerer: String
        let responder: String
    }
    struct DrawOffer: Decodable {
        let offerId: String
        let offerer: String
        let responder: String
    }
    struct Result: Decodable {
        struct Awards: Decodable {
            let white: Int
            let black: Int
        }
        let winner: String?
        let reason: String
        let awardHalfPoints: Awards
    }
    struct AutomaticDecision: Decodable {
        let decisionId: String
        let currentStake: Int
        let proposedStake: Int
        let yourAnswer: String?
    }
    struct AutomaticOutcome: Decodable {
        struct Choices: Decodable {
            let white: String
            let black: String
        }
        let decisionId: String
        let currentStake: Int
        let proposedStake: Int
        let choices: Choices
        let outcome: String
    }
    struct Clocks: Decodable {
        struct Remaining: Decodable {
            let white: Int
            let black: Int
        }
        let remainingMs: Remaining
        let running: String?
    }
    struct Names: Decodable {
        let white: String?
        let black: String?
    }
    struct Match: Decodable {
        struct Score: Decodable {
            let white: Int
            let black: Int
        }
        struct Result: Decodable {
            let winner: String?
            let reason: String
        }
        let id: String
        let target: Int
        let scoreHalfPoints: Score
        let ready: OnlineMatch.Readiness?
        let result: Result?
    }
    let id: String
    let match: Match
    let revision: Int
    let seat: String
    let state: String
    let fen: String?
    let inCheck: Bool?
    let captures: Captures
    let stake: Int
    let nextDoubler: String?
    let pendingDouble: DoubleOffer?
    let pendingDraw: DrawOffer?
    let offerDrawAvailable: Bool
    let drawDeclined: Bool
    let clocks: Clocks
    let result: Result?
    let legalMoves: [Move]
    let moveHistory: [Move]
    let pendingAutomatic: AutomaticDecision?
    let automaticOutcome: AutomaticOutcome?
    let names: Names
}
