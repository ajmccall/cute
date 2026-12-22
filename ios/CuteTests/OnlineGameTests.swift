import Foundation
import Synchronization
import Testing
@testable import Cute

@MainActor @Suite struct OnlineGameTests {
    @Test func uncertainCancellationRetriesSameRequestAndShowsMatchedGame() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var waiting = try #require(response["game"] as? [String: Any])
        waiting["state"] = "waiting"
        response["game"] = waiting
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let first = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await first.refresh()
        transport.failActions = true
        await first.cancelWaiting()
        #expect(first.connection == .disconnected)
        #expect(store.cancellationID != nil)
        transport.failActions = false
        waiting["state"] = "playing"
        waiting["revision"] = 1
        transport.body = try JSONSerialization.data(withJSONObject: ["outcome": "matched", "seat": "white", "game": waiting])
        let reopened = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await reopened.refresh()
        let posts = transport.requests.filter { $0.httpMethod == "POST" }
        #expect(posts.count == 2)
        #expect(posts.first?.httpBody == posts.last?.httpBody)
        #expect(reopened.connection == .current)
        #expect(reopened.reply?.game.state == .playing)
        #expect(store.cancellationID == nil)
    }

    /// Only Retry or reopening checks it (online-game, States, under the Connection table).
    @Test func aPollLeavesAnUnresolvedCancellationAloneAndRetrySendsTheSameOne() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var waiting = try #require(response["game"] as? [String: Any])
        waiting["state"] = "waiting"
        response["game"] = waiting
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        transport.failActions = true
        await game.cancelWaiting()
        let saved = try #require(store.cancellationID)

        // The service is reachable again.
        transport.failActions = false
        transport.body = Data(#"{"outcome":"cancelled"}"#.utf8)
        await game.refresh(polling: true)
        await game.refresh(polling: true)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.count == 1, "A poll doesn't resend the cancellation")
        #expect(store.cancellationID == saved)
        #expect(game.connection == .disconnected, "The waiting screen still says it couldn't confirm, and offers Retry")
        #expect(!game.cancelled)

        await game.refresh() // Retry
        let posts = transport.requests.filter { $0.httpMethod == "POST" }
        #expect(posts.count == 2)
        #expect(posts.first?.httpBody == posts.last?.httpBody)
        #expect(game.cancelled)
        #expect(game.connection == .unavailable)
        #expect(store.cancellationID == nil)
    }

    @Test(arguments: ["gameExpired", "gameRemoved"])
    func cancellationReceivesDefinitiveRemoval(code: String) async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["state"] = "waiting"
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        transport.removalCode = code
        await game.cancelWaiting()
        #expect(game.connection == .unavailable)
        #expect(game.expired == (code == "gameExpired"))
        #expect(game.position == nil)
    }

    @Test func cancellationConfirmsItsOwnOutcome() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["state"] = "waiting"
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        transport.body = Data(#"{"outcome":"cancelled"}"#.utf8)
        await game.cancelWaiting()
        #expect(game.connection == .unavailable)
        #expect(game.cancelled)
        #expect(store.cancellationID == nil)
    }

    @Test func lostResignationIsNotShownAsAFinalResult() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        #expect(game.canResign)
        transport.failActions = true
        await game.resign(try #require(game.reply?.game))
        #expect(game.reply?.game.result == nil)
        #expect(game.connection == .disconnected)
        #expect(store.pending?.kind == "resign")
        #expect(!game.canResign)
    }

    @Test func confirmingLeaveMatchAfterAPrivateAnswerSendsTheLatestRevisionAndRetriesItUnchanged() async throws {
        // Black sees the same pending decision before and after White privately answers.
        let updated = try fixtureResponse("automatic-opponent-read")
        var before = try #require(JSONSerialization.jsonObject(with: updated) as? [String: Any])
        var snapshot = try #require(before["game"] as? [String: Any])
        snapshot["revision"] = 12
        before["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: before))
        let store = PendingTestStore()
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let matchID = "00000000-0000-4000-8000-000000000201"
        let game = OnlineGame(service: service, matchID: matchID, playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        #expect(game.canLeaveMatch)
        let displayed = try #require(game.reply?.game) // Leave match confirmation opens.
        transport.body = updated
        await game.refresh(polling: true)
        #expect(game.reply?.game.revision == 13)
        #expect(game.pendingAutomatic == displayed.pendingAutomatic)
        #expect(game.position == displayed.position)

        transport.failActions = true
        await game.leaveMatch(displayed)
        #expect(game.connection == .disconnected)
        #expect(game.reply?.game.match.result == nil)
        let firstBody = try #require(transport.requests.last(where: { $0.httpMethod == "POST" })?.httpBody)
        let first = try JSONDecoder().decode(OnlineAction.self, from: firstBody)
        #expect(first.kind == "leaveMatch")
        #expect(first.gameId == displayed.id)
        #expect(first.expectedRevision == 13)

        // The identical request recovers the concession without a game result or private answer.
        snapshot["revision"] = 14
        snapshot["state"] = "matchOver"
        snapshot["pendingAutomatic"] = NSNull()
        var match = try #require(snapshot["match"] as? [String: Any])
        match["result"] = ["winner": "white", "reason": "concession"]
        snapshot["match"] = match
        transport.failActions = false
        transport.body = try JSONSerialization.data(withJSONObject: ["game": snapshot, "seat": "black", "acceptedRevision": 14])
        let reopened = OnlineGame(service: service, matchID: matchID, playerToken: "private-seat", pendingStore: store)
        await reopened.refresh()
        let sentBodies = transport.requests.filter { $0.httpMethod == "POST" }.compactMap(\.httpBody)
        #expect(sentBodies == [firstBody, firstBody])
        #expect(reopened.reply?.game.state == .matchOver)
        #expect(reopened.reply?.game.match.result != nil)
        #expect(reopened.reply?.game.result == nil)
        #expect(reopened.pendingAutomatic == nil)
        #expect(reopened.automaticOutcome == nil)
        #expect(reopened.position == displayed.position)
    }

    @Test func confirmingLeaveMatchAfterTheNextGameStartsDoesNotConcedeIt() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("next-game-ready"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport),
                              matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        let finished = try #require(game.reply?.game) // Leave match confirmation opens while Ada waits for Grace.
        #expect(finished.state == .betweenGames)
        #expect(game.canLeaveMatch)
        var reply = try #require(JSONSerialization.jsonObject(with: fixtureResponse("next-game-started")) as? [String: Any])
        var next = try #require(reply["game"] as? [String: Any])
        next["seat"] = "black" // Ada's view after Grace is ready and the seats swap.
        reply["game"] = next
        transport.body = try JSONSerialization.data(withJSONObject: reply)
        await game.refresh(polling: true)
        #expect(game.reply?.game.id != finished.id)
        #expect(game.reply?.game.state == .playing)
        #expect(game.canLeaveMatch)

        await game.leaveMatch(finished)
        #expect(!transport.requests.contains { $0.httpMethod == "POST" })
        #expect(game.reply?.game.state == .playing)
        #expect(game.actionRejected)
    }

    @Test func confirmingLeaveMatchAfterTheOpponentConcedesDoesNotSubmit() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("next-game-started"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport),
                              matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        let displayed = try #require(game.reply?.game)
        #expect(game.canLeaveMatch)
        transport.body = try fixtureResponse("lookup-match-over")
        await game.refresh(polling: true)
        #expect(game.reply?.game.id == displayed.id)
        #expect(game.reply?.game.match.result == .concession(winner: .white))
        #expect(!game.canLeaveMatch)

        await game.leaveMatch(displayed)
        #expect(!transport.requests.contains { $0.httpMethod == "POST" })
    }

    @Test func resetIsDistinguishedFromAnUnavailableConnection() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        transport.removed = true
        await game.refresh()
        #expect(game.connection == .unavailable)
        #expect(game.position == nil)
    }

    @Test func expiredWaitingGameIsDistinguishedFromConnectionFailure() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        transport.removalCode = "gameExpired"
        await game.refresh()
        #expect(game.connection == .unavailable)
        #expect(game.expired)
        #expect(game.position == nil)
    }

    @Test(arguments: ["take", "decline"])
    func responderSubmitsOnlyAnUnchangedPendingDouble(kind: String) async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        response["seat"] = "black"
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["seat"] = "black"
        snapshot["state"] = "awaitingDouble"
        snapshot["pendingDouble"] = ["offerer": "white", "responder": "black"]
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        #expect(game.canAnswerDouble)
        #expect(!game.canResign)
        transport.failActions = true
        await game.answerDouble(take: kind == "take")
        #expect(store.pending?.kind == kind)
        #expect(store.pending?.expectedRevision == 1)
        #expect(game.reply?.game.state == .awaitingDouble)
        #expect(!game.canAnswerDouble)
    }

    @Test func openingDoubleIsSavedAndNotShownUntilConfirmed() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        #expect(game.canOfferDouble)
        transport.failActions = true
        await game.offerDouble()
        #expect(store.pending?.kind == "offerDouble")
        #expect(game.reply?.game.pendingDouble == nil)
        #expect(game.connection == .disconnected)
        #expect(!game.canOfferDouble)
    }

    @Test func foregroundRefreshShowsCheckingAndBlocksActionsUntilCurrent() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.holdFetch = true
        let foreground = Task { await game.refresh() }
        while transport.fetchGate == nil { await Task.yield() }
        #expect(game.connection == .checking)
        #expect(game.position == .opening)
        #expect(game.destinations.isEmpty)
        game.tap(Square("e2")!)
        #expect(game.selection == nil)
        let move = Task { await game.move(to: Square("e4")!) }
        await Task.yield()
        transport.fetchGate?.resume()
        await foreground.value
        await move.value
        #expect(game.connection == .current)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.isEmpty)
    }

    @Test func cancelledOldPollCannotMakeAForegroundRefreshCurrent() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        let clock = TestClock()
        let visible = Task { await game.refreshWhileVisible(clock: clock) }
        while clock.sleepers == 0 { await Task.yield() }
        transport.holdFetch = true
        clock.advance(by: .seconds(2))
        while transport.fetchGate == nil { await Task.yield() }
        let oldGate = try #require(transport.fetchGate)
        transport.fetchGate = nil
        visible.cancel()
        let foreground = Task { await game.refreshWhileVisible(clock: clock) }
        await Task.yield()
        #expect(game.connection == .checking)
        transport.body = try fixtureResponse("move-accepted")
        transport.holdFetch = true
        oldGate.resume()
        await visible.value
        while transport.fetchGate == nil { await Task.yield() }
        #expect(game.connection == .checking)
        #expect(game.reply?.game.revision == 1)
        transport.fetchGate?.resume()
        while clock.sleepers == 0 { await Task.yield() }
        #expect(game.connection == .current)
        #expect(game.reply?.game.revision == 2)
        foreground.cancel()
        await foreground.value
    }

    @Test func acceptedActionDuringBackgroundCannotBypassForegroundCheck() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        let clock = TestClock()
        let visible = Task { await game.refreshWhileVisible(clock: clock) }
        while clock.sleepers == 0 { await Task.yield() }
        game.tap(Square("e2")!)
        transport.body = try fixtureResponse("move-accepted")
        transport.holdAction = true
        let move = Task { await game.move(to: Square("e4")!) }
        while transport.actionGate == nil { await Task.yield() }
        #expect(game.connection == .unconfirmed)
        visible.cancel()
        await visible.value
        transport.holdFetch = true
        let foreground = Task { await game.refreshWhileVisible(clock: clock) }
        await Task.yield()
        transport.actionGate?.resume()
        await move.value
        while transport.fetchGate == nil { await Task.yield() }
        #expect(store.pending == nil)
        #expect(game.connection == .checking)
        #expect(game.reply?.game.revision == 1)
        transport.fetchGate?.resume()
        while clock.sleepers == 0 { await Task.yield() }
        #expect(game.connection == .current)
        #expect(game.reply?.game.revision == 2)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.count == 1)
        foreground.cancel()
        await foreground.value
    }

    @Test func visibleBoardRefreshesOnEntryThenEveryTwoSecondsUntilItsTaskEnds() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        let clock = TestClock()
        let visible = Task { await game.refreshWhileVisible(clock: clock) }
        while clock.sleepers == 0 { await Task.yield() }
        #expect(transport.requests.count == 1, "Refreshed on entry, before any time passes")
        #expect(game.connection == .current)
        for requests in 2...3 {
            clock.advance(by: .milliseconds(1999))
            #expect(clock.sleepers == 1, "Still waiting just before two seconds")
            #expect(transport.requests.count == requests - 1)
            clock.advance(by: .milliseconds(1))
            while clock.sleepers == 0 { await Task.yield() }
            #expect(transport.requests.count == requests)
        }
        visible.cancel()
        await visible.value
        #expect(game.connection == .checking)
        clock.advance(by: .seconds(10))
        #expect(transport.requests.count == 3, "No refresh once the board is no longer visible")
        let returned = Task { await game.refreshWhileVisible(clock: clock) }
        while clock.sleepers == 0 { await Task.yield() }
        #expect(transport.requests.count == 4, "Refreshed again on return")
        returned.cancel()
        await returned.value
        clock.advance(by: .seconds(10))
        #expect(transport.requests.count == 4)
    }

    @Test func anUnresolvedActionIsResentOnReturnToTheBoardButNeverByItsPoll() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        let clock = TestClock()
        let visible = Task { await game.refreshWhileVisible(clock: clock) }
        while clock.sleepers == 0 { await Task.yield() }
        transport.failActions = true
        game.tap(Square("e2")!)
        await game.move(to: Square("e4")!)
        #expect(game.connection == .disconnected)
        let saved = try #require(store.pending)
        let posts = { transport.requests.filter { $0.httpMethod == "POST" } }
        #expect(posts().count == 1)

        transport.failActions = false
        transport.body = try fixtureResponse("move-accepted")
        for _ in 0..<3 {
            clock.advance(by: .seconds(2))
            while clock.sleepers == 0 { await Task.yield() }
        }
        #expect(posts().count == 1, "The board's poll doesn't resend the saved action")
        #expect(game.connection == .disconnected)
        #expect(store.pending == saved)

        // The app goes to the background and returns: the visible board's task ends and starts again.
        visible.cancel()
        await visible.value
        let returned = Task { await game.refreshWhileVisible(clock: clock) }
        while clock.sleepers == 0 { await Task.yield() }
        #expect(posts().count == 2, "Return resends it")
        #expect(posts().last?.httpBody == posts().first?.httpBody, "The same request")
        #expect(game.connection == .current)
        #expect(game.reply?.game.revision == 2)
        #expect(store.pending == nil)
        returned.cancel()
        await returned.value
    }

    @Test(.timeLimit(.minutes(1))) func removedGameStopsPollingAndStillSuspendsWhenItsTaskEnds() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        transport.removalCode = "gameRemoved"
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        let clock = TestClock()
        let visible = Task { await game.refreshWhileVisible(clock: clock) }
        while game.connection != .unavailable { await Task.yield() }
        for _ in 0..<3 {
            while clock.sleepers == 0 { await Task.yield() }
            clock.advance(by: .seconds(2))
        }
        #expect(transport.requests.count == 1, "No poll once the game is unavailable")
        visible.cancel()
        await visible.value
        #expect(game.connection == .checking)
    }

    @Test func moveTappedDuringAnUnchangedPollIsNotLost() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.holdFetch = true
        let polling = Task { await game.refresh(polling: true) }
        while transport.fetchGate == nil { await Task.yield() }
        #expect(game.connection == .current)
        #expect(game.destinations.contains(Square("e4")!))
        let move = Task { await game.move(to: Square("e4")!) }
        await Task.yield()
        transport.body = try fixtureResponse("move-accepted")
        transport.fetchGate?.resume()
        await polling.value
        await move.value
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.count == 1)
        #expect(game.reply?.game.revision == 2)
    }

    @Test func aWrongTurnSeatCannotSelectEvenIfTheReplyContainsMoves() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        response["seat"] = "black"
        var gameSnapshot = try #require(response["game"] as? [String: Any])
        gameSnapshot["seat"] = "black"
        response["game"] = gameSnapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(Square("e2")!)
        #expect(game.selection == nil)
        #expect(game.destinations.isEmpty)
    }

    @Test(arguments: [
        ("4k3/8/8/8/8/8/8/4K2R w K - 0 1", "e1", "g1"),
        ("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", "e5", "d6")
    ])
    func specialMovePreviewsComeFromTheService(fen: String, from: String, to: String) async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        snapshot["fen"] = fen
        snapshot["legalMoves"] = [["from": from, "to": to]]
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(try #require(Square(from)))
        #expect(game.destinations == [try #require(Square(to))])
    }

    @Test func aSnapshotForAnotherMatchCannotBecomeTheConfirmedBoard() async throws {
        var response = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var snapshot = try #require(response["game"] as? [String: Any])
        var match = try #require(snapshot["match"] as? [String: Any])
        match["id"] = "different-match"
        snapshot["match"] = match
        response["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: response))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        #expect(game.reply == nil)
        #expect(game.connection == .disconnected)
    }

    @Test func refreshingAnUnchangedRevisionPreservesAnInProgressSelection() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(Square("e2")!)
        await game.refresh(polling: true)
        #expect(game.selection == Square("e2"))
        #expect(game.destinations.contains(Square("e4")!))
    }

    @Test func failedPendingSaveDoesNotSendTheMove() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        store.failSave = true
        await game.move(to: Square("e4")!)
        #expect(transport.requests.count == 1)
        #expect(store.pending == nil)
        #expect(game.reply?.game.revision == 1)
        #expect(game.connection == .disconnected)
    }

    @Test func lostReplyRetriesTheSameSavedActionAfterReopening() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let first = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await first.refresh()
        first.tap(Square("e2")!)
        transport.failActions = true
        await first.move(to: Square("e4")!)
        #expect(first.reply?.game.revision == 1)
        #expect(first.connection == .disconnected)
        let pending = try #require(store.pending)
        transport.failActions = false
        transport.body = try fixtureResponse("lost-reply-retry")
        let reopened = OnlineGame(service: service, matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await reopened.refresh()
        let sentBodies = transport.requests.filter { $0.httpMethod == "POST" }.compactMap(\.httpBody)
        #expect(sentBodies.count == 2)
        #expect(sentBodies.first == sentBodies.last)
        #expect(store.savedActions.first?.actionId == pending.actionId)
        #expect(store.pending == nil)
        #expect(reopened.reply?.game.revision == 2)
    }

    @Test func promotionCanBeCancelledWithoutSubmitting() async throws {
        var reply = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var snapshot = try #require(reply["game"] as? [String: Any])
        snapshot["fen"] = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        snapshot["legalMoves"] = ["queen", "rook", "bishop", "knight"].map { ["from": "a7", "to": "a8", "promotion": $0] }
        reply["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: reply))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        #expect(game.promotionChoices == [.queen, .rook, .bishop, .knight])
        game.cancelPromotion()
        #expect(game.promotionChoices.isEmpty)
        #expect(store.pending == nil)
        #expect(transport.requests.count == 1)
        #expect(game.position?[Square("a7")!]?.kind == .pawn)
        game.tap(Square("a7")!)
        await game.move(to: Square("a8")!)
        let action = try #require(game.preparePromotion(.knight))
        game.cancelPromotion() // The dialog may dismiss before its async submission starts.
        transport.body = try fixtureResponse("move-accepted")
        await game.submitPreparedPromotion(action)
        #expect(store.savedActions.first?.promotion == "knight")
    }

    /// An empty square, the other pawn that can promote on b8, and the pawn and square being chosen for.
    @Test(arguments: ["e4", "c7", "a7", "b8"])
    func aTapOnTheBoardChangesNothingWhileAPromotionPieceIsChosen(tapped: String) async throws {
        var reply = try #require(JSONSerialization.jsonObject(with: playingReply()) as? [String: Any])
        var snapshot = try #require(reply["game"] as? [String: Any])
        snapshot["fen"] = "1n2k3/P1P5/8/8/8/8/8/4K3 w - - 0 1"
        snapshot["legalMoves"] = ["a7", "c7"].flatMap { from in
            ["queen", "rook", "bishop", "knight"].map { ["from": from, "to": "b8", "promotion": $0] }
        }
        reply["game"] = snapshot
        let transport = OnlineGameTestTransport(body: try JSONSerialization.data(withJSONObject: reply))
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        await game.tapSquare(Square("a7")!)
        await game.tapSquare(Square("b8")!)

        await game.tapSquare(Square(tapped)!)
        #expect(game.promotionTarget == Square("b8"))
        #expect(game.selection == Square("a7"))
        game.cancelPromotion()
        #expect(game.selection == Square("a7"))
        #expect(game.destinations == [Square("b8")!])

        await game.tapSquare(Square("b8")!)
        await game.tapSquare(Square(tapped)!)
        transport.body = try fixtureResponse("move-accepted")
        await game.choosePromotion(.knight)
        #expect(store.savedActions.map(\.from) == ["a7"])
        #expect(store.savedActions.map(\.to) == ["b8"])
        #expect(store.savedActions.map(\.promotion) == ["knight"])
    }

    @Test func staleMoveIsNotRetriedAgainstANewerRevision() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.body = try fixtureResponse("move-accepted")
        transport.rejectActions = true
        await game.move(to: Square("e4")!)
        #expect(store.pending == nil)
        #expect(game.reply?.game.revision == 2)
        #expect(transport.requests.filter { $0.httpMethod == "POST" }.count == 1)
        #expect(game.actionRejected)
    }

    @Test func movingSendsOnlyAStoredIntentAndShowsTheConfirmedReply() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let store = PendingTestStore()
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: store)
        await game.refresh()
        game.tap(Square("e2")!)
        transport.body = try fixtureResponse("move-accepted")
        await game.move(to: Square("e4")!)
        #expect(transport.requests.last?.httpMethod == "POST")
        #expect(store.savedActions.count == 1)
        #expect(store.savedActions.first?.expectedRevision == 1)
        #expect(store.pending == nil)
        #expect(game.reply?.game.revision == 2)
        #expect(game.position?[Square("e4")!]?.kind == .pawn)
    }

    @Test func olderRefreshDoesNotReplaceConfirmedNewerRevision() async throws {
        let transport = OnlineGameTestTransport(body: try fixtureResponse("move-accepted"))
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        transport.body = try playingReply()
        await game.refresh()
        #expect(game.reply?.game.revision == 2)
        #expect(game.position?.sideToMove == .black)
        game.tap(Square("e7")!)
        #expect(game.selection == nil)
    }

    @Test func confirmedOpeningShowsOnlyServerLegalDestinations() async throws {
        let transport = OnlineGameTestTransport(body: try playingReply())
        let game = OnlineGame(service: OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport), matchID: "00000000-0000-4000-8000-000000000201", playerToken: "private-seat", pendingStore: PendingTestStore())
        await game.refresh()
        game.tap(Square("e2")!)
        #expect(game.selection == Square("e2"))
        #expect(game.destinations == Set([Square("e3")!, Square("e4")!]))
        #expect(game.position == .opening)
    }
}

