import Foundation

/// The server is authoritative: snapshots and legal moves are never computed by this client.
struct OnlineSnapshot: Decodable {
    struct Move: Decodable {
        let from: String
        let to: String
        let promotion: String?
    }
    struct Captures: Decodable {
        let white: [String]
        let black: [String]
    }
    struct DoubleOffer: Decodable {
        let offerer: String
        let responder: String
    }
    struct Result: Decodable {
        struct Awards: Decodable {
            let white: Int
            let black: Int
        }
        let winner: String?
        let reason: String
        let awardHalfPoints: Awards
    }
    /// The live automatic decision, as this seat sees it: only its own committed answer, never the other seat's.
    struct AutomaticDecision: Decodable {
        let decisionId: String
        let currentStake: Int
        let proposedStake: Int
        let yourAnswer: String?
    }
    /// The most recent resolved decision, kept on return and replaced by the next one.
    struct AutomaticOutcome: Decodable {
        struct Choices: Decodable {
            let white: String
            let black: String
        }
        let decisionId: String
        let currentStake: Int
        let proposedStake: Int
        let choices: Choices
        let outcome: String
    }
    let id: String
    let revision: Int
    let state: String
    let fen: String?
    let inCheck: Bool?
    let captures: Captures
    let stake: Int
    let nextDoubler: String?
    let pendingDouble: DoubleOffer?
    let result: Result?
    let legalMoves: [Move]
    let pendingAutomatic: AutomaticDecision?
    let automaticOutcome: AutomaticOutcome?
}

struct OnlineGameReply: Decodable {
    let seat: String
    let game: OnlineSnapshot
}

struct OnlineAction: Codable {
    let actionId: String
    let expectedRevision: Int
    let kind: String
    let from: String?
    let to: String?
    let promotion: String?
    /// An automatic answer binds to its decision, not to the revision: the other seat answering first must not
    /// invalidate it.
    var decisionId: String? = nil
    var answer: String? = nil
}

struct OnlineCancellationReply: Decodable {
    let outcome: String
    let seat: String?
    let game: OnlineSnapshot?
}

struct OnlineActionReply: Decodable {
    let seat: String
    let acceptedRevision: Int
    let game: OnlineSnapshot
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

struct OnlineService {
    let baseURL: URL
    let transport: any OnlineTransport

    func matchmake(joinID: String, credential: String, installation: String) async throws -> OnlineGameReply {
        var request = try makeRequest(path: "v1/matchmaking/joins", credential: installation)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(["joinId": joinID, "credential": credential])
        return try await send(request)
    }

    func associate(gameID: String, credential: String, installation: String) async throws -> OnlineGameReply {
        var request = try makeRequest(id: gameID, credential: credential)
        request.url?.append(component: "associate")
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(["installation": installation])
        return try await send(request)
    }

    func cancelWaiting(gameID: String, credential: String, cancelID: String) async throws -> OnlineCancellationReply {
        var request = try makeRequest(id: gameID, credential: credential)
        request.url?.append(component: "cancel-waiting")
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(["cancelId": cancelID])
        return try await send(request)
    }

    func join(invite: String, credential: String) async throws -> OnlineGameReply {
        var request = try makeRequest(path: "v1/game-joins", credential: credential)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(["invite": invite])
        return try await send(request)
    }

    func game(id: String, credential: String?) async throws -> OnlineGameReply {
        let request = try makeRequest(id: id, credential: credential)
        return try await send(request)
    }

    func submit(_ action: OnlineAction, gameID: String, credential: String) async throws -> OnlineActionReply {
        var request = try makeRequest(id: gameID, credential: credential, action: true)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        request.httpBody = try encoder.encode(action)
        return try await send(request)
    }

    private func makeRequest(id: String, credential: String?, action: Bool = false) throws -> URLRequest {
        guard !id.isEmpty, id != ".", id != "..", !id.contains("/"), !id.contains("\\")
        else { throw OnlineServiceError.invalidURL }
        var request = try makeRequest(path: "v1/games", credential: credential)
        var url = request.url!.appending(component: id)
        if action { url.append(component: "actions") }
        request.url = url
        return request
    }

    /// The one check of a server address: HTTPS and a host, with no user, password, query, fragment or path.
    /// Nothing secret is sent to an address that fails it.
    static func accepts(_ address: URL) -> Bool {
        guard let components = URLComponents(url: address, resolvingAgainstBaseURL: false) else { return false }
        return components.scheme?.lowercased() == "https" && components.host != nil
            && components.user == nil && components.password == nil && components.query == nil
            && components.fragment == nil && (components.path.isEmpty || components.path == "/")
    }

    private func makeRequest(path: String, credential: String?) throws -> URLRequest {
        guard Self.accepts(baseURL) else { throw OnlineServiceError.invalidURL }
        var request = URLRequest(url: baseURL.appending(path: path))
        if let credential {
            request.setValue("Bearer \(credential)", forHTTPHeaderField: "Authorization")
        }
        return request
    }

    private func send<Reply: Decodable>(_ request: URLRequest) async throws -> Reply {
        let (data, response) = try await transport.send(request)
        guard response.statusCode == 200 else {
            throw OnlineServiceError.server(status: response.statusCode, code: try? JSONDecoder().decode(OnlineErrorBody.self, from: data).error)
        }
        return try JSONDecoder().decode(Reply.self, from: data)
    }
}
