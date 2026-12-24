import Foundation

/// A strip's name as shown, and as screen readers read it.
nonisolated struct StripName: Equatable, Sendable {
    let text: String
    /// The opponent's name without their colour, shown where both don't fit on one line (online-game#C32).
    var alone: String?
    let spoken: String
}

/// What the online game screen shows, derived from this phone's confirmed game and its connection: the band above,
/// the strips' names and tags, the cube, the two rows of the band below, and the board's marks and summary
/// (docs/schema/online-game.md, Screens and surfaces). Your seat is always at the bottom.
extension OnlineGame {
    /// The band below's answer row, under the actions row: what comes to you, or the next step (online-game#C36).
    enum AnswerRow: Hashable {
        /// Nothing comes to you now.
        case none
        /// Take and Decline, for the responder to a double.
        case doubleAnswers(take: AnswerContent, decline: AnswerContent)
        /// Continue and Stop, for a seat that hasn't answered an automatic double.
        case automaticAnswers(continue: AnswerContent, stop: AnswerContent)
        /// Accept draw and Decline draw, for the recipient of a draw offer.
        case drawAnswers(accept: AnswerContent, decline: AnswerContent)
        /// Cancel, keeping the pawn on its square.
        case cancelPromotion(Square)
        /// Retry, while the latest game can't be confirmed.
        case retry
        /// Between games: Next game while this Player isn't ready yet, and Leave match (online-game#C44, C47).
        case betweenGames(nextGame: Bool)
        /// Play again and Home, once the match is over (online-game#C48).
        case nextSteps
    }

    /// The game actions, in the actions row: Offer draw and Resign, each live only when this seat may use it now, and
    /// otherwise paused in place (online-game#C36). More is always live.
    struct GameActions: Equatable {
        let offerDraw: Bool
        let resign: Bool
    }

    /// Offer draw's label, which says that your own offer is open while it is (online-game#C36).
    var offerDrawLabel: String { OnlineDrawContent.offerLabel(drawMessage) }

    /// The game or the match has ended. The final board has no game actions, only the move arrows, until the next game
    /// starts (online-game#C36).
    var isOver: Bool { reply?.game.state == .betweenGames || reply?.game.state == .matchOver }

    var actions: GameActions {
        GameActions(offerDraw: canOfferDraw && promotionChoices.isEmpty, resign: canResign)
    }

    /// What's happening, in the band above the board: the connection's status over the last confirmed board, a
    /// promotion, or the game's own status from this phone's point of view, with a rejected action's notice.
    var bandAbove: BandAboveContent {
        guard let reply, reply.game.position != nil else {
            return BandAboveContent(headline: "", spoken: "")
        }
        switch connection {
        case .disconnected:
            return Band(eyebrow: OnlineBoardText.lastConfirmed, headline: OnlineBoardText.disconnected, reason: offlineClockLine).content
        case .checking:
            // A cached board is never presented as current while it is checked (online-game#C8).
            return Band(eyebrow: OnlineBoardText.lastConfirmed, headline: OnlineBoardText.checking).content
        case .unconfirmed:
            return Band(headline: OnlineBoardText.checkingAction).content
        case .current, .unavailable:
            break
        }
        if promotionTarget != nil {
            return Band(headline: BoardText.promotionHeadline, reason: OnlineDrawContent.promotionLine(drawMessage)).content
        }
        let band = stateBand(reply)
        return (actionRejected ? notingRejection(over: band, state: reply.game.state) : band).content
    }

    /// What a running Clock does while this phone is offline (online-game#C67): yours goes on, and at 0:00, either
    /// Player's, the result waits for the service.
    private var offlineClockLine: String? {
        if clocks.isAtZero { return OnlineBoardText.resultWhenReconnected }
        return clocks.running != nil && clocks.running == reply?.seat ? OnlineBoardText.yourClockStillRunning : nil
    }

