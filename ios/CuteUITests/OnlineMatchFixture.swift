import XCTest

/// Extends a game-ending test position with the corresponding committed match state.
func setBetweenGames(_ game: inout [String: Any], award: [String: Int]) throws {
    var match = try XCTUnwrap(game["match"] as? [String: Any])
    game["state"] = "betweenGames"
    match["scoreHalfPoints"] = award
    match["ready"] = ["white": false, "black": false]
    game["match"] = match
}

/// Extends a game-ending test position with the match it ended: the winner, or both on a draw, reaching the target;
/// or, by concession, the winner with the score as it was.
func setMatchOver(_ game: inout [String: Any], winner: String?, concession: Bool = false) throws {
    var match = try XCTUnwrap(game["match"] as? [String: Any])
    game["state"] = "matchOver"
    if !concession {
        match["scoreHalfPoints"] = ["white": winner == "black" ? 0 : 30, "black": winner == "white" ? 0 : 30]
    }
    match["ready"] = NSNull()
    match["result"] = ["reason": concession ? "concession" : "targetReached", "winner": winner ?? NSNull()] as [String: Any]
    game["match"] = match
}

/// A game-ending test position between games, as `setBetweenGames` makes it.
func betweenGames(_ game: [String: Any], award: [String: Int]) throws -> [String: Any] {
    var game = game
    try setBetweenGames(&game, award: award)
    return game
}

/// A game-ending test position at match over, as `setMatchOver` makes it.
func matchOver(_ game: [String: Any], winner: String?, concession: Bool = false) throws -> [String: Any] {
    var game = game
    try setMatchOver(&game, winner: winner, concession: concession)
    return game
}
