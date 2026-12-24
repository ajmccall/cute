import XCTest
import UIKit

/// Drives the running board the way a player does, in a scenario with its own current-game file.
@MainActor
struct BoardRobot {
    let app = XCUIApplication()
    /// The scenario's own current-game file, kept across relaunches within the scenario.
    let gameFile = "uitest-\(UUID().uuidString).json"

    /// Where the app notes each haptic it gives in this scenario, one line each.
    let hapticsFile = NSTemporaryDirectory() + "uitest-haptics-\(UUID().uuidString).log"

    /// Where the app notes each announcement it makes on the game screen in this scenario, one line each.
    let announcementsFile = NSTemporaryDirectory() + "uitest-announcements-\(UUID().uuidString).log"

    /// Where the scripted online service notes each action it is sent in this scenario, one line each.
    let actionsFile = NSTemporaryDirectory() + "uitest-actions-\(UUID().uuidString).log"

    /// Launches the app on this scenario's game, optionally seeding a position or a whole saved file,
    /// or failing one store operation.
    func launch(seed fen: String? = nil, seedFile: String? = nil, fault: String? = nil) {
        app.terminate()
        app.launchEnvironment = ["CUTE_UITEST_GAME_FILE": gameFile, "CUTE_UITEST_HAPTICS_FILE": hapticsFile,
                                 "CUTE_UITEST_ANNOUNCEMENTS_FILE": announcementsFile]
        if let fen { app.launchEnvironment["CUTE_UITEST_SEED_FEN"] = fen }
        if let seedFile { app.launchEnvironment["CUTE_UITEST_SEED_FILE"] = seedFile }
        if let fault { app.launchEnvironment["CUTE_UITEST_FAULT"] = fault }
        app.launch()
        app.staticTexts["Pass-and-play"].tap()
    }

    func square(_ coordinate: String) -> XCUIElement {
        app.buttons["square-\(coordinate)"]
    }

    /// The doubling cube, wherever it sits: a button, enabled while it is live.
    var cube: XCUIElement { app.descendants(matching: .any)["cube"] }

    /// A colour's strip, by its name: "White" or "Black".
    func strip(_ color: String) -> XCUIElement {
        app.staticTexts["strip-\(color.lowercased())"]
    }

    /// Offers a double, or takes one, by double-tapping the cube.
    func doubleTapCube() {
        cube.doubleTap()
    }