    /// "Action not applied." is the headline over a turn, with only your own draw message still under it. Over what
    /// comes to you or a result it is a line of its own under that headline, and the rest stays (online-game#C38, C52).
    private func notingRejection(over band: Band, state: OnlineSnapshot.State) -> Band {
        var band = band
        switch drawMessage {
        case .offered, .declined:
            band.headline = OnlineBoardText.rejectedAction
        case nil where state == .playing:
            band = Band(headline: OnlineBoardText.rejectedAction)
        case .toAnswer, nil:
            band.captions.insert([OnlineBoardText.rejectedAction], at: 0)
        }
        return band
    }

    /// The confirmed game's status, as Resume shows it beside your colour: the board's own headline from this phone's
    /// point of view, whatever the connection, or Waiting for an opponent. While your Clock runs it says so instead,
    /// also with a draw offer open, until this phone's count reaches 0:00 (online-game#C67).
    var resumeStatus: String? {
        guard let reply else { return nil }
        if reply.game.state == .waiting { return OnlineBoardText.waitingForAnOpponent }
        guard reply.game.position != nil else { return nil }
        return clocks.running == reply.seat && !clocks.isAtZero ? OnlineBoardText.yourMoveClockRunning : stateBand(reply).headline
    }

    /// The band above's lines, read in order.
    fileprivate struct Band {
        var eyebrow: String?
        var signal = false
        var headline: String
        /// The headline as screen readers read it, halves in words.
        var spokenHeadline: String?
        /// The caption's lines, each line's parts shown with a dot between and read as sentences.
        var captions: [[String]] = []
        var reason: String?
        var note: (shown: String, spoken: [String])?

        var content: BandAboveContent {
            let spoken = [eyebrow, spokenHeadline ?? headline].compactMap { $0 } + captions.joined() + [reason].compactMap { $0 }
                + (note?.spoken ?? [])
            return BandAboveContent(eyebrow: eyebrow, signal: signal, headline: headline,
                                    caption: captions.isEmpty ? nil
                                        : captions.map { $0.joined(separator: " · ") }.joined(separator: "\n"),
                                    reason: reason, note: note?.shown, spoken: BoardText.sentences(spoken))
        }
    }

    /// The band for the confirmed game's state, from this phone's point of view.
    private func stateBand(_ reply: OnlineGameReply) -> Band {
        let game = reply.game
        let seat = reply.seat
        if game.state == .matchOver, let matchResult = game.match.result {
            return matchOverBand(matchResult, seat: seat)
        }
        if let result = game.result, let award = game.award {
            var band = finishedBand(result, award: award, seat: seat)
            if game.state == .betweenGames, game.match.readiness?[seat] == true {
                // Once your Next game is confirmed, only the headline changes: you wait for the other Player, still
                // under Game over and over the result's reason line and both Players' readiness (online-game#C44).
                band.headline = OnlineBoardText.waitingForOpponent
                band.spokenHeadline = nil
            }
            band.note = readinessNote
            return band
        }
        if game.state == .awaitingAutomatic, let decision = game.pendingAutomatic {
            // The reason line stays once you have answered (online-game#C21): only the choices go.
            let reason = BoardText.automaticOnlyOne(stake: decision.currentStake)
            guard let answer = decision.yourAnswer else {
                return Band(eyebrow: OnlineBoardText.automaticPrivate, signal: true,
                            headline: BoardText.automaticTitle, reason: reason)
            }
            return Band(eyebrow: OnlineBoardText.automaticPrivate, signal: true,
                        headline: OnlineBoardText.waitingFor(seat.opponent),
                        captions: [[OnlineBoardText.ownChoice(answer)]], reason: reason)
        }
        if game.state == .awaitingDouble, let offer = game.pendingDouble {
            if offer.offerer == seat {
                return Band(headline: OnlineBoardText.waitingFor(offer.responder),
                            captions: [[OnlineBoardText.youDoubled(to: game.stake * 2)]])
            }
            return Band(headline: BoardText.doubles(offerer: offer.offerer, to: game.stake * 2))
        }
        return playingBand(game)
    }

