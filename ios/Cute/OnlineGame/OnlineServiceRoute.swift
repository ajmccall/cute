import Foundation

/// What the online game service answered to a join.
enum OnlineJoinResult {
    /// The Seat is claimed. The reply is the game as the service has it.
    case joined(OnlineSeat, OnlineGameReply)
    /// The Invite cannot be used.
    case refused
    /// The game the Invite was for is gone.
    case removed
    /// The waiting game expired.
    case expired
    /// Nothing that settles the join: the service may or may not have claimed the Seat.
    case noAnswer
}

/// This phone's route to the online game service.
protocol OnlineServiceRoute {
    /// Sends a Pending join and says what the service answered.
    func join(_ join: OnlinePendingJoin) async -> OnlineJoinResult
    func matchmake(_ join: OnlineMatchmakingJoin) async -> OnlineJoinResult
    /// The service a Seat's game talks to.
    func service(at endpoint: URL) -> OnlineService
}

extension OnlineServiceRoute {
    func matchmake(_ join: OnlineMatchmakingJoin) async -> OnlineJoinResult { .noAnswer }
}

/// The route over HTTPS: it turns `OnlineService`'s replies and errors into join results.
struct HTTPOnlineServiceRoute: OnlineServiceRoute {
    let transport: any OnlineTransport

    func service(at endpoint: URL) -> OnlineService {
        OnlineService(baseURL: endpoint, transport: transport)
    }

    func matchmake(_ join: OnlineMatchmakingJoin) async -> OnlineJoinResult {
        do {
            let reply = try await service(at: join.endpoint).matchmake(joinID: join.joinID, credential: join.credential, installation: join.installation)
            return .joined(OnlineSeat(endpoint: join.endpoint, gameID: reply.game.id, credential: join.credential), reply)
        } catch OnlineServiceError.server(let status, let code) where status == 410 && code == "gameExpired" {
            return .expired
        } catch OnlineServiceError.server(let status, let code) where status == 410 && ["gameRemoved", "gameCancelled"].contains(code) {
            return .removed
        } catch {
            return .noAnswer
        }
    }

    func join(_ join: OnlinePendingJoin) async -> OnlineJoinResult {
        do {
            let reply = try await service(at: join.endpoint).join(invite: join.invite, credential: join.credential)
            return .joined(OnlineSeat(endpoint: join.endpoint, gameID: reply.game.id, credential: join.credential), reply)
        } catch OnlineServiceError.server(let status, let code) where status == 403 && code == "inviteUnavailable" {
            return .refused
        } catch OnlineServiceError.server(let status, let code) where status == 410 && code == "gameRemoved" {
            return .removed
        } catch {
            return .noAnswer
        }
    }
}
