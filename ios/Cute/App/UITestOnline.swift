#if DEBUG
import Foundation
import Security

extension UITestHarness {
    /// Debug builds only: chooses the online adapters `CuteApp` passes to `OnlineAccess`, from the launch
    /// environment. A UI test can give its scenario a Keychain account of its own, a saved sign-in with a
    /// scripted game, a scripted Google sign-in, a scripted answer to each contract route, a failing save and
    /// a server address. Release builds contain none of this.
    struct Online {
        /// The scenario's own Keychain account, in place of the app's.
        static let accountKey = "CUTE_UITEST_ONLINE_ACCOUNT"
        /// A game snapshot reply as JSON. The scenario starts with a saved sign-in holding a Seat in that game.
        static let replyKey = "CUTE_UITEST_ONLINE_REPLY"
        /// With `replyKey`: the reply to an action, whose game becomes the current state.
        static let moveReplyKey = "CUTE_UITEST_ONLINE_MOVE_REPLY"
        /// With `replyKey`: a JSON object mapping an action kind to its accepted reply, superseding
        /// `moveReplyKey` for those kinds so one scenario can drive several actions.
        static let actionRepliesKey = "CUTE_UITEST_ONLINE_ACTION_REPLIES"
        /// A JSON array of action kinds the service rejects with `409 staleRevision`.
        static let rejectActionsKey = "CUTE_UITEST_ONLINE_REJECT_ACTIONS"
        /// With `rejectActionsKey`: the confirmed lookup reply after a rejection.
        static let afterRejectReplyKey = "CUTE_UITEST_ONLINE_AFTER_REJECT_REPLY"
        /// With `replyKey`: the game's state from the third lookup onwards, or "offline" when those lookups fail as if
        /// offline.
        static let pollReplyKey = "CUTE_UITEST_ONLINE_POLL_REPLY"
        /// With `pollReplyKey`, a number: how many lookups answer with `replyKey` first, two by default.
        static let pollAfterLookupsKey = "CUTE_UITEST_ONLINE_POLL_AFTER_LOOKUPS"
        /// With `replyKey`, "1"/"removed"/"expired"/"cancelled": the service says the game is gone.
        static let gameRemovedKey = "CUTE_UITEST_ONLINE_GAME_REMOVED"
        /// "rejected": the service refuses every action as stale; "offline": every action fails as if offline.
        static let actionResultKey = "CUTE_UITEST_ONLINE_ACTION_RESULT"
        /// With `moveReplyKey`, "1": the reply to an action takes eight seconds.
        static let holdActionKey = "CUTE_UITEST_HOLD_ACTION"
        /// "1": any authenticated route confirms the saved sign-in is invalid.
        static let invalidSignInKey = "CUTE_UITEST_ONLINE_INVALID_SIGN_IN"
        /// "1": game lookups fail as if offline.
        static let lookupFailKey = "CUTE_UITEST_ONLINE_LOOKUP_FAIL"
        /// "1": only the next game lookup fails, as if offline; the following one succeeds.
        static let lookupFailOnceKey = "CUTE_UITEST_ONLINE_LOOKUP_FAIL_ONCE"
        /// "1": seed a saved sign-in with a confirmed name and no game.
        static let seedSignInKey = "CUTE_UITEST_ONLINE_SEED_SIGN_IN"
        /// A real, confirmed Player token from the disposable service, with its name. Do not script HTTP.
        static let servicePlayerTokenKey = "CUTE_UITEST_SERVICE_PLAYER_TOKEN"
        static let servicePlayerNameKey = "CUTE_UITEST_SERVICE_PLAYER_NAME"
        /// The saved Player's confirmed name, "Ada" when absent.
        static let seedNameKey = "CUTE_UITEST_ONLINE_SEED_NAME"
        /// "cancel", "fail" or "hold" (succeeds after 30 seconds) for the scripted Google sign-in; success otherwise.
        static let googleResultKey = "CUTE_UITEST_ONLINE_GOOGLE"
        /// The reply to `POST /v1/sessions`, or its non-200 status.
        static let sessionReplyKey = "CUTE_UITEST_ONLINE_SESSION_REPLY"
        static let sessionStatusKey = "CUTE_UITEST_ONLINE_SESSION_STATUS"
        /// The HTTP status the service answers a join with, instead of the network.
        static let joinStatusKey = "CUTE_UITEST_ONLINE_JOIN_STATUS"
        /// With a numeric target: a join whose body names another target fails as if the service refused it.
        static let joinExpectTargetKey = "CUTE_UITEST_ONLINE_JOIN_EXPECT_TARGET"
        /// Test-only key for remembering the first join ID across relaunch; on recovery only that ID has expired.
        static let expiredJoinReceiptKey = "CUTE_UITEST_ONLINE_EXPIRED_JOIN_RECEIPT"
        /// With `joinStatusKey` 200: the join reply, a `SeatGame`.
        static let joinReplyKey = "CUTE_UITEST_ONLINE_JOIN_REPLY"
        /// With `joinStatusKey` 200, "1": lookups of the joined game fail as if offline.
        static let getFailKey = "CUTE_UITEST_ONLINE_GET_FAIL"
        /// "1": the service sign-out request fails as if offline; local sign-out still happens.
        static let signOutFailKey = "CUTE_UITEST_ONLINE_SIGN_OUT_FAIL"
        /// "1": saving a Pending join fails.
        static let joinSaveFailKey = "CUTE_UITEST_ONLINE_JOIN_SAVE_FAIL"
        /// The server address a new sign-in and join are sent to.
        static let endpointKey = "CUTE_UITEST_ONLINE_ENDPOINT"
        /// The HTTP status the service answers a name save with (409, 422, 503), instead of 200.
        static let nameStatusKey = "CUTE_UITEST_ONLINE_NAME_STATUS"
        /// The outcome of a waiting cancellation: "cancelled" or "matched".
        static let cancelKey = "CUTE_UITEST_ONLINE_CANCEL"

