import XCTest

/// Google sign-in, the confirmed-name gate, saved sign-in reuse and sign-out through the real screens.
final class OnlineSignInUITests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor func testSignedOutEntryOffersOnlyGoogleSignIn() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "signed-out-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString]
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["targetChoice"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        XCTAssertFalse(app.buttons["Change name"].exists)
        XCTAssertFalse(app.buttons["Sign out"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testCancellingGoogleSignInReturnsToTheSignedOutEntry() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "google-cancel-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_GOOGLE": "cancel"]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testFailedGoogleSignInShowsMessageWithoutGameAccess() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "google-fail-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_GOOGLE": "fail"]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t sign in with Google. Try again."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Sign in with Google"].exists)
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testSignInExchangeOutageOffersRetryWithoutAnotherGooglePrompt() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "exchange-outage-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_SESSION_STATUS": "503"]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t reach the online game service."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.buttons["Sign in with Google"].exists)
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Retry"].tap()
        XCTAssertTrue(app.buttons["Retry"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
    }

    @MainActor func testFirstSignInPrefillsSuggestedNameAndGatesJoinUntilSaved() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "name-suggest-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_GOOGLE": "success"]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10))
        let field = app.textFields["Name"]
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        XCTAssertEqual(field.value as? String, "Ada")
        XCTAssertTrue(app.staticTexts["Use 1–20 characters, including at least one letter or number. Spaces, hyphens, apostrophes and full stops are allowed."].exists)
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["targetChoice"].exists,
                       "No target choice is offered until a name is confirmed")
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Save name"].tap()
        XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertFalse(app.buttons["Sign in with Google"].exists)
        XCTAssertTrue(app.buttons["Change name"].exists)
        XCTAssertTrue(app.buttons["Sign out"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testRelaunchDuringFirstTimeNameChoiceKeepsTheSuggestionEditable() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "name-relaunch-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_GOOGLE": "success"]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10))
        XCTAssertEqual(app.textFields["Name"].value as? String, "Ada")
        app.terminate()
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10), app.debugDescription)
        let field = app.textFields["Name"]
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        XCTAssertEqual(field.value as? String, "Ada", "Reopening keeps the saved suggestion")
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        field.tap(); field.typeText("2")
        XCTAssertEqual(field.value as? String, "Ada2", "The saved suggestion stays editable")
        OutsideGame(app).tapClearOfKeyboard(app.buttons["Save name"])
        XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 10), app.debugDescription)
        try app.performAccessibilityAudit()
    }

    @MainActor func testBackFromFirstTimeNameChoiceReturnsToSignedOutEntry() throws {
        let app = XCUIApplication()
        let environment = ["CUTE_UITEST_GAME_FILE": "name-back-\(UUID().uuidString).json",
                           "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                           "CUTE_UITEST_ONLINE_GOOGLE": "success"]
        app.launchEnvironment = environment
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        app.terminate(); app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
    }

    @MainActor func testTakenNameKeepsEnteredTextAndShowsError() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "name-taken-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_GOOGLE": "success",
                                 "CUTE_UITEST_ONLINE_NAME_STATUS": "409"]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10))
        let field = app.textFields["Name"]
        field.tap(); field.typeText("2")
        XCTAssertEqual(field.value as? String, "Ada2")
        OutsideGame(app).tapClearOfKeyboard(app.buttons["Save name"])
        XCTAssertTrue(app.staticTexts["That name is taken."].waitForExistence(timeout: 10))
        XCTAssertEqual(field.value as? String, "Ada2", "A rejected name keeps the entered text")
        XCTAssertFalse(app.buttons["Play"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testInvalidNameKeepsEnteredTextAndShowsError() throws {
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "name-invalid-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_GOOGLE": "success",
                                 "CUTE_UITEST_ONLINE_NAME_STATUS": "422"]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10))
        let field = app.textFields["Name"]
        field.tap(); field.typeText("!")
        XCTAssertEqual(field.value as? String, "Ada!")
        OutsideGame(app).tapClearOfKeyboard(app.buttons["Save name"])
        XCTAssertTrue(app.staticTexts["Enter a name that follows the rules."].waitForExistence(timeout: 10))
        XCTAssertEqual(field.value as? String, "Ada!", "An invalid name keeps the entered text")
        XCTAssertFalse(app.buttons["Play"].exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testRenameIsPrefilledAndWaitingShowsNoNameOrColour() throws {
        let waiting = try fixtureReply("lookup-waiting")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "rename-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(waiting)]
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Change name"].waitForExistence(timeout: 10))
        app.buttons["Change name"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Change name").waitForExistence(timeout: 10))
        let field = app.textFields["Name"]
        XCTAssertEqual(field.value as? String, "Ada")
        field.tap(); field.typeText("2")
        XCTAssertEqual(field.value as? String, "Ada2")
        OutsideGame(app).tapClearOfKeyboard(app.buttons["Save name"])
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Waiting for an opponent"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.navigationBars.staticTexts["matchTitle"].label, "Match to 15 points")
        XCTAssertTrue(app.staticTexts["waitingExplanation"].exists)
        XCTAssertFalse(app.staticTexts["waitingIdentity"].exists, "Waiting hides captured names and colour")
        XCTAssertFalse(app.staticTexts["You are White"].exists)
        try app.performAccessibilityAudit()
        attach("online-game-C31-C32-renamed-waiting")
    }

    @MainActor func testSuccessfulNameSaveOffersJoinAndSavedSignInSkipsGoogleOnReopen() throws {
        let app = XCUIApplication()
        let environment = ["CUTE_UITEST_GAME_FILE": "saved-sign-in-\(UUID().uuidString).json",
                           "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                           "CUTE_UITEST_ONLINE_GOOGLE": "success"]
        app.launchEnvironment = environment
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10))
        app.buttons["Save name"].tap()
        XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Sign in with Google"].exists)
        app.terminate(); app.launch()
        app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Sign in with Google"].exists, "A saved valid sign-in needs no new Google prompt")
        XCTAssertFalse(OutsideGame(app).headline("Choose your name").exists)
        try app.performAccessibilityAudit()
    }

    @MainActor func testSignOutClearsSavedSignInEvenWhenServiceSignOutFails() throws {
        let app = XCUIApplication()
        let environment = ["CUTE_UITEST_GAME_FILE": "sign-out-\(UUID().uuidString).json",
                           "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                           "CUTE_UITEST_ONLINE_GOOGLE": "success",
                           "CUTE_UITEST_ONLINE_SIGN_OUT_FAIL": "1"]
        app.launchEnvironment = environment
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(OutsideGame(app).headline("Choose your name").waitForExistence(timeout: 10))
        app.buttons["Save name"].tap()
        XCTAssertTrue(app.buttons["Sign out"].waitForExistence(timeout: 10))
        app.buttons["Sign out"].tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        app.terminate(); app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Play"].exists)
    }

    @MainActor func testInvalidSavedSignInShowsSchemaMessageAndHidesGameData() throws {
        let playing = try fixtureReply("lookup-playing")
        let app = XCUIApplication()
        let account = UUID().uuidString
        let gameFile = "invalid-sign-in-\(UUID().uuidString).json"
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile,
                                 "CUTE_UITEST_ONLINE_ACCOUNT": account,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(playing),
                                 "CUTE_UITEST_ONLINE_INVALID_SIGN_IN": "1"]
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.staticTexts["You’ve been signed out. Sign in again to continue."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Sign in with Google"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.staticTexts["Your move"].exists)
        try app.performAccessibilityAudit()
        app.terminate()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile, "CUTE_UITEST_ONLINE_ACCOUNT": account]
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.buttons["Sign in with Google"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Resume online match"].exists)
    }

    @MainActor func testSavedSignInCheckOutageOffersRetryAndRecovers() throws {
        let playing = try fixtureReply("lookup-playing")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "sign-in-outage-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_REPLY": try json(playing),
                                 "CUTE_UITEST_ONLINE_LOOKUP_FAIL_ONCE": "1"]
        app.launch(); app.staticTexts["Online play"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t reach the online game service."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Retry"].exists)
        XCTAssertFalse(app.buttons["Sign in with Google"].exists, "An outage is not sign-out")
        XCTAssertFalse(app.buttons["Play"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["targetChoice"].exists)
        XCTAssertFalse(app.buttons["Resume online match"].exists)
        try app.performAccessibilityAudit()
        app.buttons["Retry"].tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10), app.debugDescription)
        XCUIDevice.shared.press(.home); app.activate()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10))
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 10))
        try app.performAccessibilityAudit()
        attach("online-game-C34-outage-recovered")
    }

    @MainActor func testCachedBoardStaysStaleDuringOutageAndBlocksActions() throws {
        let playing = try playing(id: "game-2")
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "board-outage-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_JOIN_STATUS": "200",
                                 "CUTE_UITEST_ONLINE_JOIN_REPLY": try json(joinReply(playing)),
                                 "CUTE_UITEST_ONLINE_GET_FAIL": "1"]
        app.launch(); app.staticTexts["Online play"].tap(); app.buttons["Play"].tap()
        XCTAssertTrue(app.staticTexts["Couldn’t confirm the latest game state."].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Last confirmed position"].exists)
        XCTAssertEqual(app.buttons["square-e2"].label, "e2, White pawn")
        app.buttons["square-e2"].tap()
        XCTAssertNotEqual(app.buttons["square-e2"].value as? String, "Selected")
        XCTAssertFalse(app.descendants(matching: .any)["cube"].isEnabled)
        XCTAssertFalse(app.buttons["Resign"].isEnabled)
        XCTAssertTrue(app.buttons["Retry"].exists)
        try app.performAccessibilityAudit()
        attach("online-game-C34-cached-board-stale")
    }

    @MainActor func testSameGoogleAccountOnFreshInstallResumesExistingGame() throws {
        var session = try fixtureReply("lookup-playing")
        session["playerToken"] = "test-player-token"
        session["player"] = ["name": "Ada"]
        session["suggestedName"] = NSNull()
        let app = XCUIApplication()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": "fresh-install-\(UUID().uuidString).json",
                                 "CUTE_UITEST_ONLINE_ACCOUNT": UUID().uuidString,
                                 "CUTE_UITEST_ONLINE_SESSION_REPLY": try json(session)]
        app.launch(); app.staticTexts["Online play"].tap()
        app.buttons["Sign in with Google"].tap()
        XCTAssertTrue(app.buttons["Resume online match"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertFalse(OutsideGame(app).headline("Choose your name").exists)
        XCTAssertFalse(app.buttons["Play"].exists)
        app.buttons["Resume online match"].tap()
        XCTAssertTrue(app.staticTexts["Your move"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["strip-black"].label, "Grace is Black, 0 points")
        try app.performAccessibilityAudit()
        attach("online-game-C17-C32-resumed-on-fresh-install")
    }

    private func fixtureReply(_ name: String) throws -> [String: Any] {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        return try XCTUnwrap(fixture["response"] as? [String: Any])
    }

    private func playing(id: String, seat: String = "white") throws -> [String: Any] {
        var game = try XCTUnwrap(try fixtureReply("lookup-playing")["game"] as? [String: Any])
        game["id"] = id
        game["seat"] = seat
        game["names"] = seat == "black" ? ["white": "Grace", "black": "Ada"] : ["white": "Ada", "black": "Grace"]
        return game
    }

    private func joinReply(_ game: [String: Any]) -> [String: Any] {
        ["seat": game["seat"] as? String ?? "white", "game": game]
    }

    private func json(_ object: [String: Any]) throws -> String {
        String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
    }

    private func attach(_ name: String) {
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = name; screenshot.lifetime = .keepAlways; add(screenshot)
    }
}
