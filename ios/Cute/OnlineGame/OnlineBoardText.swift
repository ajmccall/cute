import Foundation

/// The online board's interface text (docs/schema/online-game.md, Interface text): whose turn, a pending
/// voluntary double, the automatic decision and its resolution, and the final result. Stakes, sides, halves and
/// awards are formatted as the pass-and-play board formats them.
enum OnlineBoardText {
    static func matchScore(_ match: OnlineMatch, seat: PieceColor, spoken: Bool) -> String {
        let yours = BoardText.total(match[seat], spoken: spoken)
        let opponent = BoardText.total(match[seat.opponent], spoken: spoken)
        let target = match.target
        if spoken {
            let targetPoints = BoardText.points(target)
            return String(localized: "You: \(yours). Opponent: \(opponent). First to \(targetPoints).")
        }
        return String(localized: "You \(yours) · Opponent \(opponent) · First to \(target)")
    }

    static func matchResult(_ result: OnlineMatch.Result, seat: PieceColor) -> String {
        switch result {
        case .targetReached(let winner):
            guard let winner else { return String(localized: "Match drawn") }
            return winner == seat ? String(localized: "You won the match") : String(localized: "You lost the match")
        case .concession(let winner):
            return winner == seat ? String(localized: "You won by concession") : String(localized: "You conceded the match")
        }
    }

    static func readiness(for player: String, isReady: Bool) -> String {
        if isReady { return String(localized: "\(player) ready") }
        return String(localized: "\(player) not ready")
    }

    static func confirmResignation(stake: Int) -> String {
        let points = BoardText.points(stake)
        return String(localized: "Your opponent earns \(points).")
    }

    static var automaticTitle: String { String(localized: "Automatic double") }

    /// The decision's question. The stake has not increased yet, so the current one is shown beside it.
    static func automaticQuestion(proposed: Int) -> String {
        let points = BoardText.points(proposed)
        return String(localized: "Continue for \(points)?")
    }

    static func choiceName(_ answer: OnlineAutomaticAnswer) -> String {
        switch answer {
        case .continuePlay: String(localized: "Continue")
        case .stop: String(localized: "Stop")
        }
    }

    static func ownChoice(_ answer: OnlineAutomaticAnswer) -> String {
        let choice = choiceName(answer)
        return String(localized: "You chose \(choice).")
    }

    /// Shown after this seat's answer is confirmed, and never naming the other seat's choice.
    static var automaticWaiting: String { String(localized: "Waiting for your opponent to answer.") }

    /// Both choices, which become public once both answers commit.
    static func automaticChoices(white: OnlineAutomaticAnswer, black: OnlineAutomaticAnswer) -> String {
        let whiteChoice = choiceName(white)
        let blackChoice = choiceName(black)
        return String(localized: "White chose \(whiteChoice). Black chose \(blackChoice).")
    }

    /// The schema's consequences as three sentences, so each wraps on its own at the largest text size. Joined
    /// with spaces they are the same explanation pass-and-play shows (`BoardText.automaticEffects`).
    static func automaticBothContinueEffect(proposed: Int) -> String {
        let points = BoardText.points(proposed)
        return String(localized: "If both continue, play for \(points).")
    }

    static func automaticOneContinuesEffect(stake: Int) -> String {
        let current = BoardText.points(stake)
        return String(localized: "If only one continues, they win \(current).")
    }

    static func automaticBothStopEffect(stake: Int, spoken: Bool) -> String {
        let half = BoardText.halfOf(stake, spoken: spoken)
        return String(localized: "If both stop, it’s a draw and each earns \(half).")
    }

    static func automaticContinued(stake: Int) -> String {
        let points = BoardText.points(stake)
        return String(localized: "Play continues for \(points).")
    }

    /// The waiting Seat's captured name and colour.
    static func waitingIdentity(side: PieceColor, name: String) -> String {
        let side = BoardText.side(side)
        return String(localized: "You are \(side) · \(name)")
    }