    /// The band while play goes on: the draw message, if there is one, and otherwise whose turn it is, with Check and
    /// a take or both continuing as captions under it. One message shows at a time (online-game#C10, C24).
    private func playingBand(_ game: OnlineSnapshot) -> Band {
        let turn = Self.turn(in: game)
        if let drawMessage {
            let message = OnlineDrawContent.band(drawMessage, turn: turn.headline, check: turn.check)
            return Band(headline: message.headline, captions: [message.caption], reason: message.line)
        }
        let tookCaption = took.map { OnlineBoardText.took($0.taker, stake: $0.stake, seat: game.seat) }
        let bothContinued = game.automaticOutcome?.outcome == .bothContinued ? OnlineBoardText.automaticBothContinued : nil
        var captions = [turn.check, tookCaption, bothContinued].compactMap { $0 }
        // White moves first, so no Clock runs on Black's turn only until Black's own first move (online-game#C65).
        if captions.isEmpty, game.seat == .black, game.position?.sideToMove == .black, clocks.running == nil {
            captions = [OnlineBoardText.clocksStart]
        }
        return Band(headline: turn.headline, captions: captions.map { [$0] })
    }

    /// Whose turn it is, as this phone says it, and Check while the side to move is in check.
    private static func turn(in game: OnlineSnapshot) -> (headline: String, check: String?) {
        let sideToMove = game.position?.sideToMove ?? game.seat
        return (sideToMove == game.seat ? OnlineBoardText.yourMove : BoardText.toMove(sideToMove),
                game.inCheck == true ? BoardText.check : nil)
    }

    /// Both Players' readiness between games by captured name, the opponent first, as the strips are top to bottom:
    /// shown as one caption, "Grace not ready · Ada ready", and read as one sentence, "Grace not ready, Ada ready.".
    private var readinessNote: (shown: String, spoken: [String])? {
        guard let game = reply?.game, game.state == .betweenGames, let readiness = game.match.readiness else { return nil }
        return Self.readiness(names: game.names, seat: game.seat) { readiness[$0] }
    }

    private static func readiness(names: OnlineSnapshot.CapturedNames, seat: PieceColor,
                                  isReady: (PieceColor) -> Bool) -> (shown: String, spoken: [String]) {
        let players = [seat.opponent, seat].map { side in
            OnlineBoardText.readiness(for: names.name(for: side) ?? BoardText.side(side), isReady: isReady(side))
        }
        return (players.joined(separator: " · "), [String(localized: "\(players[0]), \(players[1])")])
    }

    /// The tallest bands above this match's board ever shows, laid out but never shown so the board never moves
    /// (local-game#C30 via online-game#C40): the connection's last confirmed position over its two-line headline; an
    /// answered automatic double with its reason line; a result with its reason and both Players' readiness, by this
    /// match's captured names, with a rejected action's notice too, and waiting for your opponent over it; a
    /// conceded match; a turn in check with its other captions; and a draw offer in check, your own, and your
    /// opponent's with a rejected action's notice too.
    var reservedBands: [BandAboveContent] {
        let names = reply?.game.names ?? OnlineSnapshot.CapturedNames(white: nil, black: nil)
        let seat = reply?.seat ?? .white
        let readiness = Self.readiness(names: names, seat: seat) { _ in false }
        let turn = BoardText.toMove(.white)
        let yourOffer = OnlineDrawContent.band(.offered(responder: .white, moved: true), turn: turn, check: BoardText.check)
        let theirOffer = OnlineDrawContent.band(.toAnswer(offerer: .white, yourTurn: true), turn: turn, check: BoardText.check)
        return [
            Band(eyebrow: OnlineBoardText.lastConfirmed, headline: OnlineBoardText.disconnected,
                 reason: OnlineBoardText.resultWhenReconnected),
            Band(eyebrow: OnlineBoardText.automaticPrivate, signal: true, headline: OnlineBoardText.waitingFor(.white),
                 captions: [[OnlineBoardText.ownChoice(.continuePlay)]], reason: BoardText.automaticOnlyOne(stake: 32)),
            Band(eyebrow: BoardText.gameOver, headline: BoardText.wins(.white, stake: 32),
                 reason: OnlineBoardText.reason(.win(.white, .automaticDouble), seat: .black), note: readiness),
            Band(eyebrow: BoardText.gameOver, headline: OnlineBoardText.waitingForOpponent,
                 reason: OnlineBoardText.reason(.win(.white, .automaticDouble), seat: .black), note: readiness),
            Band(eyebrow: BoardText.gameOver, headline: BoardText.wins(.white, stake: 32),
                 captions: [[OnlineBoardText.rejectedAction]],
                 reason: OnlineBoardText.reason(.win(.white, .automaticDouble), seat: .black), note: readiness),
            Band(headline: OnlineBoardText.matchResult(.concession(winner: .white), seat: .black)),
            Band(headline: turn, captions: [[BoardText.check], [BoardText.took(.white, stake: 64)],
                                            [OnlineBoardText.automaticBothContinued]]),
            Band(headline: yourOffer.headline, captions: [yourOffer.caption], reason: yourOffer.line),
            Band(headline: theirOffer.headline, captions: [[OnlineBoardText.rejectedAction], theirOffer.caption],
                 reason: theirOffer.line),
        ].map(\.content)
    }

