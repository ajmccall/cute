import CoreGraphics
import Foundation
import Testing
@testable import Cute

/// The cube as the doubling control in Pass-and-play (docs/schema/local-game.md, The cube as the control): what it
/// lets each player do, as the game screen derives it, and how a gesture on it is read.
@MainActor
@Suite struct CubeControlTests {
    static let afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -"

    private func open(_ fen: String = Position.opening.fen, stake: Int = 1, nextDoubler: PieceColor? = nil,
                      pending: Bool = false, in storage: TemporaryStorage) throws -> LocalGame {
        var saved = SavedGame(position: try #require(Position(fen: fen)), result: nil)
        saved.cube = SavedGame.Cube(stake: stake, nextDoubler: nextDoubler, doublePending: pending)
        try storage.store.save(saved)
        let game = LocalGame(store: storage.store)
        game.open()
        return game
    }

    // MARK: C6, C26, C27

    @Test func aFreeCubeOnTheSideToMovesStripDoublesAndSaysHow() throws {
        let storage = try TemporaryStorage()
        let game = try open(in: storage)

        let cube = try #require(game.cube)
        #expect(cube.place == .strip(.white))
        #expect(cube.state == .live)
        #expect(cube.control == .double)
        #expect(cube.actions == [.double])
        #expect(cube.activation == .double)
        #expect(cube.label == "Doubling cube at 1, free.")
        #expect(cube.hint == "Double-tap, or drag it onto the board, to double to 2.")
    }

    @Test func theOfferedCubeTakesOrDeclinesForTheResponder() throws {
        let storage = try TemporaryStorage()
        let game = try open(Self.afterE4, stake: 4, nextDoubler: .black, in: storage)
        game.offerDouble()

        let cube = try #require(game.cube)
        #expect(cube.place == .centre)
        #expect(cube.state == .offered)
        #expect(cube.control == .answer(responder: .white, offerer: .black))
        #expect(cube.actions == [.take, .decline])
        #expect(cube.activation == .take)
        #expect(cube.label == "Doubling cube at 8, in the middle of the board, offered.")
        #expect(cube.hint == "Double-tap the cube, or drag it to your strip, to take. Drag it back to Black to decline.")
    }

    @Test(arguments: [
        // The taker's cube on the other side's turn.
        ("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -", 2, PieceColor.white),
        // At the top stake nobody may double, even its holder on their turn.
        ("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq -", 64, .black),
    ])
    func aHeldCubeDoesNothing(fen: String, stake: Int, holder: PieceColor) throws {
        let storage = try TemporaryStorage()
        let game = try open(fen, stake: stake, nextDoubler: holder, in: storage)

        let cube = try #require(game.cube)
        #expect(cube.state == .held)
        #expect(cube.control == .none)
        #expect(cube.actions.isEmpty)
        #expect(cube.activation == nil)
        #expect(cube.hint == nil)
    }

    @Test func choosingAPromotionIsPartOfAMoveSoTheCubeIsHeldUntilItEnds() throws {
        let storage = try TemporaryStorage()
        let game = try open("3r3k/4P3/8/8/8/8/8/K7 w - -", in: storage)
        game.tap(Square("e7")!)
        game.tap(Square("e8")!)

        #expect(game.cube?.state == .held)
        #expect(game.cube?.control == CubeDisplay.Control.none)
        game.cancelPromotion()
        #expect(game.cube?.control == .double)
    }

    @Test func untilAFailedOfferIsSavedTheCubeOnlyWaitsForRetry() throws {
        let storage = try TemporaryStorage()
        let game = try open(in: storage)
        try FileManager.default.setAttributes([.posixPermissions: 0o555], ofItemAtPath: storage.folder.path)
        #expect(!game.offerDouble())

        #expect(game.cube?.place == .strip(.white))
        #expect(game.cube?.state == .held)
        #expect(game.cube?.control == CubeDisplay.Control.none)
    }

    // MARK: C26

    @Test func theGameActionsHaveNoOfferDoubleButton() throws {
        let storage = try TemporaryStorage()
        let game = try open(in: storage)

        #expect(game.bandBelow == .actions)
    }

    // MARK: C26, reading a gesture

    @Test func twoTapsDoubleTapWhenTheSecondEndsWithin360MillisecondsOfTheFirst() {
        // Each tap by when it lifted, in seconds; whether it completes a double-tap.
        func read(_ taps: [TimeInterval]) -> [Bool] {
            var touches = CubeTouches()
            let start = Date(timeIntervalSinceReferenceDate: 0)
            return taps.map { touches.tapEnded(at: start + $0) }
        }
        // A third tap starts a new pair.
        #expect(read([0.1, 0.46, 0.6]) == [false, true, false])
        // Too slow a second tap can still be the first of a pair.
        #expect(read([0.1, 0.47, 0.6]) == [false, false, true])
    }

    @Test func aDoubleTapDoublesALiveCubeAndTakesAnOfferedOne() {
        #expect(CubeDisplay.Control.double.doubleTap == .double)
        #expect(CubeDisplay.Control.answer(responder: .white, offerer: .black).doubleTap == .take)
        #expect(CubeDisplay.Control.none.doubleTap == nil)
    }

    /// The reference phone's board and strips: Black's strip above the board, White's below.
    private let targets = CubeTargets(board: CGRect(x: 0, y: 100, width: 390, height: 390),
                                      strips: [.black: CGRect(x: 0, y: 48, width: 390, height: 48),
                                               .white: CGRect(x: 0, y: 494, width: 390, height: 48)])

    @Test(arguments: [
        (CGPoint(x: 195, y: 295), CubeAction?.some(.double)),
        (CGPoint(x: 1, y: 489), .double),
        // Let go on the strip it came from, or anywhere else off the board.
        (CGPoint(x: 360, y: 518), nil),
        (CGPoint(x: 195, y: 700), nil),
    ])
    func aLiveCubeDoublesWhenLetGoOverTheBoard(point: CGPoint, action: CubeAction?) {
        #expect(CubeDisplay.Control.double.drop(at: point, on: targets) == action)
    }

    @Test(arguments: [
        // On the responder's strip, or within 24 points of its edge.
        (CGPoint(x: 195, y: 518), CubeAction?.some(.take)),
        (CGPoint(x: 195, y: 542 + 24), .take),
        (CGPoint(x: 390 + 24, y: 500), .take),
        (CGPoint(x: 195, y: 542 + 25), nil),
        // On the offerer's strip, or within 24 points of its edge.
        (CGPoint(x: 360, y: 70), .decline),
        (CGPoint(x: 195, y: 48 - 24), .decline),
        (CGPoint(x: 195, y: 48 - 25), nil),
        // Back over the middle of the board.
        (CGPoint(x: 195, y: 295), nil),
    ])
    func anOfferedCubeTakesOnTheRespondersStripAndDeclinesOnTheOfferers(point: CGPoint, action: CubeAction?) {
        let control = CubeDisplay.Control.answer(responder: .white, offerer: .black)
        #expect(control.drop(at: point, on: targets) == action)
    }

    @Test func aCubeThatIsNotLiveDoesNothingWhereverItIsLetGo() {
        #expect(CubeDisplay.Control.none.drop(at: CGPoint(x: 195, y: 295), on: targets) == nil)
        #expect(CubeDisplay.Control.none.drop(at: CGPoint(x: 195, y: 518), on: targets) == nil)
    }

    /// When the screen first stacks (local-game#C35), the arrangement round the board it replaces reports its places
    /// last as it goes; they mustn't stand for the stacked screen's.
    @Test func eachArrangementOfTheScreenKeepsItsOwnPlacesToLetGo() {
        let arena = CubeArena()
        arena.place(.strip(.white), at: CGRect(x: 0, y: 114, width: 375, height: 48), stacked: true)
        arena.place(.strip(.white), at: CGRect(x: 0, y: 0, width: 375, height: 48), stacked: false)
        arena.place(.board, at: CGRect(x: 0, y: 166, width: 375, height: 375), stacked: true)

        let offered = CubeDisplay.Control.answer(responder: .black, offerer: .white)
        #expect(offered.drop(at: CGPoint(x: 78, y: 138), on: arena.targets(stacked: true)) == .decline)
        #expect(offered.drop(at: CGPoint(x: 78, y: 138), on: arena.targets(stacked: false)) == nil)
        #expect(arena.targets(stacked: false).board.isNull)
    }

    // MARK: C27

    @Test(arguments: [(CubeAction.double, "Offer double"), (.take, "Take"), (.decline, "Decline")])
    func eachScreenReaderActionIsNamedAsTheSchemaSays(action: CubeAction, name: String) {
        #expect(action.name == name)
    }
}
