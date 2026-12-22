import Foundation
import Testing
@testable import Cute

/// The iOS client against the shared contract (server/contract/openapi.json, version 5.0.0) and its fixtures.
@Suite struct OnlineServiceTests {
    private let endpoint = URL(string: "https://example.test")!

    @Test func sessionExchangeSendsTheContractBodyWithoutAuthorization() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("session-created"))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        let reply = try await service.createSession(idToken: "google-id-token-example", nonce: "nonce-example")
        #expect(reply.playerToken == "player-token-example")
        #expect(reply.player.name == nil)
        #expect(reply.suggestedName == "Ada")
        #expect(reply.game == nil)
        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.url?.path == "/v1/sessions")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == nil)
        #expect(try fixtureRequestBody("session-created") == jsonObject(transport.request?.httpBody))
    }

    @Test func sessionRetryAndInvalidCredentialFollowTheContract() async throws {
        let retry = RecordingTransport(status: 200, body: try fixtureResponse("session-retry"))
        let first = try await OnlineService(baseURL: endpoint, transport: retry)
            .createSession(idToken: "google-id-token-example", nonce: "nonce-example")
        #expect(first.playerToken == "player-token-example")

        let invalid = RecordingTransport(status: 401, body: try fixtureResponse("session-invalid-credential"))
        await #expect(throws: (any Error).self) {
            _ = try await OnlineService(baseURL: endpoint, transport: invalid)
                .createSession(idToken: "invalid-google-id-token", nonce: "nonce-invalid")
        }
    }

    @Test func signOutIsABearerDeleteThatAccepts204AndRepeat() async throws {
        for name in ["sign-out", "sign-out-repeat"] {
            let transport = RecordingTransport(status: 204, body: Data())
            let service = OnlineService(baseURL: endpoint, transport: transport)
            try await service.signOut(playerToken: "player-token-example")
            #expect(transport.request?.httpMethod == "DELETE")
            #expect(transport.request?.url?.path == "/v1/session")
            #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer player-token-example")
        }
    }

    @Test func lookupTranslatesAbsentPlayingWaitingBetweenGamesAndRemovedReplies() async throws {
        let absent = try await lookup("lookup-absent")
        #expect(absent == nil)
        for name in ["lookup-playing", "lookup-waiting", "lookup-between-games"] {
            let snapshot = try #require(try await lookup(name))
            #expect(snapshot.names.white == "Ada")
        }
        let finished = try #require(try await lookup("lookup-between-games"))
        #expect(finished.state == .betweenGames)
        #expect(finished.names.black == "Grace")
        let waiting = try #require(try await lookup("lookup-waiting"))
        #expect(waiting.state == .waiting)
        #expect(waiting.names.black == nil)

        let transport = RecordingTransport(status: 410, body: try fixtureResponse("lookup-removed"))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        do {
            _ = try await service.lookupGame(playerToken: "player-token-example")
            Issue.record("A removed game is not confirmed absence")
        } catch OnlineServiceError.server(let status, let code) {
            #expect(status == 410)
            #expect(code == "gameRemoved")
        }
        #expect(transport.request?.httpMethod == "GET")
        #expect(transport.request?.url?.path == "/v1/me/game")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer player-token-example")
    }

    @MainActor @Test func aConcededMatchKeepsItsBoardWithoutAGameResultOrTurn() async throws {
        let game = try #require(try await lookup("lookup-match-over"))
        #expect(game.position == .opening)
        #expect(game.result == nil)
        #expect(game.award == nil)
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("lookup-match-over"))
        let board = OnlineGame(service: OnlineService(baseURL: endpoint, transport: transport),
                               matchID: game.match.id, playerToken: "player-token-example",
                               pendingStore: ScreenPendingStore(), initialReply: OnlineGameReply(seat: game.seat, game: game))
        await board.refresh()
        #expect(board.clock(on: .white)?.look == .plain && board.clock(on: .black)?.look == .plain, "No turn on a conceded match")
        #expect(board.bandAbove.headline == "You won by concession")
        #expect(board.bandAbove.eyebrow == nil, "No Game over and no game award by concession")
    }

    @Test func saveNameSendsTheRawEnteredTextAndReadsTheContractsErrors() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("name-accepted"))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        let reply = try await service.saveName("  Ada  ", playerToken: "player-token-example")
        #expect(reply.player.name == "Ada")
        #expect(reply.game == nil)
        #expect(transport.request?.httpMethod == "PUT")
        #expect(transport.request?.url?.path == "/v1/me/name")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer player-token-example")
        #expect(try fixtureRequestBody("name-accepted") == jsonObject(transport.request?.httpBody))

        for (fixture, status, code) in [("name-taken", 409, "nameTaken"), ("name-invalid", 422, "invalidName")] {
            let failing = RecordingTransport(status: status, body: try fixtureResponse(fixture))
            do {
                _ = try await OnlineService(baseURL: endpoint, transport: failing)
                    .saveName("Ada 😀", playerToken: "player-token-example")
                Issue.record("A rejected name is not saved")
            } catch OnlineServiceError.server(let actualStatus, let actualCode) {
                #expect(actualStatus == status)
                #expect(actualCode == code)
            }
        }
    }

    @Test(arguments: [
        ("join-waiting", OnlineSnapshot.State.waiting, 15),
        ("join-matched", .playing, 15),
        ("join-seven-waiting", .waiting, 7),
        ("join-seven-retry", .waiting, 7),
        ("join-seven-matched", .playing, 7),
        ("join-one-waiting", .waiting, 1),
        ("join-one-matched", .playing, 1),
    ])
    func joinSendsThePersistedJoinIDAndChosenTargetAndReadsItsReply(fixture: String, state: OnlineSnapshot.State,
                                                                    target: Int) async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse(fixture))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        let joinID = try #require(try fixtureRequestBody(fixture)["joinId"] as? String)
        let reply = try await service.join(joinID: joinID, target: try #require(OnlineTarget(rawValue: target)),
                                           playerToken: "player-token-example")
        #expect(reply.game.state == state)
        #expect(reply.game.match.target == target)
        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.url?.path == "/v1/me/joins")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer player-token-example")
        #expect(try fixtureRequestBody(fixture) == jsonObject(transport.request?.httpBody))
    }

    @Test(arguments: [(400, "invalidRequest"), (409, "activeGame"), (409, "joinIdReused"),
                      (410, "gameExpired"), (410, "gameRemoved"), (422, "actionNotAllowed")])
    func joinReportsTheContractsRefusals(status: Int, code: String) async throws {
        let transport = RecordingTransport(status: status, body: Data(#"{"error":"\#(code)"}"#.utf8))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        do {
            _ = try await service.join(joinID: "00000000-0000-4000-8000-000000000001", target: .seven,
                                       playerToken: "player-token-example")
            Issue.record("A refused join is not a joined game")
        } catch OnlineServiceError.server(let actualStatus, let actualCode) {
            #expect(actualStatus == status)
            #expect(actualCode == code)
        }
    }

    @Test func cancellationSendsThePersistedIDAndReadsCancelledOrMatched() async throws {
        let cancelled = RecordingTransport(status: 200, body: try fixtureResponse("cancel-waiting"))
        let reply = try await OnlineService(baseURL: endpoint, transport: cancelled)
            .cancelWaiting(cancelID: "00000000-0000-4000-8000-000000000004", playerToken: "player-token-example")
        #expect(reply.outcome == "cancelled")
        #expect(reply.game == nil)
        #expect(cancelled.request?.httpMethod == "POST")
        #expect(cancelled.request?.url?.path == "/v1/me/cancel-waiting")
        #expect(cancelled.request?.value(forHTTPHeaderField: "Authorization") == "Bearer player-token-example")
        #expect(try fixtureRequestBody("cancel-waiting") == jsonObject(cancelled.request?.httpBody))

        let matched = RecordingTransport(status: 200, body: try fixtureResponse("cancel-matched"))
        let matchedReply = try await OnlineService(baseURL: endpoint, transport: matched)
            .cancelWaiting(cancelID: "00000000-0000-4000-8000-000000000003", playerToken: "player-token-example")
        #expect(matchedReply.outcome == "matched")
        #expect(matchedReply.game?.state == .playing)
    }

    @Test func actionSendsOriginalRevisionToTheMeRouteAndReturnsAcceptedRevision() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("move-accepted"))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        let action = OnlineAction(actionId: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 1,
                                  kind: "move", from: "e2", to: "e4", promotion: nil)
        let reply = try await service.submit(action, playerToken: "player-token-example")
        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.url?.path == "/v1/me/game/actions")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer player-token-example")
        #expect(try fixtureRequestBody("move-accepted") == jsonObject(transport.request?.httpBody))
        #expect(reply.acceptedRevision == 2)
        #expect(reply.game.revision == 2)
    }

    @Test func retriesPreserveTheSameActionAndCanReturnItsReceipt() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("lost-reply-retry"))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        let action = OnlineAction(actionId: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 1,
                                  kind: "move", from: "e2", to: "e4", promotion: nil)
        let first = try await service.submit(action, playerToken: "player-token-example")
        let firstBody = try #require(transport.request?.httpBody)
        let retry = try await service.submit(action, playerToken: "player-token-example")
        #expect(transport.request?.httpBody == firstBody)
        #expect(first.acceptedRevision == retry.acceptedRevision)
        #expect(retry.acceptedRevision == 2)
    }

    @Test(arguments: [("wrong-seat", 422, "actionNotAllowed"), ("stale-revision", 409, "staleRevision"),
                      ("automatic-answer-locked", 422, "actionNotAllowed"), ("automatic-old-decision", 409, "staleRevision")])
    func rejectedActionsExposeTheContractError(name: String, status: Int, code: String) async throws {
        let transport = RecordingTransport(status: status, body: try fixtureResponse(name))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        let action = OnlineAction(actionId: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 1,
                                  kind: "move", from: "e2", to: "e4", promotion: nil)
        do {
            _ = try await service.submit(action, playerToken: "player-token-example")
            Issue.record("A rejected action must not be reported as accepted")
        } catch OnlineServiceError.server(let actualStatus, let actualCode) {
            #expect(actualStatus == status)
            #expect(actualCode == code)
        }
    }

    @Test(arguments: ["http://example.test", "https://user:password@example.test", "https://example.test/?x=1",
                      "https://example.test/#fragment", "https://example.test/prefix"])
    func unsafeEndpointsAreRejectedBeforeSendingSecrets(endpoint: String) async throws {
        let transport = RecordingTransport(status: 200, body: Data())
        let service = OnlineService(baseURL: try #require(URL(string: endpoint)), transport: transport)
        await #expect(throws: OnlineServiceError.self) {
            _ = try await service.lookupGame(playerToken: "private-player-token")
        }
        await #expect(throws: OnlineServiceError.self) {
            _ = try await service.createSession(idToken: "private-id-token", nonce: "nonce")
        }
        #expect(transport.request == nil)
    }

    @Test func anOrdinaryActionCarriesNoDecisionFields() throws {
        let action = OnlineAction(actionId: "0f0f7a3c-0d7a-4f0e-9a3c-1c0a5c4a1b11", gameId: "00000000-0000-4000-8000-000000000101", expectedRevision: 10,
                                  kind: "move", from: "f1", to: "e2", promotion: nil)
        let sent = try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(action)) as? [String: Any])
        #expect(Set(sent.keys) == ["actionId", "gameId", "expectedRevision", "kind", "from", "to"])
    }

    private func lookup(_ name: String) async throws -> OnlineSnapshot? {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse(name))
        let service = OnlineService(baseURL: endpoint, transport: transport)
        return try await service.lookupGame(playerToken: "player-token-example")
    }
}

private func fixtureResponse(_ name: String) throws -> Data {
    let url = try #require(Bundle(for: FixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    return try JSONSerialization.data(withJSONObject: #require(fixture["response"]))
}

private func fixtureRequestBody(_ name: String) throws -> NSDictionary {
    let url = try #require(Bundle(for: FixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    let request = try #require(fixture["request"] as? [String: Any])
    return try #require(request["body"] as? NSDictionary)
}

private func jsonObject(_ data: Data?) throws -> NSDictionary {
    let body = try #require(data)
    return try #require(JSONSerialization.jsonObject(with: body) as? NSDictionary)
}

private final class FixtureBundle: NSObject {}

private final class RecordingTransport: OnlineTransport {
    var request: URLRequest?
    let status: Int
    let body: Data
    init(status: Int, body: Data) { self.status = status; self.body = body }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        self.request = request
        return (body, HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
}