    /// A paired Player's captured name and current colour, above the board.
    static func playerIdentity(name: String, side: PieceColor) -> String {
        let side = BoardText.side(side)
        return String(localized: "\(name) is \(side)")
    }

    // MARK: - Draw offer and private queue

    static var offerDrawAction: String { String(localized: "Offer draw") }
    static var acceptDrawAction: String { String(localized: "Accept draw") }
    static var declineDrawAction: String { String(localized: "Decline draw") }

    /// Who offered the draw, shown to both seats while it waits for an answer.
    static func drawOffered(offerer: PieceColor) -> String {
        let side = BoardText.side(offerer)
        return String(localized: "\(side) offered a draw.")
    }

    static var drawWaiting: String { String(localized: "Waiting for your opponent to answer the draw offer.") }

    /// The offerer's own turn after the recipient declined with no queued move.
    static var drawDeclined: String { String(localized: "Draw declined.") }

    /// A late queue request rejected after the recipient declined while the offerer can still move.
    static var queueMoveTooLate: String { String(localized: "Draw declined. Your move wasn’t played.") }

    static var queueMoveAction: String { String(localized: "Queue move") }
    static var queueConfirmationTitle: String { String(localized: "Queue this move?") }
    static var queueConfirmationEffect: String {
        String(localized: "It will play if your opponent declines the draw. You can’t change it after queuing.")
    }

    /// A move by its from/to squares and, when a pawn promotes, the chosen piece.
    static func moveDescription(_ move: Move) -> String {
        let from = move.from.coordinate
        let to = move.to.coordinate
        if let promotion = move.promotion {
            let piece = promotionName(promotion)
            return String(localized: "\(from) to \(to), promote to \(piece)")
        }
        return String(localized: "\(from) to \(to)")
    }

    /// The confirmation identifies the selected move before the schema's consequences.
    static func queueConfirmationMessage(_ move: Move) -> String {
        "\(moveDescription(move))\n\(queueConfirmationEffect)"
    }

    /// The offerer's confirmed private queued move, never shown to the recipient.
    static func queuedMove(_ move: Move) -> String {
        let description = moveDescription(move)
        return String(localized: "Move queued: \(description).")
    }

    private static func promotionName(_ kind: PieceKind) -> String {
        switch kind {
        case .queen: String(localized: "queen")
        case .rook: String(localized: "rook")
        case .bishop: String(localized: "bishop")
        case .knight: String(localized: "knight")
        default: String(localized: "queen")
        }
    }

    /// What VoiceOver announces when the draw offer or declined state changes: the offer with the recipient's
    /// award or the offerer's waiting status, or the declined notice. A finished result is announced by
    /// `statusAnnouncement`.
    static func drawOfferAnnouncement(_ reply: OnlineGameReply?) -> String? {
        guard let reply else { return nil }
        let game = reply.game
        if game.state == .awaitingDraw, let draw = game.pendingDraw {
            var lines = [drawOffered(offerer: draw.offerer)]
            if draw.responder == reply.seat {
                lines.append(BoardText.award(.split(game.stake), spoken: true))
            } else {
                lines.append(drawWaiting)
            }
            return lines.joined(separator: "\n")
        }
        if game.state == .playing, game.result == nil, game.position?.sideToMove == game.seat,
           !game.offerDrawAvailable {
            return drawDeclined
        }
        return nil
    }

    /// The board's status and award as VoiceOver announces them whenever they change or first appear, including
    /// when a declined queued move finishes the game or resolves into an automatic double.
    static func statusAnnouncement(_ reply: OnlineGameReply?) -> String? {
        guard let reply, let status = reply.status else { return nil }
        return BoardText.announcement(status, award: reply.game.award, online: true)
    }

    /// The offerer's own confirmed queue, announced when it commits.
    static func queuedMoveAnnouncement(_ reply: OnlineGameReply?) -> String? {
        guard let reply, reply.game.state == .awaitingDraw,
              reply.game.pendingDraw?.offerer == reply.seat, let queued = reply.game.queuedMove else { return nil }
        return queuedMove(queued)
    }
}
