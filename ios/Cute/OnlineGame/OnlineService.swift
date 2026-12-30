import Foundation

struct OnlineAction: Codable, Equatable {
    /// What an action asks for, as the service names it.
    enum Kind {
        static let move = "move"
        static let offerDouble = "offerDouble", take = "take", decline = "decline", answerAutomatic = "answerAutomatic"
        static let offerDraw = "offerDraw", acceptDraw = "acceptDraw", declineDraw = "declineDraw"
        static let resign = "resign", nextGame = "nextGame", leaveMatch = "leaveMatch"
    }

    let actionId: String
    let gameId: String
    let expectedRevision: Int
    /// One of `Kind`.
    let kind: String
    let from: String?
    let to: String?
    let promotion: String?
    /// An automatic answer binds to its decision, not to the revision: the other seat answering first must not
    /// invalidate it.
    var decisionId: String? = nil
    var answer: String? = nil
    /// A draw answer binds to its offer, not to the revision: the offerer moving first must not invalidate it.
    var offerId: String? = nil
}

protocol OnlineTransport {
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse)
}

private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    nonisolated func urlSession(_ session: URLSession, task: URLSessionTask,
                                willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
                                completionHandler: @escaping @Sendable (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct URLSessionOnlineTransport: OnlineTransport {
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.urlCache = nil
        configuration.urlCredentialStorage = nil
        let session = URLSession(configuration: configuration, delegate: NoRedirects(), delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        let (data, response) = try await session.data(for: request)
        guard let response = response as? HTTPURLResponse else { throw OnlineServiceError.invalidResponse }
        return (data, response)
    }
}

private struct OnlineErrorBody: Decodable { let error: String }

enum OnlineServiceError: Error {
    case invalidURL
    case invalidResponse
    case server(status: Int, code: String?)
}

/// The HTTPS routes of the shared contract (server/contract/openapi.json). One credential type:
/// the Player token from `POST /v1/sessions`.
struct OnlineService {
    let baseURL: URL
    let transport: any OnlineTransport

    func createSession(idToken: String, nonce: String) async throws -> OnlineSessionReply {
        var request = try makeRequest(path: "v1/sessions", method: "POST")
        request.httpBody = try encode(["idToken": idToken, "nonce": nonce])
        return try await send(request)
    }

    /// Best-effort sign-out; the contract always answers 204, even for a dead or missing token.
    func signOut(playerToken: String) async throws {
        var request = try makeRequest(path: "v1/session", method: "DELETE", playerToken: playerToken)
        request.httpBody = nil
        let (_, response) = try await transport.send(request)
        guard response.statusCode == 204 else {
            throw OnlineServiceError.server(status: response.statusCode, code: nil)
        }
    }

    func lookupGame(playerToken: String) async throws -> OnlineSnapshot? {
        let request = try makeRequest(path: "v1/me/game", method: "GET", playerToken: playerToken)
        let reply: OnlineGameLookup = try await send(request)
        return reply.game
    }

    func saveName(_ name: String, playerToken: String) async throws -> OnlineNameReply {
        var request = try makeRequest(path: "v1/me/name", method: "PUT", playerToken: playerToken)
        request.httpBody = try encode(["name": name])
        return try await send(request)
    }

    func join(joinID: String, target: OnlineTarget, playerToken: String) async throws -> OnlineGameReply {
        struct Body: Encodable {
            let joinId: String
            let target: Int
        }
        var request = try makeRequest(path: "v1/me/joins", method: "POST", playerToken: playerToken)
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        request.httpBody = try encoder.encode(Body(joinId: joinID, target: target.rawValue))
        return try await send(request)
    }

    func cancelWaiting(cancelID: String, playerToken: String) async throws -> OnlineCancellationReply {
        var request = try makeRequest(path: "v1/me/cancel-waiting", method: "POST", playerToken: playerToken)
        request.httpBody = try encode(["cancelId": cancelID])
        return try await send(request)
    }

    func submit(_ action: OnlineAction, playerToken: String) async throws -> OnlineActionReply {
        var request = try makeRequest(path: "v1/me/game/actions", method: "POST", playerToken: playerToken)
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        request.httpBody = try encoder.encode(action)
        return try await send(request)
    }

    /// The one check of a server address: HTTPS and a host, with no user, password, query, fragment or path.
    /// Nothing secret is sent to an address that fails it.
    static func accepts(_ address: URL) -> Bool {
        guard let components = URLComponents(url: address, resolvingAgainstBaseURL: false) else { return false }
        return components.scheme?.lowercased() == "https" && components.host != nil
            && components.user == nil && components.password == nil && components.query == nil
            && components.fragment == nil && (components.path.isEmpty || components.path == "/")
    }

    private func encode(_ body: [String: String]) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        return try encoder.encode(body)
    }

    private func makeRequest(path: String, method: String, playerToken: String? = nil) throws -> URLRequest {
        guard Self.accepts(baseURL) else { throw OnlineServiceError.invalidURL }
        var request = URLRequest(url: baseURL.appending(path: path))
        request.httpMethod = method
        if let playerToken {
            request.setValue("Bearer \(playerToken)", forHTTPHeaderField: "Authorization")
        }
        if method == "POST" || method == "PUT" {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        return request
    }

    private func send<Reply: Decodable>(_ request: URLRequest) async throws -> Reply {
        let (data, response) = try await transport.send(request)
        guard response.statusCode == 200 else {
            throw OnlineServiceError.server(status: response.statusCode,
                                            code: try? JSONDecoder().decode(OnlineErrorBody.self, from: data).error)
        }
        return try JSONDecoder().decode(Reply.self, from: data)
    }
}