        static let scriptedEndpoint = URL(string: "https://example.test")!

        let environment: [String: String]

        private var usesScriptedService: Bool {
            let keys = [Self.replyKey, Self.moveReplyKey, Self.actionRepliesKey, Self.rejectActionsKey,
                        Self.afterRejectReplyKey, Self.pollReplyKey, Self.gameRemovedKey,
                        Self.holdActionKey, Self.invalidSignInKey, Self.lookupFailKey, Self.lookupFailOnceKey,
                        Self.seedSignInKey, Self.seedNameKey, Self.googleResultKey, Self.sessionReplyKey,
                        Self.sessionStatusKey, Self.joinStatusKey, Self.joinExpectTargetKey, Self.joinReplyKey, Self.getFailKey,
                        Self.signOutFailKey, Self.joinSaveFailKey, Self.nameStatusKey,
                        Self.cancelKey, Self.actionResultKey, "CUTE_UITEST_HOLD_JOIN", "CUTE_UITEST_JOIN_RETRY_SUCCEEDS"]
            return keys.contains { environment[$0] != nil }
        }

        private var endpoint: URL? {
            if let raw = environment[Self.endpointKey] {
                return URL(string: raw)
            }
            return usesScriptedService ? Self.scriptedEndpoint : nil
        }

        private var wantsSavedSignIn: Bool {
            environment[Self.replyKey] != nil || environment[Self.joinStatusKey] != nil
                || environment[Self.seedSignInKey] == "1" || environment[Self.invalidSignInKey] == "1"
                || environment[Self.lookupFailKey] == "1" || environment[Self.lookupFailOnceKey] == "1"
        }