    /// Game over, the points from this phone's point of view, and how it ended.
    private func finishedBand(_ result: GameResult, award: PointAward, seat: PieceColor) -> Band {
        let reason = OnlineBoardText.reason(result, seat: seat)
        switch award {
        case let .win(winner, stake):
            let headline = winner == seat ? OnlineBoardText.youWin(stake) : BoardText.wins(winner, stake: stake)
            return Band(eyebrow: BoardText.gameOver, headline: headline, reason: reason)
        case let .split(stake):
            return Band(eyebrow: BoardText.gameOver, headline: BoardText.drawEach(stake: stake, spoken: false),
                        spokenHeadline: BoardText.drawEach(stake: stake, spoken: true), reason: reason)
        }
    }

    /// The match's result from this phone's point of view (online-game#C48): after a finished game, Game over, the
    /// match result and the game's reason line; by concession, the concession alone, with no game award.
    private func matchOverBand(_ matchResult: OnlineMatch.Result, seat: PieceColor) -> Band {
        let headline = OnlineBoardText.matchResult(matchResult, seat: seat)
        if case .concession = matchResult { return Band(headline: headline) }
        guard let result = reply?.game.result else { return Band(headline: headline) }
        return Band(eyebrow: BoardText.gameOver, headline: headline, reason: OnlineBoardText.reason(result, seat: seat))
    }

    /// The answer row: Retry while the game can't be confirmed, Cancel while a promotion is chosen, then what the
    /// game asks this seat, or the next steps once it has ended.
    var answerRow: AnswerRow {
        guard let reply, reply.game.position != nil else { return .none }
        let game = reply.game
        if connection == .disconnected { return .retry }
        if promotionTarget != nil, let selection { return .cancelPromotion(selection) }
        if game.state == .matchOver { return .nextSteps }
        if game.state == .betweenGames { return .betweenGames(nextGame: game.match.readiness?[reply.seat] == false) }
        if game.state == .awaitingDouble, let offer = game.pendingDouble, offer.responder == reply.seat {
            return .doubleAnswers(
                take: AnswerContent(label: String(localized: "Take"), consequence: BoardText.takeConsequence(stake: game.stake)),
                decline: AnswerContent(label: String(localized: "Decline"),
                                       consequence: OnlineBoardText.declineConsequence(
                                           stake: game.stake, endsMatch: Self.endsMatch(game, winner: offer.offerer))))
        }
        if case .toAnswer = drawMessage {
            let answers = OnlineDrawContent.answers(stake: game.stake)
            return .drawAnswers(accept: answers.accept, decline: answers.decline)
        }
        if let decision = game.pendingAutomatic, decision.yourAnswer == nil {
            let stake = decision.currentStake
            return .automaticAnswers(
                continue: AnswerContent(label: OnlineBoardText.choiceName(.continuePlay),
                                        consequence: BoardText.automaticContinueConsequence(stake: stake)),
                stop: AnswerContent(label: OnlineBoardText.choiceName(.stop),
                                    consequence: BoardText.automaticStopConsequence(stake: stake, spoken: false),
                                    spokenConsequence: BoardText.automaticStopConsequence(stake: stake, spoken: true)))
        }
        return .none
    }