    /// Drags the cube from where it sits and lets go over the middle of the target.
    func dragCube(to target: XCUIElement) {
        dragCube(to: target.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)))
    }

    func dragCube(to target: XCUICoordinate) {
        cube.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .press(forDuration: 0.1, thenDragTo: target, withVelocity: .default, thenHoldForDuration: 0.1)
    }

    /// Drags the piece on a square and lets go with the finger over the middle of another.
    func dragPiece(_ from: String, to: String, velocity: XCUIGestureVelocity = .default, holdingFor hold: TimeInterval = 0.1) {
        dragPiece(from, to: square(to).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)), velocity: velocity,
                  holdingFor: hold)
    }

    /// Drags the piece on a square and lets go here, after holding it there.
    func dragPiece(_ from: String, to end: XCUICoordinate, velocity: XCUIGestureVelocity = .default,
                   holdingFor hold: TimeInterval = 0.1) {
        square(from).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: end, withVelocity: velocity, thenHoldForDuration: hold)
    }

    /// Whether the cube sits at the end of this colour's strip, on the strip's line.
    func cubeIsOnStrip(of color: String) -> Bool {
        let cube = cube.frame, strip = strip(color).frame
        return abs(cube.midY - strip.midY) < 12 && cube.minX > strip.maxX
    }

    /// Whether the cube sits in the middle of the board.
    var cubeIsInTheMiddleOfTheBoard: Bool {
        let board = app.descendants(matching: .any)["board"].frame
        return abs(cube.frame.midX - board.midX) < 1 && abs(cube.frame.midY - board.midY) < 1
    }

    /// Waits until the app has given this many light haptics in the scenario.
    func expectHaptics(_ expected: Int, file: StaticString = #filePath, line: UInt = #line) {
        expectEventually(expected, "haptics", file: file, line: line) {
            ((try? String(contentsOfFile: hapticsFile, encoding: .utf8)) ?? "").split(separator: "\n").count
        }
    }

    /// The open confirmation, over the board.
    /// What the game screen has announced to screen readers in this scenario so far, in order.
    var announcements: [String] {
        ((try? String(contentsOfFile: announcementsFile, encoding: .utf8)) ?? "").split(separator: "\n").map(String.init)
    }

    /// Waits until the game screen has announced this exactly once, then checks it isn't said again for a while.
    func expectAnnouncedOnce(_ expected: String, file: StaticString = #filePath, line: UInt = #line) {
        expectAnnounced(expected, times: 1, file: file, line: line)
    }

    /// Waits until the game screen has announced this as often as given, then checks it isn't said again for a while.
    func expectAnnounced(_ expected: String, times: Int, file: StaticString = #filePath, line: UInt = #line) {
        expectEventually(times, "announcements of \"\(expected)\" in \(announcements)", file: file, line: line) {
            announcements.filter { $0 == expected }.count
        }
        Thread.sleep(forTimeInterval: 2.5)
        XCTAssertEqual(announcements.filter { $0 == expected }.count, times, "announced again: \(announcements)",
                       file: file, line: line)
    }

    var confirmation: XCUIElement { app.descendants(matching: .any)["confirmation"] }

    /// Confirms the open confirmation with its action button: Resign, Agree draw or Start new match.
    func confirm(file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(confirmation.waitForExistence(timeout: Self.settleTimeout), "confirmation", file: file, line: line)
        confirmation.buttons.matching(NSPredicate(format: "label != %@", "Keep playing")).firstMatch.tap()
    }

    /// Closes the open confirmation without acting.
    func keepPlaying(file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(confirmation.waitForExistence(timeout: Self.settleTimeout), "confirmation", file: file, line: line)
        confirmation.buttons["Keep playing"].tap()
    }

    /// The Automatic doubles switch, in More.
    var automaticDoubles: XCUIElement { app.switches["Automatic doubles"] }

    /// The open More sheet.
    var more: XCUIElement { app.descendants(matching: .any)["more"] }

    /// Opens More from the board.
    func openMore(file: StaticString = #filePath, line: UInt = #line) {
        app.buttons["More"].tap()
        XCTAssertTrue(automaticDoubles.waitForExistence(timeout: Self.settleTimeout), "More", file: file, line: line)
    }

    /// Closes More with Done.
    func closeMore() {
        app.buttons["Done"].tap()
        _ = app.buttons["Done"].waitForNonExistence(timeout: Self.settleTimeout)
    }

    /// Turns the Automatic doubles switch over in More, and closes More.
    func toggleAutomaticDoubles(file: StaticString = #filePath, line: UInt = #line) {
        openMore(file: file, line: line)
        let before = automaticDoubles.value as? String
        // The switch itself, at the row's trailing edge: a tap on the row's text doesn't turn it over.
        automaticDoubles.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
        let turned = NSPredicate(format: "value != %@", before ?? "")
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: turned, object: automaticDoubles)],
                                      timeout: Self.settleTimeout), .completed, "Automatic doubles", file: file, line: line)
        closeMore()
    }

    /// The phone passing from one player to the other: longer than a double-tap, so the board doesn't take the next
    /// player's first tap for the second tap of the last player's (local-game#C32).
    func handOver() {
        Thread.sleep(forTimeInterval: 0.4)
    }

    /// Answers an automatic double for both players: the first's answer, then, once the other's prompt shows and the
    /// phone has been handed over, theirs.
    func answerAutomatic(_ first: String, then second: String, file: StaticString = #filePath, line: UInt = #line) {
        let status = app.staticTexts["status"]
        let firstPrompt = status.label
        app.buttons[first].tap()
        let secondPrompt = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label != %@", firstPrompt),
                                                     object: status)
        XCTAssertEqual(XCTWaiter.wait(for: [secondPrompt], timeout: Self.settleTimeout), .completed,
                       "the second player's prompt", file: file, line: line)
        handOver()
        app.buttons[second].tap()
    }

    func tap(_ coordinates: String...) {
        for coordinate in coordinates {
            square(coordinate).tap()
        }
    }

    // MARK: Expectations
    //
    // Each waits, up to `settleTimeout`, for what the player sees or hears to become the expected text, and returns
    // as soon as it has. An element that already exists keeps its old label until the app has redrawn, and on a
    // stalled machine a read straight after a tap can come before that; so nothing here reads once and compares.

    /// How long an expectation waits for the app to catch up before it fails.
    static let settleTimeout: TimeInterval = 10

    /// The band above the board as screen readers read it: eyebrow, headline, and any caption or reason line.
    func expectStatus(_ expected: String, file: StaticString = #filePath, line: UInt = #line) {
        expectLabel(of: app.staticTexts["status"], expected, "status", file: file, line: line)
    }

    /// The label of the text with this identifier, such as "matchScore".
    func expectText(_ identifier: String, _ expected: String, file: StaticString = #filePath, line: UInt = #line) {
        expectLabel(of: app.staticTexts[identifier], expected, identifier, file: file, line: line)
    }

    /// The label of a square, "{coordinate}, {occupant}".
    func expectSquare(_ coordinate: String, _ expected: String, file: StaticString = #filePath, line: UInt = #line) {
        expectLabel(of: square(coordinate), expected, "square-\(coordinate)", file: file, line: line)
    }

    /// The colour drawn at a point of an element, such as "#F1EEE6", in sRGB.
    /// `rounding` is how far each channel may be from the design's value, where the phone blends a wash itself.
    func expectColour(of element: XCUIElement, at point: CGVector = CGVector(dx: 0.5, dy: 0.5), _ expected: String, _ name: String,
                      rounding: Int = 0, file: StaticString = #filePath, line: UInt = #line) {
        expectEventually(expected, name, file: file, line: line) {
            guard element.exists, let image = element.screenshot().image.cgImage else { return Self.missing }
            var pixel = [UInt8](repeating: 0, count: 4)
            let context = CGContext(data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                                    space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
            // Core Graphics counts up from the bottom.
            let size = CGSize(width: image.width, height: image.height)
            context.draw(image, in: CGRect(origin: CGPoint(x: -(size.width * point.dx).rounded(.down),
                                                           y: -(size.height * (1 - point.dy)).rounded(.down)), size: size))
            let isExpected = zip(pixel, stride(from: 1, to: 7, by: 2)).allSatisfy { channel, digit in
                let wanted = Int(expected.dropFirst(digit).prefix(2), radix: 16) ?? 0
                return abs(Int(channel) - wanted) <= rounding
            }
            return isExpected ? expected : String(format: "#%02X%02X%02X", pixel[0], pixel[1], pixel[2])
        }
    }

    /// The cube's label: its stake and place, or its final stake.
    func expectCube(_ expected: String, file: StaticString = #filePath, line: UInt = #line) {
        expectLabel(of: cube, expected, "cube", file: file, line: line)
    }

    /// The match score as screen readers read it.
    func expectLedger(white: String, black: String, file: StaticString = #filePath, line: UInt = #line) {
        expectText("matchScore", "Match to 15 points. White \(white), Black \(black).", file: file, line: line)
    }

    /// The value of a square: "Selected", "Legal destination", "In check" or nothing.
    func expectValue(of coordinate: String, _ expected: String, file: StaticString = #filePath, line: UInt = #line) {
        let square = square(coordinate)
        expectEventually(expected, "value of square-\(coordinate)", file: file, line: line) {
            square.exists ? (square.value as? String) ?? "" : Self.missing
        }
    }

    /// The squares marked as legal destinations, in coordinate order.
    func expectLegalDestinations(_ expected: [String], file: StaticString = #filePath, line: UInt = #line) {
        expectEventually(expected, "legal destinations", file: file, line: line) { legalDestinations }
    }

    func expectLabel(of element: XCUIElement, _ expected: String, _ name: String, within timeout: TimeInterval = settleTimeout,
                     file: StaticString = #filePath, line: UInt = #line) {
        expectEventually(expected, name, within: timeout, file: file, line: line) { element.exists ? element.label : Self.missing }
    }

    /// Reads until the value is the expected one or the timeout passes, then fails with both values if it isn't.
    private func expectEventually<Value: Equatable>(_ expected: Value, _ name: String, within timeout: TimeInterval = settleTimeout,
                                                    file: StaticString, line: UInt, read: () -> Value) {
        let deadline = Date(timeIntervalSinceNow: timeout)
        var actual = read()
        while actual != expected, Date() < deadline {
            Thread.sleep(forTimeInterval: 0.1)
            actual = read()
        }
        XCTAssertEqual(actual, expected, name, file: file, line: line)
    }

    /// Stands in for the label or value of an element that isn't on screen, which can't be read.
    private static let missing = "(no such element)"

    /// Squares marked as legal destinations at this moment, in coordinate order.
    private var legalDestinations: [String] {
        app.buttons.matching(NSPredicate(format: "value == %@", "Legal destination")).allElementsBoundByIndex
            .map { $0.identifier.replacingOccurrences(of: "square-", with: "") }
            .sorted()
    }

    /// Whether the given colour's back rank is drawn at the bottom of the board.
    func isAtBottom(_ color: String) -> Bool {
        square("e1").frame.minY > square("e8").frame.minY ? color == "White" : color == "Black"
    }

    func attachScreenshot(named name: String, to testCase: XCTestCase) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        testCase.add(attachment)
    }

    /// Scrolls a group fully inside the visible scroll view before measuring it or auditing.
    /// `isHittable` alone can be true for an off-screen element in XCUITest.
    func reveal(_ elements: [XCUIElement], file: StaticString = #filePath, line: UInt = #line) {
        let scrollView = app.scrollViews.firstMatch
        for _ in 0..<12 {
            let window = app.windows.firstMatch.frame
            let scrollBounds = scrollView.frame.intersection(window)
            let bar = app.navigationBars.firstMatch
            let top = max(scrollBounds.minY, bar.exists ? bar.frame.maxY : scrollBounds.minY)
            // The scroll view may fill the whole window, including underneath native chrome and the home indicator.
            let bottom = min(scrollBounds.maxY, window.maxY - homeIndicatorHeight)
            let viewport = CGRect(x: scrollBounds.minX, y: top, width: scrollBounds.width, height: bottom - top)
            let frames = elements.map(\.frame)
            if frames.allSatisfy({ !$0.isEmpty && viewport.contains($0) }) { return }
            let bounds = frames.reduce(CGRect.null) { $0.union($1) }
            let distance = bounds.minY < viewport.minY
                ? min(viewport.minY - bounds.minY, viewport.height / 2)
                : max(viewport.maxY - bounds.maxY, -viewport.height / 2)
            let start = app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: Self.scrollX(in: viewport), dy: viewport.midY))
            // Compensate for the recognizer's initial movement threshold without overshooting
            // a small correction and clipping the next control at the opposite viewport edge.
            let drag = distance < 0 ? distance - 12 : distance + 12
            let end = start.withOffset(CGVector(dx: 0, dy: drag))
            start.press(forDuration: 0.05, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.1)
        }
        XCTFail("Could not bring the complete group into view", file: file, line: line)
    }

    /// The bottom safe area: the home indicator's height, or nothing on a phone with a Home button. Read from the
    /// runner's own window on the same screen.
    var homeIndicatorHeight: CGFloat {
        let window = app.windows.firstMatch.frame
        return UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows).first { $0.frame == window }?.safeAreaInsets.bottom ?? 34
    }

    /// The initial audit still checks every audit type. Contrast at a cropped scroll node is
    /// deferred, never waived: bounded scrolling must reveal and re-audit that exact node.
    /// Subsequent contrast passes may discover more edge nodes; all debts must be paid before
    /// returning. Scrolling is the only interaction here (no control is activated).
    func auditAccessibility(scrolledEdgeText: [XCUIElement] = []) throws {
        var coverage = ScrollContrastCoverage<ScrollAuditIdentity>()
        try performAudit(scrolledEdgeText: scrolledEdgeText, coverage: &coverage)
        while let identity = try coverage.nextRecheck() {
            guard let (element, scroll) = resolveScrollElement(identity) else {
                throw ScrollContrastCoverage<ScrollAuditIdentity>.Failure.invalidRecheck
            }
            try revealForContrast(element, in: scroll)
            let viewport = auditViewport(in: scroll)
            guard ScrollContrastCoverage<ScrollAuditIdentity>.visibility(of: element.frame, in: viewport) == .full else {
                throw ScrollContrastCoverage<ScrollAuditIdentity>.Failure.invalidRecheck
            }
            // Retain the fully shown label and the viewport used, including on successful tests.
            XCTContext.runActivity(named: "Full-visibility contrast recheck: \(identity)") { activity in
                let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
                screenshot.name = "contrast-recheck-\(identity.identifier.isEmpty ? identity.label : identity.identifier)"
                screenshot.lifetime = .keepAlways
                activity.add(screenshot)
                print("Contrast recheck \(identity): frame=\(element.frame), viewport=\(String(describing: viewport))")
            }
            try performAudit(scrolledEdgeText: scrolledEdgeText, coverage: &coverage, contrastOnly: true)
            // Re-resolve and check geometry again: disappearance/relabelling or movement while
            // the audit ran cannot discharge a debt merely because no issue was returned.
            guard let (checked, checkedScroll) = resolveScrollElement(identity) else {
                throw ScrollContrastCoverage<ScrollAuditIdentity>.Failure.invalidRecheck
            }
            try coverage.recordRecheck(of: identity, visibility: ScrollContrastCoverage<ScrollAuditIdentity>.visibility(
                of: checked.frame, in: auditViewport(in: checkedScroll)), passed: true)
            print("Covered deferred contrast \(identity): frame=\(checked.frame)")
        }
        try coverage.requireComplete()
    }

    private func performAudit(scrolledEdgeText: [XCUIElement], coverage: inout ScrollContrastCoverage<ScrollAuditIdentity>,
                              contrastOnly: Bool = false, settledRecheck: XCUIAccessibilityAuditType? = nil) throws {
        // XCTest's callback is escaping, but completes synchronously with this audit.
        var currentCoverage = coverage
        defer { coverage = currentCoverage }
        let window = app.windows.firstMatch.frame
        // A confirmation and the More sheet are modal, over the washed screen.
        let confirmationOpen = app.descendants(matching: .any)["confirmation"].exists || more.exists
        let hasClippedEdgeText = scrolledEdgeText.contains { element in
            let frame = element.frame
            return frame.intersects(window) && !window.contains(frame)
        }
        // Some reports, just after a screen opens, belong to something still settling, such as the system Back's
        // glass, a transition or text drawing in: a hit area on an element that is gone by the time it is resolved,
        // contrast on no element, and text reported as not exposed on no element. None is waived: once the screen has
        // settled, the types they were reported under are audited again, once, with none of these let through, and
        // any report then fails the test.
        var unsettled: XCUIAccessibilityAuditType = []
        let types: XCUIAccessibilityAuditType = settledRecheck ?? (contrastOnly ? .contrast : .all)
        let handler: (XCUIAccessibilityAuditIssue) throws -> Bool = { issue in
            if settledRecheck == nil && issue.element == nil {
                if issue.auditType == .hitRegion || issue.auditType == .contrast
                    || (!confirmationOpen && issue.compactDescription.contains("Potentially inaccessible text")) {
                    unsettled.insert(issue.auditType)
                    return true
                }
            }
            // A button paused because it can't be used now, such as Resign while a confirmation is open, takes the
            // design's paused look, a dashed rule and a grey label; WCAG 1.4.3 sets no contrast for inactive controls.
            // A half is shown as ½ and spoken in words, "half a point" or "and a half" (local-game Interface text);
            // the audit measures the longer spoken label against the shown text and reports it clipped. Only a
            // label that is, from start to end, one of the spoken forms with a half in it is ignored
            // (`spokenHalves`): any other text on these lines reported clipped still fails the test.
            // The material lead is shown as +N and spoken in words, "{side} ahead by {N} in material", and is
            // reported clipped in the same way.
            // Cropped contrast (including the former bottom-edge near-miss case) is handled
            // below as deferred coverage, not as an exception to contrast requirements.
            // At largest text, showing the complete response scrolls the match score and captures
            // through the viewport edges. SwiftUI reports an unnamed container as clipped there.
            // Only allow that unnamed clipping result while one of the specifically checked edge
            // texts actually crosses the viewport. The caller first reveals each of those texts
            // completely and retains its screenshot, then reveals the complete response prompt.
            // Identified clipped text and every other audit type still fail. Ordinary scenarios
            // supply no edge texts, so this exception cannot apply there.
            // Every other issue fails the test.
            let isUnnamedScrollClipping = hasClippedEdgeText
                && issue.auditType == .textClipped && issue.element == nil
            let isPausedButton = issue.auditType == .contrast && issue.element?.elementType == .button
                && issue.element?.isEnabled == false
            let isSpokenHalfPoint = issue.auditType == .textClipped
                && Self.isSpokenHalf(issue.element?.label ?? "", in: issue.element?.identifier ?? "")
            let isSpokenLead = issue.auditType == .textClipped
                && issue.element?.identifier == "advantage"
                && issue.element?.label.hasSuffix(" in material") == true
            // The system Back, named for the screen below (home#C12), is a 44-point-tall glass capsule. The audit
            // now and then reports its hit area too small while the glass settles; HomeUITests checks its size.
            let isSystemBackHitArea = issue.auditType == .hitRegion
                && issue.element?.identifier == "BackButton" && (issue.element?.frame.height ?? 0) >= 44
            // An open confirmation or More sheet is modal: screen readers stay in it, so the screen drawn around it is,
            // as meant, text they can't reach. Reported without an element, and only let through while one is open.
            let isBehindConfirmation = confirmationOpen && issue.element == nil
                && issue.compactDescription.contains("Potentially inaccessible text")
            let ignored = isUnnamedScrollClipping || isBehindConfirmation || isSpokenHalfPoint || isSpokenLead
                || isSystemBackHitArea || isPausedButton
            if ignored { return true }
            if issue.auditType == .contrast, let reported = issue.element,
               let identity = ScrollAuditIdentity(reported),
               let (element, scroll) = resolveScrollElement(identity) {
                let viewport = auditViewport(in: scroll)
                let visibility = ScrollContrastCoverage<ScrollAuditIdentity>.visibility(of: element.frame, in: viewport)
                if currentCoverage.deferContrast(on: identity, visibility: visibility) {
                    print("Deferred contrast \(identity): frame=\(element.frame), viewport=\(String(describing: viewport))")
                    return true
                }
            }
            print("Accessibility audit issue: \(issue.compactDescription) [\(issue.detailedDescription)] on \(issue.element?.debugDescription ?? "no element")")
            return false
        }
        do {
            try app.performAccessibilityAudit(for: types, handler)
        } catch let error as NSError where error.code == -56 || error.localizedDescription.contains("complete in time") {
            // A long screen at the largest text sizes, such as More, can take longer to audit for every type at once
            // than the audit allows. Nothing is skipped: each type is then audited on its own, within its own time.
            print("Audit timed out: auditing each type on its own")
            for type in Self.auditTypes where types.contains(type) {
                try app.performAccessibilityAudit(for: type, handler)
            }
        }
        if !unsettled.isEmpty {
            print("Reported on no element while the screen settled: auditing those types again, once, once settled")
            sleep(2)
            try performAudit(scrolledEdgeText: scrolledEdgeText, coverage: &coverage, settledRecheck: unsettled)
        }
    }

    /// Every type the audit checks, one at a time.
    private static let auditTypes: [XCUIAccessibilityAuditType] = [
        .contrast, .elementDetection, .hitRegion, .sufficientElementDescription, .dynamicType, .textClipped, .trait,
    ]

    /// An exact, unique type/identifier/label selector, retained across scrolling. Neither an
    /// unnamed report nor an ambiguous match can be deferred. Labels must remain unchanged.
    private struct ScrollAuditIdentity: Hashable, CustomStringConvertible {
        let type: XCUIElement.ElementType
        let identifier: String
        let label: String

        init?(_ element: XCUIElement) {
            type = element.elementType
            identifier = element.identifier
            label = element.label
            guard !identifier.isEmpty || !label.isEmpty else { return nil }
        }

        var predicate: NSPredicate {
            NSPredicate(format: "identifier == %@ AND label == %@", identifier, label)
        }
        var description: String { "\(type.rawValue)/\(identifier)/\(label)" }
    }

    private func resolveScrollElement(_ identity: ScrollAuditIdentity) -> (XCUIElement, XCUIElement)? {
        let matches = app.descendants(matching: identity.type).matching(identity.predicate)
        guard matches.count == 1 else { return nil }
        // Membership, not frame overlap: a native Back button can occupy the same rectangle
        // as a hidden scroll node. Navigation controls are never treated as scroll children.
        guard !app.navigationBars.allElementsBoundByIndex.contains(where: {
            $0.descendants(matching: identity.type).matching(identity.predicate).count > 0
        }) else { return nil }
        let containers = app.scrollViews.allElementsBoundByIndex.filter {
            $0.descendants(matching: identity.type).matching(identity.predicate).count == 1
        }
        guard containers.count == 1 else { return nil }
        return (matches.element(boundBy: 0), containers[0])
    }

    private func auditViewport(in scroll: XCUIElement) -> CGRect? {
        let window = app.windows.firstMatch.frame
        // SwiftUI exposes a full-window ScrollView AX frame even when its rendering is
        // clipped above the home indicator. Read the device's actual safe area from the
        // runner's UIKit window on the same screen/portrait geometry, not a model-specific
        // 34-point guess. Missing or disagreeing geometry fails closed. Navigation chrome
        // is measured in the target app separately; it is NOT the runner's navigation bar.
        let safeAreas = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows).filter { $0.frame == window }
            .map { $0.bounds.inset(by: $0.safeAreaInsets) }
        guard let safeArea = safeAreas.first, safeAreas.allSatisfy({ $0 == safeArea }) else { return nil }
        return ScrollContrastCoverage<ScrollAuditIdentity>.viewport(
            window: window, scroll: scroll.frame, safeArea: safeArea,
            navigationBars: app.navigationBars.allElementsBoundByIndex.map(\.frame))
    }

    private func revealForContrast(_ element: XCUIElement, in scroll: XCUIElement) throws {
        var previousFrame: CGRect?
        for _ in 0..<12 {
            guard element.exists, let viewport = auditViewport(in: scroll) else {
                throw ScrollContrastCoverage<ScrollAuditIdentity>.Failure.invalidRecheck
            }
            let frame = element.frame
            let visibility = ScrollContrastCoverage<ScrollAuditIdentity>.visibility(of: frame, in: viewport)
            if visibility == .full { return }
            guard visibility == .cropped, frame != previousFrame,
                  frame.width <= viewport.width, frame.height <= viewport.height else {
                throw ScrollContrastCoverage<ScrollAuditIdentity>.Failure.invalidRecheck
            }
            previousFrame = frame
            let distance = frame.minY < viewport.minY
                ? min(viewport.minY - frame.minY, viewport.height / 2)
                : max(viewport.maxY - frame.maxY, -viewport.height / 2)
            let start = app.coordinate(withNormalizedOffset: .zero)
                .withOffset(CGVector(dx: Self.scrollX(in: viewport), dy: viewport.midY))
            let drag = distance < 0 ? distance - 12 : distance + 12
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: drag)),
                        withVelocity: .slow, thenHoldForDuration: 0.1)
        }
        throw ScrollContrastCoverage<ScrollAuditIdentity>.Failure.budgetExhausted
    }

    /// Where a scrolling drag starts across the viewport: on the left of the full-width board's frame, clear of its
    /// pieces and the offered cube, which a drag would move instead, and of the scroll indicator on the right.
    static func scrollX(in viewport: CGRect) -> CGFloat {
        viewport.minX + 6
    }

    /// Whether the label is, from start to end, a spoken form of the text with this identifier that says a half.
    static func isSpokenHalf(_ label: String, in identifier: String) -> Bool {
        guard label.contains("half"), let pattern = spokenHalves[identifier] else { return false }
        return label.range(of: "^(?:\(pattern))$", options: .regularExpression) != nil
    }

    /// The spoken forms of each text that can say a half, as regular expressions (local-game Interface text).
    static let spokenHalves: [String: String] = [
        "status": #"Game over\. (?:Draw: \#(points) each|(?:White|Black) wins \d+ points?|(?:White|Black) wins the match|Match drawn, \#(bareTotal) to \#(bareTotal))\. \#(reason)\.(?: (?:White|Black) reaches \#(bareTotal)(?: of 15)?\.)?\#(readiness)"#,
        "matchScore": #"Match to 15 points\. White \#(points), Black \#(points)\."#,
        "strip-white": #"(?:You, White|.+ is White|White), \#(points)"#,
        "strip-black": #"(?:You, Black|.+ is Black|Black), \#(points)"#,
        "cube": #"Final stake \d+, shared: \#(points) each\."#,
        "consequence": #"You each get half a point, half the stake of 1\.|This match ends without a winner, and the score of White \#(points), Black \#(points) is cleared\."#,
    ]
    /// Online, between games, both Players' readiness after the reason: "Grace not ready, Ada ready."
    static let readiness = #"(?: [^.,]+ (?:not )?ready, [^.,]+ (?:not )?ready\.)?"#
    /// How a game ended, as the reason line says it.
    static let reason = #"(?:Checkmate|Stalemate|Insufficient material|(?:White|Black) resigned|(?:White|Black) declined the double|Draw agreed|Automatic double: (?:White|Black) continued, (?:White|Black) stopped|Automatic double: you both stopped)"#
    /// A spoken number of points: "1 point", "9 points", "9 and a half points", "half a point".
    static let points = #"(?:\d+ points?|\d+ and a half points|half a point)"#
    /// A spoken total without its unit: "16", "16 and a half", "a half".
    static let bareTotal = #"(?:\d+|\d+ and a half|a half)"#
}
