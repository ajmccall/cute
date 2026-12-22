import Foundation

/// How an online draw offer reads on the board (design 3.5 to 3.15): the one place its messages, its answers and its
/// announcement are composed. The rules, which say when each shows, are `OnlineGame.drawMessage`'s and
/// `OnlineGame.answerRow`'s, so a redesign of these screens changes only this file.
enum OnlineDrawContent {
    /// The band above for a draw message (online-game#C52, C55): the headline, the caption's parts, shown with a dot
    /// between, and the line under it. `turn` is the turn's own headline, and `check` is Check while the side to move
    /// is in check.
    static func band(_ message: OnlineGame.DrawMessage, turn: String,
                     check: String?) -> (headline: String, caption: [String], line: String?) {
        let check = [check].compactMap { $0 }
        return switch message {
        case let .toAnswer(offerer, yourTurn):
            (OnlineBoardText.drawOffered(offerer: offerer), [turn] + check,
             yourTurn ? OnlineBoardText.drawOfferedHintYourTurn : OnlineBoardText.drawOfferedHintTheirTurn)
        case let .offered(responder, moved):
            (turn, check + [OnlineBoardText.youOfferedDraw],
             moved ? OnlineBoardText.youOfferedDrawHintMoved(responder: responder)
                : OnlineBoardText.youOfferedDrawHint(responder: responder))
        case let .declined(mayOfferAgain):
            (turn, check + [OnlineBoardText.drawDeclined], mayOfferAgain ? nil : OnlineBoardText.drawDeclinedHint)
        }
    }

    /// The line under the promotion headline while the opponent's offer is open.
    static func promotionLine(_ message: OnlineGame.DrawMessage?) -> String? {
        if case .toAnswer = message { OnlineBoardText.promotionDeclinesDraw } else { nil }
    }

    /// The offer action's label in the actions row: it says so while this seat's own offer is open (online-game#C36).
    static func offerLabel(_ message: OnlineGame.DrawMessage?) -> String {
        if case .offered = message { OnlineBoardText.drawOfferOpen } else { OnlineBoardText.offerDrawAction }
    }

    /// The answer row's two answers, in order, for the recipient of an offer at this stake.
    static func answers(stake: Int) -> (accept: AnswerContent, decline: AnswerContent) {
        (accept: AnswerContent(label: OnlineBoardText.acceptDrawAction,
                               consequence: BoardText.drawEach(stake: stake, spoken: false),
                               spokenConsequence: BoardText.drawEach(stake: stake, spoken: true)),
         decline: AnswerContent(label: OnlineBoardText.declineDrawAction, consequence: OnlineBoardText.playOn))
    }

    /// A new offer as it is announced to its recipient (online-game#C58): the offer, the turn and any check, both
    /// choices, and that playing on declines it too.
    static func announcement(offerer: PieceColor, turn: String, check: String?, stake: Int) -> String {
        let offer = [OnlineBoardText.drawOffered(offerer: offerer), turn, check].compactMap { $0 }
        let choices = BoardText.prompt(band: BoardText.sentences(offer), answers: [
            (OnlineBoardText.acceptDrawAction, OnlineBoardText.halfEach(stake: stake)),
            (OnlineBoardText.declineDrawAction, OnlineBoardText.playOn),
        ])
        return "\(choices) \(OnlineBoardText.playingOnDeclines)"
    }
}