    /// Resign's confirmation over the board (online-game#C46): the consequence says "and the match" when the stake
    /// would take the opponent to the match's target.
    func resignQuestion(_ snapshot: OnlineSnapshot) -> ConfirmationContent {
        .resignation(by: snapshot.seat, stake: snapshot.stake, winnerTotal: snapshot.match[snapshot.seat.opponent],
                     target: Points(snapshot.match.target))
    }

    /// Leave match's confirmation over the board (online-game#C47).
    var leaveMatchQuestion: ConfirmationContent {
        ConfirmationContent(eyebrow: OnlineBoardText.leaveMatch, question: OnlineBoardText.confirmLeaveMatchQuestion,
                            consequence: OnlineBoardText.confirmLeaveMatchConsequence, action: OnlineBoardText.leaveMatch)
    }

    /// Whether the current stake, awarded to this side, would take them to the match's target.
    private static func endsMatch(_ snapshot: OnlineSnapshot, winner: PieceColor) -> Bool {
        Points.awardEndsMatch(total: snapshot.match[winner], stake: snapshot.stake, target: Points(snapshot.match.target))
    }

    /// What is announced once when a doubling question comes to this seat, with its choices; nil while none waits. It
    /// takes focus to the question, as play waits for it. A draw offer doesn't: see `offerAnnouncement`.
    var prompt: String? {
        let answers: [AnswerContent]
        switch answerRow {
        case let .doubleAnswers(take, decline): answers = [take, decline]
        case let .automaticAnswers(continuing, stop): answers = [continuing, stop]
        default: return nil
        }
        return BoardText.prompt(band: bandAbove.spoken, answers: answers.map { ($0.label, $0.spokenConsequence) })
    }

    /// What is announced while the band above shows an open draw offer, without moving focus from the board
    /// (online-game#C58): a new offer in full once, with its choices for its recipient, and after that only the turn
    /// and any check, as they change under the offer, each after a rejected action's notice. Nil while the band shows
    /// anything else.
    func offerAnnouncement(alreadyAnnounced: String?) -> (offerId: String, text: String)? {
        guard connection == .current, promotionTarget == nil, let game = reply?.game, let offer = game.pendingDraw
        else { return nil }
        let turn = Self.turn(in: game)
        let text = if offer.offerId == alreadyAnnounced {
            BoardText.sentences([turn.headline, turn.check].compactMap { $0 })
        } else if offer.responder == game.seat {
            OnlineDrawContent.announcement(offerer: offer.offerer, turn: turn.headline, check: turn.check, stake: game.stake)
        } else {
            playingBand(game).content.spoken
        }
        return (offer.offerId, actionRejected ? "\(OnlineBoardText.rejectedAction) \(text)" : text)
    }

    /// "1 minute left on your clock.", and the game it is for, once your own running Clock goes from above 1:00 to 1:00
    /// or below on the open board (online-game#C71). The time isn't announced as it changes.
    var lowTimeAnnouncement: (gameID: String, text: String)? {
        clocks.oneMinuteLeftIn.map { ($0, OnlineBoardText.oneMinuteLeft) }
    }

    /// The board shows as locked, and accepts no moves, while either kind of doubling decision waits. A draw offer
    /// leaves it live (online-game#C72).
    var isBoardLocked: Bool {
        reply?.game.state == .awaitingDouble || reply?.game.state == .awaitingAutomatic
    }

