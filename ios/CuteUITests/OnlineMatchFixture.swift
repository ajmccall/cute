import XCTest

/// Extends a game-ending test position with the corresponding committed match state.
func setBetweenGames(_ game: inout [String: Any], award: [String: Int]) throws {
    var match = try XCTUnwrap(game["match"] as? [String: Any])
    game["state"] = "betweenGames"
    match["scoreHalfPoints"] = award
    match["ready"] = ["white": false, "black": false]
    game["match"] = match
}