        func makeStore() -> any OnlinePlayerStore {
            let store = KeychainOnlinePlayerStore(account: environment[Self.accountKey] ?? "online-playtest")
            if let endpoint, (try? store.signIn()) == nil {
                if let token = environment[Self.servicePlayerTokenKey], let name = environment[Self.servicePlayerNameKey] {
                    try? store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: token, playerKey: name, name: name))
                } else if wantsSavedSignIn {
                    try? store.saveSignIn(OnlineSignIn(endpoint: endpoint, playerToken: "test-player-token",
                                                       playerKey: "fixture-player",
                                                       name: environment[Self.seedNameKey] ?? "Ada"))
                }
            }
            return environment[Self.joinSaveFailKey] == "1" ? OnlineUIJoinSaveFailingStore(wrapped: store) : store
        }

        func makeTransport() -> any OnlineTransport {
            if usesScriptedService || environment[Self.replyKey] != nil {
                return OnlineUITestTransport(environment: environment)
            }
            return URLSessionOnlineTransport()
        }

        func makeAddress(bundle: Bundle = .main) -> any OnlineServerAddress {
            if environment[Self.endpointKey] != nil || usesScriptedService {
                return OnlineUITestAddress(given: endpoint)
            }
            return ConfiguredOnlineServerAddress(bundle: bundle)
        }

        func makeGoogleSignIn() -> any GoogleSignInProvider {
            if usesScriptedService {
                return UITestGoogleSignIn(result: environment[Self.googleResultKey] ?? "success")
            }
            return SystemGoogleSignInProvider()
        }
    }
}

private struct OnlineUITestAddress: OnlineServerAddress {
    let given: URL?
    func current() -> URL? { given }
}

private struct UITestGoogleSignIn: GoogleSignInProvider {
    let result: String

    func signIn(nonce: String) async throws -> String {
        switch result {
        case "cancel": throw GoogleSignInError.cancelled
        case "fail": throw GoogleSignInError.failed
        case "hold":
            try await Task.sleep(for: .seconds(30))
            return Self.token(nonce: nonce)
        default: return Self.token(nonce: nonce)
        }
    }

    func signOut() {}

    /// A test-only shape with the Google subject and nonce claims the app reads; the service never sees it here.
    static func token(nonce: String) -> String {
        func encode(_ object: [String: String]) -> String {
            let data = try! JSONSerialization.data(withJSONObject: object)
            return data.base64EncodedString()
                .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
                .replacingOccurrences(of: "=", with: "")
        }
        return "\(encode(["alg": "RS256"])).\(encode(["sub": "fixture-player", "nonce": nonce])).test-signature"
    }
}

final class OnlineUITestTransport: OnlineTransport {
    private let environment: [String: String]
    private var current: [String: Any]?
    private var currentSeat: String
    private var lookupCount = 0
    private var joinCount = 0
    private var firstJoinBody: Data?
    private var firstJoinAuthorization: String?
    private var removal: String?
    private var lookupFailuresRemaining: Int

    private var expiredJoinReceipt: String? {
        environment[UITestHarness.Online.expiredJoinReceiptKey].map { "uitest-expired-join-\($0)" }
    }

    init(environment: [String: String]) {
        self.environment = environment
        removal = environment[UITestHarness.Online.gameRemovedKey]
        lookupFailuresRemaining = environment[UITestHarness.Online.lookupFailKey] == "1" ? Int.max
            : (environment[UITestHarness.Online.lookupFailOnceKey] == "1" ? 1 : 0)
        if let reply = environment[UITestHarness.Online.replyKey],
           let object = try? JSONSerialization.jsonObject(with: Data(reply.utf8)) as? [String: Any],
           let snapshot = Self.snapshot(from: object) {
            current = snapshot
            currentSeat = snapshot["seat"] as? String ?? object["seat"] as? String ?? "white"
        } else {
            currentSeat = "white"
        }
    }

    private static func snapshot(from object: [String: Any]) -> [String: Any]? {
        if let game = object["game"] as? [String: Any] { return game }
        if object["id"] != nil { return object }
        return nil
    }

    private static func json(_ object: Any) -> Data {
        try! JSONSerialization.data(withJSONObject: object)
    }