    /// The board's one summary for screen readers, your seat at the bottom. It ends with the last move of the position
    /// shown (online-game#C83).
    var boardSummary: String {
        guard let reply, let shown else { return "" }
        let summary = BoardText.boardSummary(shown.position, sideAtBottom: reply.seat, headline: bandAbove.headline)
        guard let lastMove = shown.lastMove else { return summary }
        return "\(summary) \(OnlineBoardText.lastMove(lastMove))"
    }

    /// What a step says to screen readers: the last move of the position it reached, then "Latest position." there, or
    /// "Opening position." at the start (online-game#C83).
    var stepAnnouncement: String? {
        guard let shown else { return nil }
        guard let lastMove = shown.lastMove else { return OnlineBoardText.openingPosition }
        let move = OnlineBoardText.moveShown(lastMove)
        return isLookingBack ? move : "\(move) \(OnlineBoardText.latestPosition)"
    }

    /// The Clock on a side's strip: its time, and the mark that says whose turn it is while the game is under way
    /// (online-game#C39, C64).
    func clock(on side: PieceColor) -> ClockContent? {
        guard let game = reply?.game, let position = game.position, let seconds = clocks.secondsLeft[side] else { return nil }
        let underWay = [.playing, .awaitingDouble, .awaitingAutomatic].contains(game.state)
        let look: ClockContent.Look = if underWay, position.sideToMove == side {
            clocks.running == side && !clocks.isAtZero ? .filled : .outlined
        } else {
            .plain
        }
        return ClockContent(time: OnlineBoardText.clock(seconds: seconds), look: look,
                            label: OnlineBoardText.clockSpoken(on: side, seat: game.seat, seconds: seconds))
    }

    /// The tag on a side's strip: Not confirmed on yours while an action you sent is unconfirmed, offline too
    /// (online-game#C38). The Clocks say whose turn it is.
    func tag(on side: PieceColor) -> String? {
        (hasUnresolvedAction || unconfirmedMove != nil) && side == reply?.seat ? OnlineBoardText.notConfirmedTag : nil
    }

    /// Your strip is You, read "You, {side}"; the opponent's carries their captured name and colour. Each is read with
    /// that Player's match total and its units (online-game#C42): "You, Black, 9 points".
    func stripName(_ side: PieceColor) -> StripName {
        guard let reply else { return StripName(text: BoardText.side(side), spoken: BoardText.side(side)) }
        let total = BoardText.total(reply.game.match[side], spoken: true)
        if side == reply.seat {
            let you = OnlineBoardText.youSpoken(side: side)
            return StripName(text: OnlineBoardText.you, spoken: String(localized: "\(you), \(total)"))
        }
        guard let name = reply.game.names.name(for: side) else {
            let colour = BoardText.side(side)
            return StripName(text: colour, spoken: String(localized: "\(colour), \(total)"))
        }
        let identity = OnlineBoardText.opponentIdentity(name: name, side: side)
        return StripName(text: identity, alone: name, spoken: String(localized: "\(identity), \(total)"))
    }

    /// The match total of the Player on this side, after the name on their strip, without units: "9", "4½", "½".
    func stripScore(_ side: PieceColor) -> String? {
        reply.map { BoardText.ledgerValue($0.game.match[side]) }
    }

    /// The board's title, which names the match's target: "Match to 15".
    var title: String {
        OnlineBoardText.matchTitle(target: reply?.game.match.target ?? OnlineTarget.initial.rawValue)
    }

    /// The title as screen readers announce it, with point units: "Match to 15 points".
    var titleSpoken: String {
        OnlineBoardText.matchTitleSpoken(target: reply?.game.match.target ?? OnlineTarget.initial.rawValue)
    }

