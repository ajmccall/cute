import XCTest

/// The online screens outside a game (design 12.2): Online play with its target choice and Play, the checking join,
/// the name screen and Waiting for an opponent; the names on the online board's strips (online-game#C32); and the
/// system Back over each, which names Online play (home#C12).
final class OnlineOutsideGameUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    // MARK: home#C12

    /// Every screen pushed over Online play shows the system Back named "Online play", which goes up one level.
    @MainActor func testBackBelowOnlinePlayNamesItAndGoesUpOneLevel() throws {
        let app = launch(["CUTE_UITEST_ONLINE_JOIN_STATUS": "503"])
        let entry = OutsideGame(app)
        XCTAssertTrue(entry.headline("Online play").waitForExistence(timeout: 10))
        XCTAssertEqual(entry.back.label, "Home")
        app.buttons["Play"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        try expectBackNamedOnlinePlay(app)
        attach("home-C12-join-back-named-Online-play")
        entry.back.tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        XCTAssertTrue(entry.headline("Online play").exists)
        app.buttons["Change name"].tap()
        XCTAssertTrue(entry.headline("Change name").waitForExistence(timeout: 10))
        try expectBackNamedOnlinePlay(app)
        entry.back.tap()
        XCTAssertTrue(app.buttons["Change name"].waitForExistence(timeout: 10))
        XCTAssertTrue(entry.headline("Online play").exists)

        let waiting = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-waiting")])])
        waiting.buttons["Resume online match"].tap()
        XCTAssertTrue(OutsideGame(waiting).headline("Waiting for an opponent").waitForExistence(timeout: 10))
        try expectBackNamedOnlinePlay(waiting)
        attach("home-C12-waiting-back-named-Online-play")
        OutsideGame(waiting).back.tap()
        XCTAssertTrue(waiting.buttons["Resume online match"].waitForExistence(timeout: 10))

        let board = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-playing")])])
        board.buttons["Resume online match"].tap()
        XCTAssertTrue(board.buttons["square-e2"].waitForExistence(timeout: 10))
        XCTAssertTrue(OutsideGame(board).back.wait(for: \.frame.height, toEqual: 44, timeout: 10), "the bar has settled")
        try expectBackNamedOnlinePlay(board)
        let title = board.navigationBars.staticTexts["matchTitle"], chip = board.descendants(matching: .any)["connectionChip"]
        XCTAssertEqual(title.label, "Match to 15 points", "the widest title")
        XCTAssertLessThan(OutsideGame(board).back.frame.maxX, title.frame.minX, "the title is clear of Back")
        XCTAssertLessThan(title.frame.maxX, chip.frame.minX, "and of the connection chip")
        attach("home-C12-board-back-named-Online-play")
        OutsideGame(board).back.tap()
        XCTAssertTrue(board.buttons["Resume online match"].waitForExistence(timeout: 10))
    }

    @MainActor private func expectBackNamedOnlinePlay(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) throws {
        let back = OutsideGame(app).back
        XCTAssertEqual(back.label, "Online play", "Back names the previous screen", file: file, line: line)
        XCTAssertGreaterThanOrEqual(back.frame.height, 44, file: file, line: line)
        XCTAssertGreaterThan(back.frame.width, back.frame.height * 1.5, "the name shows beside the chevron", file: file, line: line)
        try app.performAccessibilityAudit()
    }

    // MARK: Screens outside a game (design 12.2)

    /// Online play signed in with no game (1.3): one headline 8 below the bar at x 16, the target choice under it,
    /// then Change name and Sign out, and Play as the primary button at the bottom, 52 high and 40 above the edge.
    @MainActor func testTargetChoiceAndPlaySitAtTheBottomUnderOneHeadline() throws {
        let app = launch(["CUTE_UITEST_ONLINE_JOIN_STATUS": "503"])
        let screen = OutsideGame(app)
        let headline = screen.headline("Online play")
        XCTAssertTrue(headline.waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts.matching(NSPredicate(format: "label == %@", "Online play")).count, 1,
                       "one headline, not repeated as a bar title")
        XCTAssertEqual(headline.frame.minX, 16, accuracy: 1)
        XCTAssertEqual(headline.frame.minY, screen.bar.frame.maxY + 8, accuracy: 4)
        let choice = app.descendants(matching: .any)["targetChoice"]
        XCTAssertTrue(choice.waitForExistence(timeout: 10))
        XCTAssertEqual(choice.label, "First to")
        let options = [15, 7, 3, 1].map { app.buttons["target-\($0)"] }
        for (target, option) in zip([15, 7, 3, 1], options) {
            XCTAssertTrue(option.exists, "option \(target)")
            XCTAssertEqual(option.label, target == 1 ? "1 point" : "\(target) points")
            XCTAssertEqual(option.isSelected, target == 15, "15 is selected by default")
            XCTAssertEqual(option.frame.minX, 16, accuracy: 1)
            XCTAssertEqual(option.frame.maxX, screen.window.frame.maxX - 16, accuracy: 1)
            XCTAssertGreaterThanOrEqual(option.frame.height, 44)
        }
        XCTAssertEqual(options.map(\.frame.minY), options.map(\.frame.minY).sorted(), "in the schema's order")
        let play = app.buttons["Play"]
        XCTAssertEqual(play.frame.height, 52, accuracy: 1)
        XCTAssertEqual(play.frame.minX, 16, accuracy: 1)
        XCTAssertEqual(play.frame.maxX, screen.window.frame.maxX - 16, accuracy: 1)
        XCTAssertEqual(play.frame.maxY, screen.window.frame.maxY - 40, accuracy: 1)
        XCTAssertLessThan(headline.frame.maxY, choice.frame.minY)
        XCTAssertLessThan(choice.frame.maxY, app.buttons["Change name"].frame.minY)
        XCTAssertLessThan(app.buttons["Change name"].frame.maxY, play.frame.minY)
        XCTAssertLessThan(app.buttons["Sign out"].frame.maxY, play.frame.minY)
        try app.performAccessibilityAudit()
        attach("online-game-C59-online-play-target-choice")
    }

    /// Joining (1.5): the join pauses in place while it is checked, and a join with no answer (1.7) shows its
    /// message in the white notice with Retry as the primary button.
    @MainActor func testJoiningPausesJoinGameThenOffersRetry() throws {
        let app = launch(["CUTE_UITEST_ONLINE_JOIN_STATUS": "503", "CUTE_UITEST_HOLD_JOIN": "1"])
        app.buttons["Play"].tap()
        let screen = OutsideGame(app)
        XCTAssertTrue(screen.headline("Online play").waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Checking join…"].waitForExistence(timeout: 5))
        let paused = app.buttons["Play"]
        XCTAssertTrue(paused.exists)
        XCTAssertFalse(paused.isEnabled, "Play pauses in place while the join is checked")
        XCTAssertEqual(paused.frame.maxY, screen.window.frame.maxY - 40, accuracy: 1)
        attach("1.5-joining")
        try app.performAccessibilityAudit()
        let retry = app.buttons["Retry"]
        XCTAssertTrue(retry.waitForExistence(timeout: 20))
        XCTAssertTrue(screen.notice("Couldn’t confirm the latest game state.").exists)
        XCTAssertEqual(retry.frame.maxY, screen.window.frame.maxY - 40, accuracy: 1)
        XCTAssertEqual(retry.frame.height, 52, accuracy: 1)
        try app.performAccessibilityAudit()
        attach("1.7-join-not-confirmed")
    }

    /// Resume (1.4): a held seat shows your colour and the confirmed game's status, with Resume online match as the
    /// primary button.
    @MainActor func testResumeShowsYourSeatAboveResumeOnlineGame() throws {
        let app = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-playing")])])
        let screen = OutsideGame(app)
        let resume = app.buttons["Resume online match"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10))
        XCTAssertTrue(screen.headline("Online play").exists)
        let held = app.descendants(matching: .any)["resumeGame"]
        XCTAssertEqual(held.label, "Your move", "the confirmed game's status beside your colour")
        XCTAssertLessThan(screen.headline("Online play").frame.maxY, held.frame.minY)
        XCTAssertEqual(resume.frame.maxY, screen.window.frame.maxY - 40, accuracy: 1)
        XCTAssertLessThan(held.frame.maxY, resume.frame.minY)
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["targetChoice"].exists,
                       "Play is unavailable while the match is under way, so the target choice is hidden")
        try app.performAccessibilityAudit()
        attach("1.4-resume")
    }

    /// Waiting for an opponent (1.6, online-game#C32, C63): the confirmed target in the title, the headline, the
    /// explanation and Cancel waiting at the bottom, with no board, assigned colour, name or prospective opponent.
    @MainActor func testWaitingShowsConfirmedTargetAndExplanationWithoutColourOrBoard() throws {
        var waiting = try snapshot("lookup-waiting", seat: "black", names: ["white": nil, "black": "Grace"])
        var match = try XCTUnwrap(waiting["match"] as? [String: Any])
        match["target"] = 7
        waiting["match"] = match
        let app = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": waiting])])
        app.buttons["Resume online match"].tap()
        let screen = OutsideGame(app)
        let headline = screen.headline("Waiting for an opponent")
        XCTAssertTrue(headline.waitForExistence(timeout: 10))
        let title = app.navigationBars.staticTexts["matchTitle"]
        XCTAssertTrue(title.waitForExistence(timeout: 10), "the confirmed target is the title while waiting")
        XCTAssertEqual(title.label, "Match to 7 points")
        let explanation = app.staticTexts["waitingExplanation"]
        XCTAssertTrue(explanation.waitForExistence(timeout: 10))
        XCTAssertEqual(explanation.label, "We’ll keep looking for up to 24 hours, even if you leave.")
        XCTAssertLessThan(headline.frame.maxY, explanation.frame.minY)
        XCTAssertTrue(app.descendants(matching: .any)["connectionChip"].waitForExistence(timeout: 10),
                      "The connection chip is on Waiting for an opponent too")
        let cancel = app.buttons["Cancel waiting"]
        XCTAssertTrue(cancel.waitForExistence(timeout: 10))
        XCTAssertTrue(cancel.wait(for: \.isEnabled, toEqual: true, timeout: 10), "Cancel waiting is live once the game is current")
        XCTAssertEqual(cancel.frame.maxY, screen.window.frame.maxY - 40, accuracy: 1)
        XCTAssertEqual(cancel.frame.height, 52, accuracy: 1)
        XCTAssertFalse(app.staticTexts["waitingIdentity"].exists)
        XCTAssertFalse(app.staticTexts["Grace"].exists, "Waiting exposes no captured name or prospective opponent")
        XCTAssertFalse(app.staticTexts["You are White"].exists, "No assigned colour is announced before pairing")
        XCTAssertFalse(app.staticTexts["You are Black"].exists)
        XCTAssertFalse(app.buttons["square-e2"].exists, "the waiting screen is outside a game")
        XCTAssertFalse(app.staticTexts["strip-white"].exists)
        try app.performAccessibilityAudit()
        attach("online-game-C32-C63-waiting-confirmed-target")
    }

    /// online-game#C32, C63: the waiting explanation wraps and stays readable at the largest text, and the column
    /// scrolls to Cancel waiting.
    @MainActor func testWaitingExplanationWrapsAtTheLargestText() throws {
        let app = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-waiting")])], largestText: true)
        app.buttons["Resume online match"].tap()
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        let explanation = app.staticTexts["waitingExplanation"]
        XCTAssertTrue(explanation.waitForExistence(timeout: 10))
        XCTAssertEqual(explanation.label, "We’ll keep looking for up to 24 hours, even if you leave.")
        XCTAssertLessThanOrEqual(explanation.frame.maxX, OutsideGame(app).window.frame.maxX - 16 + 1)
        XCTAssertGreaterThan(explanation.frame.height, 120, "the explanation wraps over several lines at the largest text")
        attach("1.6-waiting-AX5-explanation")
        let cancel = app.buttons["Cancel waiting"]
        OutsideGame(app).scroll(to: cancel)
        XCTAssertLessThanOrEqual(cancel.frame.maxY, OutsideGame(app).window.frame.maxY, "the column scrolls to Cancel waiting")
        XCTAssertTrue(cancel.isHittable)
        try app.performAccessibilityAudit()
        attach("1.6-waiting-AX5-scrolled")
    }

    /// The name screen (best effort): its headline, the labelled field, the rules, Save name as the primary button
    /// and Sign out under it, at the bottom.
    @MainActor func testNameScreenHasHeadlineFieldRulesAndBottomButtons() throws {
        let app = launch(["CUTE_UITEST_ONLINE_GOOGLE": "success", "CUTE_UITEST_ONLINE_NAME_STATUS": "409"], signedIn: false)
        app.buttons["Sign in with Google"].tap()
        let screen = OutsideGame(app)
        let headline = screen.headline("Choose your name")
        XCTAssertTrue(headline.waitForExistence(timeout: 10))
        XCTAssertEqual(headline.frame.minX, 16, accuracy: 1)
        let field = app.textFields["Name"]
        XCTAssertEqual(field.value as? String, "Ada")
        let rules = app.staticTexts["Use 1–20 characters, including at least one letter or number. Spaces, hyphens, apostrophes and full stops are allowed."]
        XCTAssertLessThan(field.frame.maxY, rules.frame.minY)
        let save = app.buttons["Save name"], signOut = app.buttons["Sign out"]
        XCTAssertEqual(save.frame.height, 52, accuracy: 1)
        XCTAssertEqual(signOut.frame.height, 52, accuracy: 1)
        XCTAssertEqual(signOut.frame.minY - save.frame.maxY, 10, accuracy: 1)
        XCTAssertEqual(signOut.frame.maxY, screen.window.frame.maxY - 40, accuracy: 1)
        try app.performAccessibilityAudit()
        attach("best-effort-name-choose")
        field.tap(); field.typeText("2")
        XCTAssertEqual(field.value as? String, "Ada2")
        screen.tapClearOfKeyboard(save)
        XCTAssertTrue(app.staticTexts["That name is taken."].waitForExistence(timeout: 10))
        XCTAssertEqual(field.value as? String, "Ada2")
        try app.performAccessibilityAudit()
        attach("best-effort-name-taken")
    }

    /// The signed-out entry (best effort): one headline and Sign in with Google as the primary button.
    @MainActor func testSignedOutEntryOffersSignInWithGoogleAtTheBottom() throws {
        let app = launch(["CUTE_UITEST_ONLINE_GOOGLE": "fail"], signedIn: false)
        let screen = OutsideGame(app)
        let signIn = app.buttons["Sign in with Google"]
        XCTAssertTrue(signIn.waitForExistence(timeout: 10))
        XCTAssertTrue(screen.headline("Online play").exists)
        XCTAssertEqual(signIn.frame.maxY, screen.window.frame.maxY - 40, accuracy: 1)
        XCTAssertEqual(signIn.frame.height, 52, accuracy: 1)
        try app.performAccessibilityAudit()
        attach("best-effort-signed-out")
        signIn.tap()
        XCTAssertTrue(app.staticTexts["Couldn’t sign in with Google. Try again."].waitForExistence(timeout: 10))
        XCTAssertLessThan(screen.headline("Online play").frame.maxY, app.staticTexts["Couldn’t sign in with Google. Try again."].frame.minY)
        try app.performAccessibilityAudit()
        attach("best-effort-sign-in-failed")
    }

    /// Signing in (best effort): Sign in with Google pauses in place and carries "Signing in…".
    @MainActor func testSigningInPausesSignInWithGoogle() throws {
        let app = launch(["CUTE_UITEST_ONLINE_GOOGLE": "hold"], signedIn: false)
        let signIn = app.buttons["Sign in with Google"]
        XCTAssertTrue(signIn.waitForExistence(timeout: 10))
        signIn.tap()
        XCTAssertTrue(app.staticTexts["Signing in…"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Sign in with Google"].isEnabled)
        XCTAssertEqual(app.buttons["Sign in with Google"].frame.maxY, OutsideGame(app).window.frame.maxY - 40, accuracy: 1)
        try app.performAccessibilityAudit()
        attach("best-effort-signing-in")
    }

    /// Everything outside a game stays readable and reachable at the largest text: the column scrolls.
    @MainActor func testLargestTextScrollsTheColumnToItsButtons() throws {
        let app = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-playing")])], largestText: true)
        let resume = app.buttons["Resume online match"]
        XCTAssertTrue(resume.waitForExistence(timeout: 10))
        attach("1.4-resume-AX5-top")
        let audit = OutsideGame(app).columnAudit()
        try audit.pass()
        OutsideGame(app).scroll(to: resume)
        XCTAssertLessThanOrEqual(resume.frame.maxY, OutsideGame(app).window.frame.maxY, "the column scrolls to its button")
        XCTAssertTrue(resume.isHittable)
        try audit.pass()
        try audit.requireComplete()
        attach("1.4-resume-AX5-scrolled")
        resume.tap()
        XCTAssertTrue(app.buttons["square-a8"].waitForExistence(timeout: 10), "Resume online match opens the board")
    }

    // MARK: online-game#C32 on the board

    /// The opponent's captured name and colour are on their strip above the board, and you are You on yours below
    /// it, on return and after the game finishes.
    @MainActor func testBoardStripsNameTheOpponentAboveAndYouBelow() throws {
        let app = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-playing", seat: "black", names: ["white": "Grace", "black": "Ada"])])])
        app.buttons["Resume online match"].tap()
        let opponent = app.staticTexts["strip-white"], you = app.staticTexts["strip-black"]
        XCTAssertTrue(opponent.waitForExistence(timeout: 10))
        XCTAssertEqual(opponent.label, "Grace is White, 0 points")
        XCTAssertEqual(you.label, "You, Black, 0 points")
        let top = app.buttons["square-h1"], bottom = app.buttons["square-a8"]
        XCTAssertLessThan(opponent.frame.maxY, top.frame.minY, "the opponent's strip is above the board")
        XCTAssertGreaterThan(you.frame.minY, bottom.frame.maxY, "your strip is below the board")
        // The strip is one element; XCTest also lists the text it is drawn with inside it.
        let naming = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Grace")).allElementsBoundByIndex
            .filter { !opponent.frame.contains($0.frame) }
        XCTAssertEqual(naming.count, 0, "turn and status text name the opponent by colour, never by name")
        try app.performAccessibilityAudit()
        attach("online-game-C32-board-strips")

        let finished = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-between-games")])])
        finished.buttons["Resume online match"].tap()
        XCTAssertTrue(finished.staticTexts["strip-black"].waitForExistence(timeout: 10))
        XCTAssertEqual(finished.staticTexts["strip-black"].label, "Grace is Black, 0 points")
        XCTAssertEqual(finished.staticTexts["strip-white"].label, "You, White, 1 point")
    }

    /// online-game#C32: a name too long for the strip's first line, even without its colour, wraps and is never cut short.
    /// At Accessibility M that takes at most two lines, and only one on a wide phone; at the largest size, where a line of
    /// the strip holds fewer than a dozen of the name's capitals beside the cube's place, "Bartholomew Fitzroy-" may run on
    /// to further lines, still whole and above the board.
    @MainActor func testLongOpponentNameWrapsOntoTheStripsSecondLine() throws {
        let name = "Bartholomew Fitzroy-"
        for (size, capture) in [("UICTContentSizeCategoryAccessibilityM", "online-game-C32-board-long-name"),
                                ("UICTContentSizeCategoryAccessibilityXXXL", "online-game-C32-board-long-name-largest")] {
            let app = launch(["CUTE_UITEST_ONLINE_REPLY": try json(["game": snapshot("lookup-playing", names: ["white": "Ada", "black": name])])],
                             textSize: size)
            app.buttons["Resume online match"].tap()
            let opponent = app.staticTexts["strip-black"], you = app.staticTexts["strip-white"]
            XCTAssertTrue(opponent.waitForExistence(timeout: 10), size)
            XCTAssertEqual(opponent.label, "\(name) is Black, 0 points", size)
            if size.hasSuffix("AccessibilityM") {
                XCTAssertLessThan(opponent.frame.height, you.frame.height * 2.5, "two lines, not more, at \(size)")
            } else {
                XCTAssertGreaterThan(opponent.frame.height, you.frame.height * 1.8, "the name wraps onto a second line at \(size)")
            }
            XCTAssertLessThanOrEqual(opponent.frame.maxX, app.windows.firstMatch.frame.maxX, size)
            XCTAssertLessThan(opponent.frame.maxY, app.buttons["square-a8"].frame.minY, size)
            // Never cut short: no text on the screen is clipped.
            try app.performAccessibilityAudit(for: .textClipped)
            attach(capture)
            app.terminate()
        }
    }

    // MARK: Helpers

    @MainActor private func launch(_ environment: [String: String], signedIn: Bool = true, largestText: Bool = false,
                                   textSize: String? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        var environment = environment
        environment["CUTE_UITEST_GAME_FILE"] = "outside-\(UUID().uuidString).json"
        environment["CUTE_UITEST_ONLINE_ACCOUNT"] = UUID().uuidString
        if signedIn, environment["CUTE_UITEST_ONLINE_REPLY"] == nil, environment["CUTE_UITEST_ONLINE_JOIN_STATUS"] == nil {
            environment["CUTE_UITEST_ONLINE_SEED_SIGN_IN"] = "1"
        }
        app.launchEnvironment = environment
        if let size = textSize ?? (largestText ? "UICTContentSizeCategoryAccessibilityXXXL" : nil) {
            app.launchArguments = ["-UIPreferredContentSizeCategoryName", size]
        }
        app.launch()
        let home = Home(app)
        XCTAssertTrue(home.online.waitForExistence(timeout: 10))
        for _ in 0..<4 where !home.online.isHittable { app.swipeUp() }
        home.online.tap()
        return app
    }

    private func fixtureReply(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func snapshot(_ name: String, seat: String? = nil, names: [String: String?]? = nil) throws -> [String: Any] {
        var game = try XCTUnwrap(try fixtureReply(name)["game"] as? [String: Any])
        if let seat { game["seat"] = seat }
        if let names { game["names"] = names.mapValues { $0 as Any? ?? NSNull() } }
        return game
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    @MainActor private func attach(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }
}

/// A screen outside a game as a player finds it: its bar with the system Back, its one headline and its notice.
@MainActor
struct OutsideGame {
    let app: XCUIApplication
    init(_ app: XCUIApplication) { self.app = app }
    var bar: XCUIElement { app.navigationBars.firstMatch }
    var back: XCUIElement { app.navigationBars.buttons.element(boundBy: 0) }
    var window: XCUIElement { app.windows.firstMatch }
    /// The screen's headline, read as a heading.
    func headline(_ text: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label == %@ AND identifier == %@", text, "headline")).firstMatch
    }
    /// Scrolls the column until the element is wholly on screen.
    func scroll(to element: XCUIElement) {
        for _ in 0..<8 where element.frame.maxY > window.frame.maxY { app.swipeUp() }
    }
    /// Audits a column taller than the screen, at the largest text, in passes with the column scrolled between them.
    func columnAudit() -> ColumnAudit { ColumnAudit(self) }
    /// Taps a bottom button once the keyboard, if it is coming up, has finished pushing the button above it. The
    /// buttons rise with the keyboard; a tap during that rise would land on the keyboard.
    func tapClearOfKeyboard(_ button: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        let keyboard = app.keyboards.firstMatch
        if keyboard.waitForExistence(timeout: 2) {
            let settled = NSPredicate { _, _ in
                keyboard.frame.minY > 0 && button.frame.maxY <= keyboard.frame.minY
            }
            let wait = XCTNSPredicateExpectation(predicate: settled, object: nil)
            XCTAssertEqual(XCTWaiter.wait(for: [wait], timeout: 5), .completed,
                           "\(button.label) sits above the keyboard", file: file, line: line)
        }
        button.tap()
    }
    /// The white notice for a request that may not have arrived.
    func notice(_ text: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label == %@ AND identifier == %@", text, "notice")).firstMatch
    }
}

/// Audits a column taller than the screen, at the largest text, in passes with the column scrolled between them. Text
/// under the navigation bar or past the screen's lower edge, wholly or part way, is reported clipped, and its contrast
/// is measured against the bar or past the edge; only those two, on text not wholly between the bar and the edge when
/// a pass starts, are let through. The audit reports such text where it brings it into view, not where it was, so it
/// is known by its identifier and label. Text let through is owed a pass that audits it wholly on screen, before or
/// after, and `requireComplete()` fails while any is unpaid. Every other issue fails the test.
@MainActor
final class ColumnAudit {
    private let screen: OutsideGame
    private var ledger = ColumnAuditLedger<String>()

    init(_ screen: OutsideGame) {
        self.screen = screen
    }

    func pass() throws {
        let app = screen.app
        let top = screen.bar.frame.maxY, bottom = screen.window.frame.maxY
        var whole = Set<String>(), crossing = Set<String>()
        for text in app.staticTexts.allElementsBoundByIndex {
            let identity = "\(text.identifier)|\(text.label)"
            if text.frame.minY >= top && text.frame.maxY <= bottom {
                whole.insert(identity)
            } else {
                crossing.insert(identity)
            }
        }
        var letThrough = Set<String>()
        try app.performAccessibilityAudit { issue in
            if issue.auditType == .textClipped || issue.auditType == .contrast, let element = issue.element {
                let identity = "\(element.identifier)|\(element.label)"
                if crossing.contains(identity) {
                    letThrough.insert(identity)
                    return true
                }
            }
            print("Accessibility audit issue: \(issue.compactDescription) on \(issue.element?.debugDescription ?? "no element")")
            return false
        }
        ledger.recordPass(whollyOnScreen: whole, letThrough: letThrough)
    }

    /// Every text let through has been audited wholly on screen in one of the passes.
    func requireComplete(file: StaticString = #filePath, line: UInt = #line) throws {
        XCTAssertEqual(ledger.unpaid, [], "let through off screen, never audited wholly on screen", file: file, line: line)
        try ledger.requireComplete()
    }
}