    private func response(_ request: URLRequest, status: Int, body: Data = Data()) -> (Data, HTTPURLResponse) {
        (body, HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }

    private func error(_ request: URLRequest, status: Int, code: String) -> (Data, HTTPURLResponse) {
        response(request, status: status, body: Self.json(["error": code]))
    }

    private func removalCode() -> String {
        switch removal {
        case "expired": "gameExpired"
        case "cancelled": "gameCancelled"
        default: "gameRemoved"
        }
    }

    private func failPostJoinLookup() -> Bool {
        joinCount > 0 && environment[UITestHarness.Online.getFailKey] == "1"
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let path = request.url?.path ?? ""
        if environment[UITestHarness.Online.invalidSignInKey] == "1", path != "/v1/sessions" {
            return error(request, status: 401, code: "invalidCredential")
        }
        switch (request.httpMethod ?? "GET", path) {
        case ("POST", "/v1/sessions"):
            return try session(request)
        case ("DELETE", "/v1/session"):
            if environment[UITestHarness.Online.signOutFailKey] == "1" { throw URLError(.notConnectedToInternet) }
            return response(request, status: 204)
        case ("GET", "/v1/me/game"):
            return lookup(request)
        case ("PUT", "/v1/me/name"):
            return try name(request)
        case ("POST", "/v1/me/joins"):
            return try await join(request)
        case ("POST", "/v1/me/cancel-waiting"):
            return try await cancel(request)
        case ("POST", "/v1/me/game/actions"):
            return try await action(request)
        default:
            return error(request, status: 400, code: "invalidRequest")
        }
    }

    private func session(_ request: URLRequest) throws -> (Data, HTTPURLResponse) {
        if let statusText = environment[UITestHarness.Online.sessionStatusKey], let status = Int(statusText), status != 200 {
            if status == 503 { throw URLError(.cannotConnectToHost) }
            return error(request, status: status, code: status == 401 ? "invalidCredential" : "tryLater")
        }
        let body = environment[UITestHarness.Online.sessionReplyKey]
            ?? #"{"playerToken":"test-player-token","player":{"name":null},"suggestedName":"Ada","game":null}"#
        if let object = try JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: Any],
           let game = object["game"] as? [String: Any] {
            current = game
            currentSeat = game["seat"] as? String ?? "white"
        }
        return response(request, status: 200, body: Data(body.utf8))
    }

