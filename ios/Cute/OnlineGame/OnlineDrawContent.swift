import Foundation

/// How an online draw offer reads on the board: the one place its messages and its answers are composed. The rules,
/// which say when each shows, are `OnlineGame.drawMessage`'s and `OnlineGame.answerRow`'s, so a redesign of these
/// screens changes only this file.
enum OnlineDrawContent {
    /// The band above for a draw message (online-game#C52, C55): the headline, and the caption's lines under it, each
    /// line's parts shown with a dot between. `turn` is the turn's own headline, `check` is Check while the side to
    /// move is in check, and `others` are the turn's other captions, such as a take's.
    static func band(_ message: OnlineGame.DrawMessage, turn: String, check: String?,
                     others: [[String]]) -> (headline: String, captions: [[String]]) {
        let check = [check].compactMap { $0 }
        return switch message {
        case let .toAnswer(offerer): (OnlineBoardText.drawOffered(offerer: offerer), [[turn] + check])
        case .offered: (turn, [check + [OnlineBoardText.youOfferedDraw]] + others)
        case .declined: (turn, [check + [OnlineBoardText.drawDeclined]] + others)
        }
    }

    /// The answer row's two answers, in order, for the recipient of an offer at this stake.
    static func answers(stake: Int) -> (accept: AnswerContent, decline: AnswerContent) {
        (accept: AnswerContent(label: OnlineBoardText.acceptDrawAction,
                               consequence: BoardText.drawEach(stake: stake, spoken: false),
                               spokenConsequence: BoardText.drawEach(stake: stake, spoken: true)),
         decline: AnswerContent(label: OnlineBoardText.declineDrawAction, consequence: OnlineBoardText.playOn))
    }
}