/// The contract's playing snapshot wrapped as a reply from `GET /v1/me/game` (the snapshot itself carries seat).
private func playingReply() throws -> Data {
    let data = try fixtureResponse("lookup-playing")
    let object = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    let game = try #require(object["game"] as? [String: Any])
    let seat = try #require(game["seat"] as? String)
    return try JSONSerialization.data(withJSONObject: ["seat": seat, "game": game])
}

private func fixtureResponse(_ name: String) throws -> Data {
    let url = try #require(Bundle(for: OnlineFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let object = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    return try JSONSerialization.data(withJSONObject: #require(object["response"]))
}
private final class OnlineFixtureBundle: NSObject {}
private final class OnlineGameTestTransport: OnlineTransport {
    var body: Data
    var requests: [URLRequest] = []
    var rejectActions = false
    var removed = false
    var removalCode: String?
    var failActions = false
    var holdFetch = false
    var holdAction = false
    var fetchGate: CheckedContinuation<Void, Never>?
    var actionGate: CheckedContinuation<Void, Never>?
    init(body: Data) { self.body = body }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        requests.append(request)
        if removed || removalCode != nil {
            let body = try JSONSerialization.data(withJSONObject: ["error": removalCode ?? "gameRemoved"])
            return (body, HTTPURLResponse(url: request.url!, statusCode: 410, httpVersion: nil, headerFields: nil)!)
        }
        if failActions && request.httpMethod == "POST" { throw URLError(.timedOut) }
        let captured = body
        if holdFetch && request.httpMethod != "POST" {
            holdFetch = false
            await withCheckedContinuation { fetchGate = $0 }
        }
        if holdAction && request.httpMethod == "POST" {
            holdAction = false
            await withCheckedContinuation { actionGate = $0 }
        }
        let rejected = rejectActions && request.httpMethod == "POST"
        return (rejected ? Data(#"{"error":"staleRevision"}"#.utf8) : captured, HTTPURLResponse(url: request.url!, statusCode: rejected ? 409 : 200, httpVersion: nil, headerFields: nil)!)
    }
}
/// Virtual time: a sleeper wakes only when a test advances the clock past its deadline, or is cancelled.
private nonisolated final class TestClock: Clock {
    nonisolated struct Instant: InstantProtocol {
        let offset: Duration
        func advanced(by duration: Duration) -> Instant { Instant(offset: offset + duration) }
        func duration(to other: Instant) -> Duration { other.offset - offset }
        static func < (lhs: Instant, rhs: Instant) -> Bool { lhs.offset < rhs.offset }
    }
    private nonisolated struct Sleeper { let deadline: Instant; let continuation: CheckedContinuation<Void, any Error> }
    private nonisolated struct State { var now = Instant(offset: .zero); var sleepers: [UUID: Sleeper] = [:] }
    private let state = Mutex(State())
    var now: Instant { state.withLock { $0.now } }
    var minimumResolution: Duration { .zero }
    var sleepers: Int { state.withLock { $0.sleepers.count } }

    func sleep(until deadline: Instant, tolerance: Duration?) async throws {
        let id = UUID()
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, any Error>) in
                let waking: Result<Void, any Error>? = state.withLock {
                    if Task.isCancelled { return .failure(CancellationError()) }
                    if deadline <= $0.now { return .success(()) }
                    $0.sleepers[id] = Sleeper(deadline: deadline, continuation: continuation)
                    return nil
                }
                if let waking { continuation.resume(with: waking) }
            }
        } onCancel: {
            state.withLock { $0.sleepers.removeValue(forKey: id) }?.continuation.resume(throwing: CancellationError())
        }
    }

    func advance(by duration: Duration) {
        let due = state.withLock { state in
            state.now = state.now.advanced(by: duration)
            let due = state.sleepers.filter { $0.value.deadline <= state.now }
            for id in due.keys { state.sleepers[id] = nil }
            return due.values.map(\.continuation)
        }
        for continuation in due { continuation.resume() }
    }
}
private final class PendingTestStore: OnlinePendingStore {
    var pending: OnlineAction?
    var cancellationID: String?
    func cancellation() throws -> String? { cancellationID }
    func saveCancellation(_ id: String) throws { cancellationID = id }
    func clearCancellation() throws { cancellationID = nil }
    var savedActions: [OnlineAction] = []
    var failSave = false
    func load() throws -> OnlineAction? { pending }
    func save(_ action: OnlineAction) throws {
        if failSave { throw URLError(.cannotWriteToFile) }
        savedActions.append(action); pending = action
    }
    func clear(_ action: OnlineAction) throws { if pending == action { pending = nil } }
}