    private func lookup(_ request: URLRequest) -> (Data, HTTPURLResponse) {
        if lookupFailuresRemaining > 0 {
            if lookupFailuresRemaining != Int.max { lookupFailuresRemaining -= 1 }
            return response(request, status: 503, body: Data(#"{"error":"tryLater"}"#.utf8))
        }
        if failPostJoinLookup() {
            return response(request, status: 503, body: Data(#"{"error":"tryLater"}"#.utf8))
        }
        if removal != nil {
            return error(request, status: 410, code: removalCode())
        }
        lookupCount += 1
        let pollAfter = environment[UITestHarness.Online.pollAfterLookupsKey].flatMap { Int($0) } ?? 2
        if lookupCount > pollAfter, environment[UITestHarness.Online.pollReplyKey] == "offline" {
            return response(request, status: 503, body: Data(#"{"error":"tryLater"}"#.utf8))
        }
        if lookupCount > pollAfter, let poll = environment[UITestHarness.Online.pollReplyKey],
           let object = try? JSONSerialization.jsonObject(with: Data(poll.utf8)) as? [String: Any],
           let snapshot = Self.snapshot(from: object) {
            current = snapshot
        }
        if let current {
            return response(request, status: 200, body: Self.json(["game": current]))
        }
        return response(request, status: 200, body: Data(#"{"game":null}"#.utf8))
    }

    private func name(_ request: URLRequest) throws -> (Data, HTTPURLResponse) {
        if let statusText = environment[UITestHarness.Online.nameStatusKey], let status = Int(statusText), status != 200 {
            switch status {
            case 409: return error(request, status: 409, code: "nameTaken")
            case 422: return error(request, status: 422, code: "invalidName")
            case 503: throw URLError(.cannotConnectToHost)
            default: return error(request, status: status, code: "tryLater")
            }
        }
        let body = try JSONDecoder().decode([String: String].self, from: request.httpBody ?? Data())
        let name = (body["name"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let reply: [String: Any] = ["player": ["name": name], "game": current ?? NSNull()]
        return response(request, status: 200, body: Self.json(reply))
    }

    private func join(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        joinCount += 1
        if joinCount == 1 {
            firstJoinBody = request.httpBody
            firstJoinAuthorization = request.value(forHTTPHeaderField: "Authorization")
        } else if environment["CUTE_UITEST_JOIN_RETRY_SUCCEEDS"] == "1",
                  request.httpBody != firstJoinBody
                    || request.value(forHTTPHeaderField: "Authorization") != firstJoinAuthorization {
            throw URLError(.badServerResponse)
        }
        if environment["CUTE_UITEST_HOLD_JOIN"] == "1", joinCount == 1 {
            await Task.detached { try? await Task.sleep(for: .seconds(3)) }.value
        }
        let succeeds = environment["CUTE_UITEST_JOIN_RETRY_SUCCEEDS"] == "1" && joinCount > 1
        let status = succeeds ? 200 : Int(environment[UITestHarness.Online.joinStatusKey] ?? "200") ?? 200
        let joinBody = try JSONSerialization.jsonObject(with: request.httpBody ?? Data()) as? [String: Any] ?? [:]
        guard let sentTarget = joinBody["target"] as? Int, OnlineTarget(rawValue: sentTarget) != nil,
              joinBody["joinId"] is String else { throw URLError(.badServerResponse) }
        if let expected = environment[UITestHarness.Online.joinExpectTargetKey].flatMap({ Int($0) }), sentTarget != expected {
            throw URLError(.badServerResponse)
        }
        if let key = expiredJoinReceipt {
            guard let joinID = joinBody["joinId"] as? String else { throw URLError(.badServerResponse) }
            let defaults = UserDefaults.standard
            let originalID = defaults.string(forKey: key)
            if status == 503, originalID == nil {
                defaults.set(joinID, forKey: key)
            } else if status == 200 {
                guard let originalID else { throw URLError(.badServerResponse) }
                if joinID == originalID {
                    removal = "expired"
                    return error(request, status: 410, code: "gameExpired")
                }
            }
        }
        switch status {
        case 200:
            guard let reply = environment[UITestHarness.Online.joinReplyKey],
                  let object = try? JSONSerialization.jsonObject(with: Data(reply.utf8)) as? [String: Any],
                  let snapshot = Self.snapshot(from: object) else {
                return error(request, status: 422, code: "actionNotAllowed")
            }
            current = snapshot
            currentSeat = object["seat"] as? String ?? snapshot["seat"] as? String ?? "white"
            removal = nil
            if let key = expiredJoinReceipt { UserDefaults.standard.removeObject(forKey: key) }
            return response(request, status: 200, body: Data(reply.utf8))
        case 409: return error(request, status: 409, code: "activeGame")
        case 410:
            if removal == nil { removal = "removed" }
            return error(request, status: 410, code: removalCode())
        case 422: return error(request, status: 422, code: "actionNotAllowed")
        default: return error(request, status: status, code: "tryLater")
        }
    }

    private func cancel(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if environment[UITestHarness.Online.getFailKey] == "1" {
            throw URLError(.notConnectedToInternet)
        }
        if removal != nil {
            return error(request, status: 410, code: removalCode())
        }
        if environment[UITestHarness.Online.cancelKey] == "matched" {
            var game = current ?? [:]
            game["state"] = "playing"
            game["revision"] = (game["revision"] as? Int ?? 0) + 1
            let reply: [String: Any] = ["outcome": "matched", "seat": currentSeat, "game": game]
            current = game
            return response(request, status: 200, body: Self.json(reply))
        }
        // A confirmed cancellation is a removed waiting game on every later lookup, as the service reports it.
        removal = "cancelled"
        return response(request, status: 200, body: Data(#"{"outcome":"cancelled"}"#.utf8))
    }

    private func action(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if environment[UITestHarness.Online.getFailKey] == "1"
            || environment[UITestHarness.Online.actionResultKey] == "offline" {
            throw URLError(.notConnectedToInternet)
        }
        if environment[UITestHarness.Online.actionResultKey] == "rejected" {
            return error(request, status: 409, code: "staleRevision")
        }
        if removal != nil {
            return error(request, status: 410, code: removalCode())
        }
        if environment[UITestHarness.Online.holdActionKey] == "1" {
            await Task.detached { try? await Task.sleep(for: .seconds(8)) }.value
        }
        let body = try? JSONSerialization.jsonObject(with: request.httpBody ?? Data()) as? [String: Any]
        let kind = body?["kind"] as? String
        if let kind,
           let rejected = environment[UITestHarness.Online.rejectActionsKey]
               .flatMap({ try? JSONSerialization.jsonObject(with: Data($0.utf8)) as? [String] }),
           rejected.contains(kind) {
            if let reply = environment[UITestHarness.Online.afterRejectReplyKey],
               let object = try? JSONSerialization.jsonObject(with: Data(reply.utf8)) as? [String: Any],
               let snapshot = Self.snapshot(from: object) {
                current = snapshot
                currentSeat = object["seat"] as? String ?? snapshot["seat"] as? String ?? currentSeat
            }
            return error(request, status: 409, code: "staleRevision")
        }
        if let scripted = environment[UITestHarness.Online.actionRepliesKey],
           let kind,
           let map = try? JSONSerialization.jsonObject(with: Data(scripted.utf8)) as? [String: Any],
           let object = map[kind] as? [String: Any],
           let snapshot = Self.snapshot(from: object) {
            current = snapshot
            currentSeat = object["seat"] as? String ?? snapshot["seat"] as? String ?? currentSeat
            return response(request, status: 200, body: Self.json(object))
        }
        if let reply = environment[UITestHarness.Online.moveReplyKey],
           let object = try? JSONSerialization.jsonObject(with: Data(reply.utf8)) as? [String: Any],
           let snapshot = Self.snapshot(from: object) {
            current = snapshot
            currentSeat = object["seat"] as? String ?? snapshot["seat"] as? String ?? currentSeat
            return response(request, status: 200, body: Data(reply.utf8))
        }
        guard let current else { return error(request, status: 422, code: "actionNotAllowed") }
        let wrapper: [String: Any] = ["seat": currentSeat, "acceptedRevision": current["revision"] ?? 0, "game": current]
        return response(request, status: 200, body: Self.json(wrapper))
    }
}

/// The phone's own record, except that a Pending join cannot be saved.
private struct OnlineUIJoinSaveFailingStore: OnlinePlayerStore {
    let wrapped: KeychainOnlinePlayerStore
    private struct Failure: Error {}

    func savePendingJoin(_ join: OnlinePendingJoin) throws { throw Failure() }
    func signIn() throws -> OnlineSignIn? { try wrapped.signIn() }
    func saveSignIn(_ signIn: OnlineSignIn) throws { try wrapped.saveSignIn(signIn) }
    func updateName(_ name: String, for playerKey: String) throws { try wrapped.updateName(name, for: playerKey) }
    func clearSignIn() throws { try wrapped.clearSignIn() }
    func pendingJoin(for playerKey: String) throws -> OnlinePendingJoin? { try wrapped.pendingJoin(for: playerKey) }
    func clearPendingJoin(for playerKey: String, joinID: String) throws { try wrapped.clearPendingJoin(for: playerKey, joinID: joinID) }
    func pendingAction(for playerKey: String, matchID: String) throws -> OnlineAction? { try wrapped.pendingAction(for: playerKey, matchID: matchID) }
    func savePendingAction(_ action: OnlineAction, for playerKey: String, matchID: String) throws {
        try wrapped.savePendingAction(action, for: playerKey, matchID: matchID)
    }
    func clearPendingAction(for playerKey: String, matchID: String, actionID: String) throws { try wrapped.clearPendingAction(for: playerKey, matchID: matchID, actionID: actionID) }
    func pendingCancellation(for playerKey: String, matchID: String) throws -> String? { try wrapped.pendingCancellation(for: playerKey, matchID: matchID) }
    func savePendingCancellation(_ id: String, for playerKey: String, matchID: String) throws {
        try wrapped.savePendingCancellation(id, for: playerKey, matchID: matchID)
    }
    func clearPendingCancellation(for playerKey: String, matchID: String) throws {
        try wrapped.clearPendingCancellation(for: playerKey, matchID: matchID)
    }
    func clearPendingGameRequests(for playerKey: String) throws {
        try wrapped.clearPendingGameRequests(for: playerKey)
    }
}
#endif
