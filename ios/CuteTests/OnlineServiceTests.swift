import Foundation
import Testing
@testable import Cute

@Suite struct OnlineServiceTests {
    @Test func scriptedMatchmakingRetryComparesJSONMeaningAndAuthentication() async throws {
        let reply = String(decoding: try fixtureResponse("preassigned-seat"), as: UTF8.self)
        for changed in ["none", "joinId", "credential", "installation"] {
            let scripted = OnlineUIJoinTransport(status: 503, reply: reply, failsReads: false,
                                                 removalCode: nil, holdJoin: false, succeedOnRetry: true)
            let transport = ReorderedRetryTransport(wrapped: scripted)
            let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
            await #expect(throws: (any Error).self) {
                _ = try await service.matchmake(joinID: "original", credential: "seat", installation: "install")
            }
            let attempt = {
                try await service.matchmake(joinID: changed == "joinId" ? "changed" : "original",
                                            credential: changed == "credential" ? "changed" : "seat",
                                            installation: changed == "installation" ? "changed" : "install")
            }
            if changed == "none" { _ = try await attempt() }
            else { await #expect(throws: (any Error).self) { _ = try await attempt() } }
        }
    }

    @Test func matchmakingJoinSendsInstallationAndPersistedJoinDetails() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("preassigned-seat"))
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        _ = try await service.matchmake(joinID: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", credential: "seat-secret", installation: "installation-secret")
        #expect(transport.request?.url?.path == "/v1/matchmaking/joins")
        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer installation-secret")
        let body = try #require(transport.request?.httpBody)
        let sent = try #require(JSONSerialization.jsonObject(with: body) as? [String: String])
        #expect(sent == ["joinId": "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", "credential": "seat-secret"])
    }

    @Test func legacyAssociationSendsInstallationUsingExistingSeat() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("preassigned-seat"))
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let reply = try await service.associate(gameID: "game-example", credential: "seat-secret", installation: "installation-secret")
        #expect(reply.game.id == "game-example")
        #expect(transport.request?.url?.path == "/v1/games/game-example/associate")
        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer seat-secret")
        let body = try #require(transport.request?.httpBody)
        let sent = try #require(JSONSerialization.jsonObject(with: body) as? [String: String])
        #expect(sent == ["installation": "installation-secret"])
    }

    @Test func cancellationSendsPersistedIDWithSeatCredential() async throws {
        let transport = RecordingTransport(status: 200, body: Data(#"{"outcome":"cancelled"}"#.utf8))
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let reply = try await service.cancelWaiting(gameID: "game-example", credential: "seat-secret", cancelID: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7")
        #expect(reply.outcome == "cancelled")
        #expect(transport.request?.url?.path == "/v1/games/game-example/cancel-waiting")
        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer seat-secret")
        let body = try #require(transport.request?.httpBody)
        let sent = try #require(JSONSerialization.jsonObject(with: body) as? [String: String])
        #expect(sent == ["cancelId": "8327a1aa-0f32-4ef3-bf91-d21bd80728a7"])
    }

    @Test func joinSendsInviteAndCandidateCredentialToContractEndpoint() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("preassigned-seat"))
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        _ = try await service.join(invite: "private-invite", credential: "candidate-seat")
        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.url?.path == "/v1/game-joins")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer candidate-seat")
        #expect(transport.request?.value(forHTTPHeaderField: "Content-Type") == "application/json")
        let body = try #require(transport.request?.httpBody)
        let sent = try #require(JSONSerialization.jsonObject(with: body) as? [String: String])
        #expect(sent == ["invite": "private-invite"])
    }

    @Test(arguments: ["http://example.test", "https://user:password@example.test", "https://example.test/?x=1", "https://example.test/#fragment", "https://example.test/prefix"])
    func joinRejectsUnsafeEndpointsBeforeSendingSecrets(endpoint: String) async throws {
        let transport = RecordingTransport(status: 200, body: Data())
        let service = OnlineService(baseURL: try #require(URL(string: endpoint)), transport: transport)
        await #expect(throws: OnlineServiceError.self) {
            _ = try await service.join(invite: "private-invite", credential: "candidate-seat")
        }
        #expect(transport.request == nil)
    }

    @Test(arguments: ["https://user:password@example.test", "https://example.test/?x=1", "https://example.test/#fragment", "https://example.test/prefix"])
    func unsafeEndpointIsRejectedBeforeSendingCredentials(endpoint: String) async throws {
        let transport = RecordingTransport(status: 200, body: Data())
        let service = OnlineService(baseURL: try #require(URL(string: endpoint)), transport: transport)
        await #expect(throws: OnlineServiceError.self) {
            _ = try await service.game(id: "game-example", credential: "private-seat")
        }
        #expect(transport.request == nil)
    }

    @Test func unauthenticatedProbeSendsNoAuthorizationAndReportsRejection() async throws {
        let transport = RecordingTransport(status: 401, body: Data(#"{"error":"invalidCredential"}"#.utf8))
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        do {
            _ = try await service.game(id: "game-example", credential: nil)
            Issue.record("Missing credentials must not be reported as authenticated")
        } catch OnlineServiceError.server(let status, let code) {
            #expect(status == 401)
            #expect(code == "invalidCredential")
        }
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == nil)
    }

    @Test func retriesPreserveTheSameActionAndCanReturnItsReceipt() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("lost-reply-retry"))
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let action = OnlineAction(actionId: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", expectedRevision: 0, kind: "move", from: "e2", to: "e4", promotion: nil)
        let first = try await service.submit(action, gameID: "game-example", credential: "private-seat")
        let firstBody = try #require(transport.request?.httpBody)
        let retry = try await service.submit(action, gameID: "game-example", credential: "private-seat")
        #expect(transport.request?.httpBody == firstBody)
        #expect(first.acceptedRevision == retry.acceptedRevision)
        #expect(retry.acceptedRevision == 1)
    }

    @Test func cleartextServiceIsRejectedBeforeSendingCredentials() async throws {
        let transport = RecordingTransport(status: 200, body: Data())
        let service = OnlineService(baseURL: URL(string: "http://example.test")!, transport: transport)
        await #expect(throws: OnlineServiceError.self) {
            _ = try await service.game(id: "game-example", credential: "private-seat")
        }
        #expect(transport.request == nil)
    }

    @Test(arguments: [("wrong-seat", 422, "actionNotAllowed"), ("stale-revision", 409, "staleRevision")])
    func rejectedActionsExposeTheContractError(name: String, status: Int, code: String) async throws {
        let transport = RecordingTransport(status: status, body: try fixtureResponse(name))
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let action = OnlineAction(actionId: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", expectedRevision: 0, kind: "move", from: "e2", to: "e4", promotion: nil)
        do {
            _ = try await service.submit(action, gameID: "game-example", credential: "private-seat")
            Issue.record("A rejected action must not be reported as accepted")
        } catch OnlineServiceError.server(let actualStatus, let actualCode) {
            #expect(actualStatus == status)
            #expect(actualCode == code)
        }
    }

    @Test func actionSendsOriginalRevisionAndReturnsAcceptedRevision() async throws {
        let fixture = try fixtureResponse("move-accepted")
        let transport = RecordingTransport(status: 200, body: fixture)
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)
        let action = OnlineAction(actionId: "8327a1aa-0f32-4ef3-bf91-d21bd80728a7", expectedRevision: 0, kind: "move", from: "e2", to: "e4", promotion: nil)

        let reply = try await service.submit(action, gameID: "game-example", credential: "private-seat")

        #expect(transport.request?.httpMethod == "POST")
        #expect(transport.request?.url?.path == "/v1/games/game-example/actions")
        #expect(transport.request?.value(forHTTPHeaderField: "Content-Type") == "application/json")
        let body = try #require(transport.request?.httpBody)
        let sent = try #require(JSONSerialization.jsonObject(with: body) as? NSDictionary)
        let expected = try fixtureRequestBody("move-accepted")
        #expect(sent == expected)
        #expect(reply.acceptedRevision == 1)
        #expect(reply.game.revision == 1)
    }

    @Test func anAcceptedJoinGivesTheSeatThePendingJoinAskedFor() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("preassigned-seat"))
        let route = HTTPOnlineServiceRoute(transport: transport)
        let endpoint = try #require(URL(string: "https://example.test"))
        let result = await route.join(OnlinePendingJoin(endpoint: endpoint, invite: "private-invite", credential: "candidate-seat"))
        guard case .joined(let seat, let reply) = result else {
            Issue.record("A 200 reply to a join must be reported as joined")
            return
        }
        #expect(seat == OnlineSeat(endpoint: endpoint, gameID: "game-example", credential: "candidate-seat"))
        #expect(reply.game.id == "game-example")
        #expect(transport.request?.url?.path == "/v1/game-joins")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer candidate-seat")
    }

    @Test(arguments: [(403, "inviteUnavailable", "refused"), (410, "gameRemoved", "removed"),
                      (403, "gameRemoved", "no answer"), (410, "inviteUnavailable", "no answer"),
                      (429, "rateLimited", "no answer"), (503, "inviteUnavailable", "no answer")])
    func aJoinsAnswerIsReadFromTheContractsStatusAndError(status: Int, code: String, expected: String) async throws {
        let transport = RecordingTransport(status: status, body: Data(#"{"error":"\#(code)"}"#.utf8))
        let route = HTTPOnlineServiceRoute(transport: transport)
        let endpoint = try #require(URL(string: "https://example.test"))
        let result = await route.join(OnlinePendingJoin(endpoint: endpoint, invite: "private-invite", credential: "candidate-seat"))
        #expect(name(result) == expected)
    }

    @Test func aJoinToAnUnsafeAddressIsNotSentAndHasNoAnswer() async throws {
        let transport = RecordingTransport(status: 200, body: try fixtureResponse("preassigned-seat"))
        let route = HTTPOnlineServiceRoute(transport: transport)
        let endpoint = try #require(URL(string: "http://example.test"))
        let result = await route.join(OnlinePendingJoin(endpoint: endpoint, invite: "private-invite", credential: "candidate-seat"))
        #expect(name(result) == "no answer")
        #expect(transport.request == nil)
    }

    @Test func authenticatedReadUsesContractAndReturnsConfirmedOpening() async throws {
        let fixture = try fixtureResponse("preassigned-seat")
        let transport = RecordingTransport(status: 200, body: fixture)
        let service = OnlineService(baseURL: URL(string: "https://example.test")!, transport: transport)

        let reply = try await service.game(id: "game-example", credential: "private-seat")

        #expect(transport.request?.httpMethod == "GET")
        #expect(transport.request?.url?.path == "/v1/games/game-example")
        #expect(transport.request?.value(forHTTPHeaderField: "Authorization") == "Bearer private-seat")
        #expect(reply.seat == "white")
        #expect(reply.game.revision == 0)
        #expect(reply.game.stake == 1)
        #expect(reply.game.captures.white.isEmpty)
        #expect(reply.game.captures.black.isEmpty)
        #expect(reply.game.pendingDouble == nil)
        #expect(reply.game.result == nil)
        #expect(reply.game.fen == "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
        #expect(reply.game.legalMoves.contains { $0.from == "e2" && $0.to == "e4" })
    }
}

private func name(_ result: OnlineJoinResult) -> String {
    switch result {
    case .joined: "joined"
    case .refused: "refused"
    case .removed: "removed"
    case .expired: "expired"

    case .noAnswer: "no answer"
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

/// Forces the same JSON fields into opposite wire orders on successive sends.
private final class ReorderedRetryTransport: OnlineTransport {
    let wrapped: OnlineUIJoinTransport
    private var count = 0
    init(wrapped: OnlineUIJoinTransport) { self.wrapped = wrapped }
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        count += 1
        var request = request
        let body = try #require(request.httpBody)
        let fields = try #require(JSONSerialization.jsonObject(with: body) as? [String: String])
        let ordered = count == 1 ? ["joinId", "credential"] : ["credential", "joinId"]
        let encoded = try ordered.map { key in
            let value = try #require(fields[key])
            let pair = try JSONSerialization.data(withJSONObject: [key: value], options: [.fragmentsAllowed])
            return String(decoding: pair.dropFirst().dropLast(), as: UTF8.self)
        }.joined(separator: ",")
        request.httpBody = Data("{\(encoded)}".utf8)
        return try await wrapped.send(request)
    }
}