    /// The cube on this phone, from the committed cube (online-game#C35): before the first take free on your own strip,
    /// after a take on the taker's, in the centre at the next stake while an offer waits, and at the final stake once
    /// the game has ended, on the winner's strip after a win. Live only while this seat may double on its turn or is
    /// answering an offer, and never while the connection isn't current.
    var cube: CubeDisplay? {
        guard let reply, reply.game.position != nil else { return nil }
        let game = reply.game
        let owner = game.nextDoubler ?? reply.seat
        if let result = game.result {
            let winner: PieceColor? = if case let .win(winner, _) = result { winner } else { nil }
            return CubeDisplay(stake: game.stake, place: .strip(winner ?? owner), state: .held,
                               label: OnlineBoardText.cubeFinal(stake: game.stake, winner: winner, seat: reply.seat))
        }
        if game.state == .awaitingDouble, let offer = game.pendingDouble {
            let next = game.stake * 2
            return CubeDisplay(stake: next, place: .centre, state: .offered,
                               label: BoardText.cube(stake: next, place: .centre, free: false, automatic: false),
                               control: canAnswerDouble ? .answer(responder: offer.responder, offerer: offer.offerer) : .none)
        }
        let automatic = game.state == .awaitingAutomatic
        let state: CubeDisplay.State = automatic ? .automatic : (canOfferDouble ? .live : .held)
        return CubeDisplay(stake: game.stake, place: .strip(owner), state: state,
                           label: OnlineBoardText.cube(stake: game.stake, owner: owner, seat: reply.seat,
                                                       free: game.nextDoubler == nil, automatic: automatic),
                           control: canOfferDouble ? .double : .none)
    }

    /// What the board shows: a position and its marks. Only the board and its summary read it. Everything else on the
    /// screen, and what the player may do, goes by the latest position.
    struct ShownBoard: Equatable {
        let position: Position
        /// The last confirmed move that led to it; nil at the opening position (online-game#C77).
        let lastMove: PlayedMove?
        /// The square of a king in check.
        var checkedKing: Square?
        /// Where a move that isn't confirmed goes (online-game#C38).
        var notConfirmed: Square?
    }

    /// A move as the board marks it and screen readers say it: by the piece that moved, so a promoting pawn is a pawn.
    struct PlayedMove: Equatable {
        let piece: Piece
        let from: Square
        let to: Square

        /// The move that has just led to this position.
        init?(_ move: Move, leadingTo position: Position) {
            guard let arrived = position[move.to] else { return nil }
            piece = Piece(color: arrived.color, kind: move.promotion == nil ? arrived.kind : .pawn)
            from = move.from
            to = move.to
        }
    }

    /// The earlier position the player is looking back at, or the latest one, with a move being confirmed already on
    /// its new square and no check mark until the service confirms it (online-game#C38). Until then the last move stays
    /// the last confirmed one (online-game#C77).
    var shown: ShownBoard? {
        guard let game = reply?.game, let latest = game.position else { return nil }
        if let lookingBack {
            let position = lookingBack.position
            let last = game.moveHistory.prefix(lookingBack.moves).last
            return ShownBoard(position: position, lastMove: last.flatMap { PlayedMove($0, leadingTo: position) },
                              checkedKing: position.isInCheck(position.sideToMove) ? Self.kingToMove(in: position) : nil)
        }
        let lastMove = game.moveHistory.last.flatMap { PlayedMove($0, leadingTo: latest) }
        // The service has already played a saved move that is no longer legal, so there is nothing to add.
        if connection == .unconfirmed, let move = unconfirmedMove, game.legalMoves.contains(move) {
            return ShownBoard(position: latest.applying(move), lastMove: lastMove, notConfirmed: move.to)
        }
        return ShownBoard(position: latest, lastMove: lastMove, checkedKing: Self.checkedKing(in: game),
                          notConfirmed: unconfirmedMove?.to)
    }

    /// The king's square marked In check: the side to move's while the service says it is in check, and a mated
    /// king's on the result.
    private static func checkedKing(in game: OnlineSnapshot) -> Square? {
        guard let position = game.position else { return nil }
        switch game.result {
        case nil:
            guard game.inCheck == true else { return nil }
        case .win(_, .checkmate)?:
            break
        default:
            return nil
        }
        return kingToMove(in: position)
    }

    private static func kingToMove(in position: Position) -> Square? {
        position.pieces.first { $0.value == Piece(color: position.sideToMove, kind: .king) }?.key
    }
}
