import Foundation
import Testing
@testable import Cute

/// What this phone holds for online play, through `OnlineAccess`, with its saved record and the
/// online game service both in memory.
@MainActor @Suite struct OnlineAccessTests {
    @Test func uncertainWaitingCancellationIsSavedBeforeSendingAndRetriedAfterLaunch() async throws {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone(seat: seat)
        phone.service.joinedGame.state = "waiting"
        let game = try #require(phone.launch().game)
        await game.refresh()
        phone.service.reachable = false
        await game.cancelWaiting()
        let first = try #require(phone.service.cancellations.first)
        #expect(phone.store.savedCancellation == first)
        let reopened = try #require(phone.launch().game)
        phone.service.reachable = true
        await reopened.refresh()
        #expect(phone.service.cancellations == [first, first])
        #expect(reopened.connection == .unavailable)
    }

    @Test func cancellationThatCannotBeSavedIsNotSent() async throws {
        let phone = Phone(seat: OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential"))
        phone.service.joinedGame.state = "waiting"
        let game = try #require(phone.launch().game)
        await game.refresh()
        phone.store.failing = [.saveCancellation]
        await game.cancelWaiting()
        #expect(phone.service.cancellations.isEmpty)
        #expect(game.connection == .disconnected)
    }

    @Test func matchingWinsWhileCancellationIsPending() async throws {
        let phone = Phone(seat: OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential"))
        phone.service.joinedGame.state = "waiting"
        let game = try #require(phone.launch().game)
        await game.refresh()
        phone.service.cancellationMatched = true
        await game.cancelWaiting()
        #expect(game.connection == .current)
        #expect(game.reply?.game.state == .playing)
        #expect(phone.store.savedCancellation == nil)
    }

    @Test func cancellationSurvivesReopeningTheKeychainRecord() async throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        try store.provision(OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential"))
        let service = InMemoryOnlineService()
        service.joinedGame.state = "waiting"
        let address = TestServerAddress()
        let access = OnlineAccess(store: store, route: service, address: address)
        let game = try #require(access.game)
        await game.refresh()
        service.reachable = false
        await game.cancelWaiting()
        let first = try #require(service.cancellations.first)
        let reopened = OnlineAccess(store: KeychainOnlineSeatStore(account: account), route: service, address: address)
        service.reachable = true
        await (try #require(reopened.game)).refresh()
        #expect(service.cancellations == [first, first])
        #expect(try #require(reopened.game).connection == .unavailable)
    }

    @Test func aFinishedLegacySeatIsAssociatedBeforeJoiningAgain() async throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        try store.provision(seat)
        let service = InMemoryOnlineService()
        service.joinedGame.state = "finished"
        let access = OnlineAccess(store: store, route: HTTPOnlineServiceRoute(transport: service), address: TestServerAddress())
        let game = try #require(access.game)
        await game.refresh()
        await access.joinAfterFinished(game)
        #expect(service.associations.count == 1)
        #expect(try store.installationSecret() == service.associations.first)
    }

    @Test func finishedGameCanJoinAgainWithANewSeatAndTheSameInstallation() async throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        let oldSeat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        try store.provision(oldSeat)
        let service = InMemoryOnlineService()
        service.joinedGame.state = "finished"
        let address = TestServerAddress()
        address.url = serviceAddress
        let access = OnlineAccess(store: store, route: HTTPOnlineServiceRoute(transport: service), address: address)
        let game = try #require(access.game)
        await game.refresh()
        await access.joinAfterFinished(game)
        service.joinedGame.state = "waiting"
        await access.startOrResumeJoin()
        let newSeat = try #require(try store.seat())
        #expect(newSeat.gameID == "game-2")
        #expect(newSeat.credential != oldSeat.credential)
        #expect(service.matchmakingInstallation == service.associations.first)
    }

    @Test func uncertainAssociationRetainsSeatAndRetriesTheSameInstallation() async throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        try store.provision(seat)
        let service = InMemoryOnlineService()
        service.joinedGame.state = "finished"
        let access = OnlineAccess(store: store, route: HTTPOnlineServiceRoute(transport: service), address: TestServerAddress())
        let game = try #require(access.game)
        await game.refresh()
        service.associationStatus = 503
        await access.joinAfterFinished(game)
        #expect(try store.seat() == seat)
        let savedSecret = try store.installationSecret()
        let secret = try #require(savedSecret)
        service.associationStatus = 200
        await access.joinAfterFinished(game)
        #expect(service.associations == [secret, secret])
        #expect(try store.seat() == nil)
    }

    @Test func authenticatedRemovalSettlesLegacyAssociation() async throws {
        let account = UUID().uuidString
        let store = KeychainOnlineSeatStore(account: account)
        defer { try? store.removeForTesting() }
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        try store.provision(seat)
        let service = InMemoryOnlineService()
        service.removedGames.insert("game-1")
        service.associationStatus = 410
        let access = OnlineAccess(store: store, route: HTTPOnlineServiceRoute(transport: service), address: TestServerAddress())
        let game = try #require(access.game)
        await game.refresh()
        #expect(await access.releaseRemovedGame(game) == .discarded)
        #expect(try store.seat() == nil)
        #expect(try store.installationSecret() == service.associations.first)
    }

    @Test func aPhoneWithNothingSavedHoldsNoSeat() {
        let phone = Phone()
        #expect(phone.launch().held == "no Seat")
    }

    @Test func aSavedSeatIsHeldWithItsGame() throws {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone(seat: seat)
        let access = phone.launch()
        #expect(access.held == "Seat")
        #expect(try #require(access.game).isSeat(seat))
    }

    @Test func aRecordThatCannotBeReadIsNotTreatedAsAbsent() {
        let phone = Phone(seat: OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential"))
        phone.store.unreadable = true
        let access = phone.launch()
        #expect(access.held == "cannot read")
        phone.store.unreadable = false
        access.open()
        #expect(access.held == "Seat")
    }

    @Test func aNewJoinIsSavedAsAPendingJoinBeforeItIsSent() async throws {
        let phone = Phone()
        phone.address.url = serviceAddress
        let access = phone.launch()
        var savedWhenSent: OnlinePendingJoin?
        var heldWhenSent: String?
        phone.service.whenJoinArrives = {
            savedWhenSent = phone.store.savedJoin
            heldWhenSent = access.held
        }
        await access.join("  invite-1\n")
        let sent = try #require(phone.service.joins.first)
        #expect(phone.service.joins.count == 1)
        #expect(sent.endpoint == serviceAddress)
        #expect(sent.invite == "invite-1")
        #expect(savedWhenSent?.endpoint == serviceAddress)
        #expect(savedWhenSent?.invite == "invite-1")
        #expect(savedWhenSent?.credential == sent.credential)
        #expect(heldWhenSent == "Pending join: checking")
    }

    @Test func eachNewJoinCarriesItsOwnCredentialOf32RandomBytes() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        let access = phone.launch()
        await access.join("no-such-invite")
        await access.join("no-such-invite")
        let credentials = phone.service.joins.map(\.credential)
        #expect(credentials.count == 2)
        #expect(Set(credentials).count == 2)
        for credential in credentials {
            // Unpadded base64url: only its alphabet, and 43 characters for 32 bytes.
            #expect(credential.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") })
            let base64 = credential.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
            #expect(Data(base64Encoded: base64 + "=")?.count == 32)
        }
    }

    @Test func aJoinThatCannotBeSavedIsNotSent() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.store.failing = [.saveJoin]
        let access = phone.launch()
        await access.join("invite-1")
        #expect(phone.service.joins.isEmpty)
        #expect(access.held == "join not sent: could not save")
        #expect(phone.store.savedJoin == nil)
    }

    @Test func aJoinedSeatIsSavedAndItsPendingJoinRemoved() async throws {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        let access = phone.launch()
        await access.join("invite-1")
        let sent = try #require(phone.service.joins.first)
        #expect(phone.store.savedSeat == OnlineSeat(endpoint: serviceAddress, gameID: "game-7", credential: sent.credential))
        #expect(phone.store.savedJoin == nil)
        #expect(access.held == "Seat")
        let game = try #require(access.game)
        #expect(game.reply?.seat == .black)
        #expect(game.position == .opening)
        #expect(phone.launch().held == "Seat")
    }

    @Test func aRefusedInviteRemovesThePendingJoin() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        let access = phone.launch()
        await access.join("no-such-invite")
        #expect(phone.service.joins.count == 1)
        #expect(access.held == "Invite refused")
        #expect(phone.store.savedJoin == nil)
        #expect(phone.store.savedSeat == nil)
        #expect(phone.launch().held == "no Seat")
    }

    @Test func aRemovedGameRemovesThePendingJoinAtOnce() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        phone.service.removedGames = ["game-7"]
        let access = phone.launch()
        await access.join("invite-1")
        #expect(phone.service.joins.count == 1)
        #expect(access.held == "Game removed")
        #expect(phone.store.savedJoin == nil)
        #expect(phone.store.savedSeat == nil)
    }

    @Test func aJoinWithNoAnswerIsKeptAndSentAgainUnchanged() async throws {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        phone.service.reachable = false
        let access = phone.launch()
        await access.join("invite-1")
        #expect(access.held == "Pending join: no answer")
        let kept = try #require(phone.store.savedJoin)
        await access.join()
        #expect(access.held == "Pending join: no answer")
        #expect(phone.service.joins.count == 2)
        for sent in phone.service.joins {
            #expect(sent.endpoint == serviceAddress)
            #expect(sent.invite == "invite-1")
            #expect(sent.credential == kept.credential)
        }
        #expect(phone.store.savedJoin?.credential == kept.credential)
    }

    @Test func aPendingJoinIsResumedAfterRelaunchWithTheSameRequest() async throws {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        phone.service.losesNextReply = true
        await phone.launch().join("invite-1")
        let first = try #require(phone.service.joins.first)

        phone.address.url = URL(string: "https://elsewhere.test")
        let relaunched = phone.launch()
        #expect(relaunched.held == "Pending join: not sent")
        #expect(phone.service.joins.count == 1)

        await relaunched.join()
        #expect(phone.service.joins.count == 2)
        let again = try #require(phone.service.joins.last)
        #expect(again.endpoint == serviceAddress)
        #expect(again.invite == "invite-1")
        #expect(again.credential == first.credential)
        #expect(relaunched.held == "Seat")
        #expect(phone.store.savedSeat == OnlineSeat(endpoint: serviceAddress, gameID: "game-7", credential: first.credential))
        #expect(phone.store.savedJoin == nil)
    }

    @Test func aPendingJoinReadOnceTheRecordCanBeReadIsNotYetSent() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.reachable = false
        await phone.launch().join("invite-1")

        phone.store.unreadable = true
        let relaunched = phone.launch()
        #expect(relaunched.held == "cannot read")
        phone.store.unreadable = false
        relaunched.open()
        #expect(relaunched.held == "Pending join: not sent")
        #expect(phone.service.joins.count == 1)
    }

    @Test func aJoinLeftUnansweredInThisLaunchIsStillUnansweredWhenTheRecordIsReadAgain() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.reachable = false
        let access = phone.launch()
        await access.join("invite-1")
        access.open()
        #expect(access.held == "Pending join: no answer")
        #expect(phone.service.joins.count == 1)
    }

    @Test(arguments: [(nil, true), ("", true), (" \n", true), ("invite-1", false)] as [(String?, Bool)])
    func aJoinWithoutAnInviteOrAServerAddressIsNotSent(invite: String?, hasAddress: Bool) async {
        let phone = Phone()
        phone.address.url = hasAddress ? serviceAddress : nil
        phone.service.invites["invite-1"] = "game-7"
        let access = phone.launch()
        await access.join(invite)
        #expect(access.held == "join not sent: no answer")
        #expect(phone.service.joins.isEmpty)
        #expect(phone.store.savedJoin == nil)
    }

    @Test func aNewJoinIsNotStartedWhileTheRecordCannotBeRead() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        let access = phone.launch()
        phone.store.unreadable = true
        await access.join("invite-1")
        #expect(access.held == "join not sent: no answer")
        #expect(phone.service.joins.isEmpty)
        #expect(phone.store.savedJoin == nil)
    }

    @Test func aPendingJoinIsKeptAndNotSentWhileTheRecordCannotBeRead() async throws {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        phone.service.reachable = false
        let access = phone.launch()
        await access.join("invite-1")
        let kept = try #require(phone.store.savedJoin)

        phone.store.unreadable = true
        await access.join("invite-2")
        #expect(access.held == "Pending join: no answer")
        #expect(phone.service.joins.count == 1)
        #expect(phone.store.savedJoin?.invite == "invite-1")
        #expect(phone.store.savedJoin?.credential == kept.credential)
    }

    @Test func aJoinedSeatThatCannotBeSavedKeepsThePendingJoin() async throws {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        phone.store.failing = [.acceptJoin]
        let access = phone.launch()
        await access.join("invite-1")
        #expect(access.held == "Pending join: no answer")
        let kept = try #require(phone.store.savedJoin)
        #expect(phone.store.savedSeat == nil)

        phone.store.failing = []
        await access.join()
        #expect(access.held == "Seat")
        #expect(phone.store.savedSeat == OnlineSeat(endpoint: serviceAddress, gameID: "game-7", credential: kept.credential))
    }

    @Test(arguments: ["refused", "removed"])
    func aSettledJoinWhosePendingJoinCannotBeRemovedIsKept(answer: String) async {
        let phone = Phone()
        phone.address.url = serviceAddress
        if answer == "removed" {
            phone.service.invites["invite-1"] = "game-7"
            phone.service.removedGames = ["game-7"]
        }
        phone.store.failing = [.discardJoin]
        let access = phone.launch()
        await access.join("invite-1")
        #expect(access.held == "Pending join: could not save")
        #expect(phone.store.savedJoin?.invite == "invite-1")
    }

    @Test(arguments: [
        JoinedGame(seat: "white"), JoinedGame(id: ""), JoinedGame(state: "waiting"), JoinedGame(state: "unknown"),
        JoinedGame(revision: -1), JoinedGame(fen: "not a position"), JoinedGame(fen: nil),
    ])
    func aJoinedReplyThatIsNotBlacksSeatInAStartedGameIsNoAnswer(game: JoinedGame) async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = game.id
        phone.service.joinedGame = game
        let access = phone.launch()
        await access.join("invite-1")
        #expect(access.held == "Pending join: no answer")
        #expect(phone.store.savedSeat == nil)
        #expect(phone.store.savedJoin?.invite == "invite-1")
    }

    @Test func aPhoneThatHoldsASeatDoesNotStartAJoin() async {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone(seat: seat)
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        let access = phone.launch()
        await access.join("invite-1")
        #expect(access.held == "Seat")
        #expect(phone.service.joins.isEmpty)
        #expect(phone.store.savedSeat == seat)
    }

    @Test(.timeLimit(.minutes(1))) func aSecondJoinWhileOneIsBeingCheckedSendsNothingMore() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.invites["invite-1"] = "game-7"
        phone.service.holdsNextJoin = true
        let access = phone.launch()
        let first = Task { await access.join("invite-1") }
        await phone.service.joinArrives()
        await access.join()
        #expect(phone.service.joins.count == 1)
        #expect(access.held == "Pending join: checking")
        phone.service.releaseJoin()
        await first.value
        #expect(access.held == "Seat")
    }

    @Test func aRemovedGamesSeatIsKeptUntilThePlayerDiscardsIt() async throws {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone(seat: seat)
        phone.service.removedGames = ["game-1"]
        let access = phone.launch()
        let game = try #require(access.game)
        await game.refresh()
        #expect(game.connection == .unavailable)
        #expect(access.held == "Seat")
        #expect(phone.store.savedSeat == seat)
        #expect(phone.launch().held == "Seat")

        #expect(access.discardRemovedGame(game) == .discarded)
        #expect(access.held == "no Seat")
        #expect(phone.store.savedSeat == nil)
        #expect(phone.launch().held == "no Seat")
    }

    @Test func aSeatWhoseGameIsNotRemovedCannotBeDiscarded() async throws {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone(seat: seat)
        let access = phone.launch()
        let game = try #require(access.game)
        await game.refresh()
        #expect(game.connection == .current)
        #expect(access.discardRemovedGame(game) == .notRemoved)
        #expect(access.held == "Seat")
        #expect(phone.store.savedSeat == seat)
    }

    @Test func onlyThePhonesOwnGameCanBeDiscarded() async throws {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone(seat: seat)
        phone.service.removedGames = ["game-1"]
        let access = phone.launch()
        let earlier = try #require(phone.launch().game)
        await earlier.refresh()
        #expect(earlier.connection == .unavailable)
        #expect(access.discardRemovedGame(earlier) == .notRemoved)
        #expect(access.held == "Seat")
        #expect(phone.store.savedSeat == seat)
    }

    @Test(arguments: ["cannot be read", "cannot be removed"])
    func aSeatThatCannotBeDiscardedIsKept(failure: String) async throws {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone(seat: seat)
        phone.service.removedGames = ["game-1"]
        let access = phone.launch()
        let game = try #require(access.game)
        await game.refresh()
        if failure == "cannot be read" { phone.store.unreadable = true } else { phone.store.failing = [.removeSeat] }
        #expect(access.discardRemovedGame(game) == .failed)
        #expect(access.held == "Seat")
        #expect(phone.store.savedSeat == seat)
    }

    @Test func aSeatsUnresolvedActionIsKeptWithTheSeatAcrossALaunch() async throws {
        let phone = Phone(seat: OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential"))
        let game = try #require(phone.launch().game)
        await game.refresh()
        phone.service.reachable = false
        await game.resign()
        #expect(game.connection == .disconnected)
        #expect(phone.service.actionsSent.map(\.kind) == ["resign"])

        phone.service.reachable = true
        let relaunched = try #require(phone.launch().game)
        await relaunched.refresh()
        #expect(relaunched.connection == .current)
        #expect(phone.service.actionsSent.map(\.kind) == ["resign", "resign"])
        #expect(phone.service.actionsSent.first?.actionId == phone.service.actionsSent.last?.actionId)
        await relaunched.refresh()
        #expect(phone.service.actionsSent.count == 2)
    }

    @Test func discardingASeatRemovesItsUnresolvedAction() async throws {
        let phone = Phone(seat: OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential"))
        phone.address.url = serviceAddress
        let access = phone.launch()
        let game = try #require(access.game)
        await game.refresh()
        phone.service.reachable = false
        await game.resign()
        phone.service.reachable = true
        phone.service.removedGames = ["game-1"]
        await game.refresh()
        #expect(phone.service.actionsSent.count == 2)
        #expect(access.discardRemovedGame(game) == .discarded)
        #expect(phone.store.savedAction == nil)

        phone.service.invites["invite-2"] = "game-9"
        await access.join("invite-2")
        let fresh = try #require(access.game)
        await fresh.refresh()
        #expect(fresh.connection == .current)
        #expect(phone.service.actionsSent.count == 2)
    }

    @Test func anOperatorsSavedAddressIsWhereANewJoinIsSent() async throws {
        let suite = "OnlineAccessTests-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let phone = Phone()
        phone.service.invites["invite-1"] = "game-7"
        let access = phone.launch(address: SavedOnlineServerAddress(defaults: defaults))
        #expect(access.endpointConfiguration == "")
        #expect(access.configureEndpoint(" https://operator.test:8443\n"))
        #expect(access.endpointConfiguration == "https://operator.test:8443")
        await access.join("invite-1")
        #expect(phone.service.joins.first?.endpoint == URL(string: "https://operator.test:8443"))
        #expect(Phone().launch(address: SavedOnlineServerAddress(defaults: defaults)).endpointConfiguration == "https://operator.test:8443")
    }

    @Test(arguments: ["", "not an address", "http://operator.test", "https://user:password@operator.test",
                      "https://operator.test/?x=1", "https://operator.test/#fragment", "https://operator.test/prefix"])
    func anUnsafeServerAddressIsNotSaved(address: String) async throws {
        let suite = "OnlineAccessTests-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let phone = Phone()
        phone.service.invites["invite-1"] = "game-7"
        let access = phone.launch(address: SavedOnlineServerAddress(defaults: defaults))
        #expect(!access.configureEndpoint(address))
        #expect(access.endpointConfiguration == "")
        await access.join("invite-1")
        #expect(access.held == "join not sent: no answer")
        #expect(phone.service.joins.isEmpty)
    }

    @Test func aProvisionedSeatIsHeld() throws {
        let seat = OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential")
        let phone = Phone()
        let access = phone.launch()
        try access.provision(seat)
        #expect(access.held == "Seat")
        #expect(access.game?.isSeat(seat) == true)
        #expect(phone.store.savedSeat == seat)
    }

    @Test func provisioningCannotReplaceAPendingJoin() async {
        let phone = Phone()
        phone.address.url = serviceAddress
        phone.service.reachable = false
        let access = phone.launch()
        await access.join("invite-1")
        #expect(throws: (any Error).self) {
            try access.provision(OnlineSeat(endpoint: serviceAddress, gameID: "game-1", credential: "seat-credential"))
        }
        #expect(access.held == "Pending join: no answer")
        #expect(phone.store.savedJoin?.invite == "invite-1")
        #expect(phone.store.savedSeat == nil)
    }
}

private let serviceAddress = URL(string: "https://service.test")!

/// What the service's reply to an accepted join says. The defaults are what the contract gives:
/// Black's Seat in a started game.
struct JoinedGame: Sendable, CustomTestStringConvertible {
    var seat = "black"
    var id = "game-7"
    var state = "playing"
    var revision = 0
    var fen: String? = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    var testDescription: String { "seat \(seat), id \"\(id)\", \(state), revision \(revision), fen \(fen ?? "nil")" }
}

/// A game reply as the service sends it.
private func gameReply(_ joined: JoinedGame) -> Data {
    let game: [String: Any] = [
        "id": joined.id, "revision": joined.revision, "state": joined.state, "fen": joined.fen ?? NSNull(), "inCheck": false,
        "captures": ["white": [String](), "black": [String]()], "stake": 1, "nextDoubler": NSNull(),
        "pendingDouble": NSNull(), "result": NSNull(), "legalMoves": [[String: String]](),
    ]
    return try! JSONSerialization.data(withJSONObject: ["seat": joined.seat, "game": game])
}

/// One phone: what it has saved, the service it reaches and its server address, kept across launches.
@MainActor private final class Phone {
    let store: InMemorySeatStore
    let service = InMemoryOnlineService()
    let address = TestServerAddress()

    init(seat: OnlineSeat? = nil) {
        store = InMemorySeatStore(seat: seat)
    }

    /// A launch of the app: a new `OnlineAccess` over what the phone already has.
    func launch(address: (any OnlineServerAddress)? = nil) -> OnlineAccess {
        OnlineAccess(store: store, route: service, address: address ?? self.address)
    }
}

private extension OnlineAccess {
    /// The status in words, so a test can state the one it expects.
    var held: String {
        switch status {
        case .checking: "checking"
        case .noSeat: "no Seat"
        case .joinNotSent(.noAnswer): "join not sent: no answer"
        case .joinNotSent(.couldNotSave): "join not sent: could not save"
        case .pendingJoin(.notSent): "Pending join: not sent"
        case .pendingJoin(.checking): "Pending join: checking"
        case .pendingJoin(.noAnswer): "Pending join: no answer"
        case .pendingJoin(.couldNotSave): "Pending join: could not save"
        case .inviteRefused: "Invite refused"
        case .gameRemoved: "Game removed"
        case .gameExpired: "Game expired"

        case .seat: "Seat"
        case .cannotRead: "cannot read"
        }
    }

    var game: OnlineGame? {
        if case .seat(let game) = status { game } else { nil }
    }
}

/// The phone's saved record in memory, with the rules of the real one: a Seat with its unresolved
/// action, or a Pending join, never both, and nothing saved over what is already there.
@MainActor private final class InMemorySeatStore: OnlineSeatStore {
    struct Failure: Error {}
    enum Write { case saveJoin, acceptJoin, discardJoin, removeSeat, saveCancellation }

    private(set) var savedSeat: OnlineSeat?
    private(set) var savedJoin: OnlinePendingJoin?
    private(set) var savedCancellation: String?
    private(set) var savedAction: OnlineAction?
    /// The writes that fail.
    var failing: Set<Write> = []
    /// While true, the record cannot be read, so every read fails and so does every write that reads first.
    var unreadable = false

    init(seat: OnlineSeat?) {
        savedSeat = seat
    }

    private func read<Value>(_ value: Value) throws -> Value {
        if unreadable { throw Failure() }
        return value
    }

    func cancellation() throws -> String? { try read(savedCancellation) }
    func saveCancellation(_ id: String) throws {
        guard !failing.contains(.saveCancellation) else { throw Failure() }
        savedCancellation = id
    }
    func clearCancellation() throws { savedCancellation = nil }
    func seat() throws -> OnlineSeat? { try read(savedSeat) }
    func pendingJoin() throws -> OnlinePendingJoin? { try read(savedJoin) }
    func load() throws -> OnlineAction? { try read(savedAction) }

    func saveJoin(_ join: OnlinePendingJoin) throws {
        guard !failing.contains(.saveJoin), savedSeat == nil, savedJoin == nil else { throw Failure() }
        savedJoin = join
    }

    func acceptJoin(_ seat: OnlineSeat) throws {
        guard !failing.contains(.acceptJoin), !unreadable, savedJoin != nil, savedSeat == nil else { throw Failure() }
        savedSeat = seat
        savedJoin = nil
        savedAction = nil
    }

    func discardJoin() throws {
        guard !failing.contains(.discardJoin), !unreadable, savedJoin != nil, savedSeat == nil else { throw Failure() }
        savedJoin = nil
    }

    func provision(_ seat: OnlineSeat) throws {
        guard savedSeat == nil, savedJoin == nil else { throw Failure() }
        savedSeat = seat
    }

    func removeSeat(_ seat: OnlineSeat) throws {
        guard !failing.contains(.removeSeat), !unreadable, savedSeat == seat, savedJoin == nil else { throw Failure() }
        savedSeat = nil
        savedAction = nil
    }

    func save(_ action: OnlineAction) throws {
        guard savedSeat != nil || savedJoin != nil, savedAction == nil else { throw Failure() }
        savedAction = action
    }

    func clear() throws {
        guard savedSeat != nil || savedJoin != nil else { throw Failure() }
        savedAction = nil
    }
}

/// The online game service in memory: its open Invites, the Seats claimed with them and the games it has removed.
@MainActor private final class InMemoryOnlineService: OnlineServiceRoute, OnlineTransport {
    /// Each open Invite and the game it is for.
    var invites: [String: String] = [:]
    /// While false, nothing the phone sends gets an answer.
    var reachable = true
    /// When true, the service acts on the next join and its reply is lost on the way back.
    var losesNextReply = false
    /// What the reply to an accepted join says, apart from the game's ID.
    var joinedGame = JoinedGame()
    /// When true, the next join waits, unanswered, until `releaseJoin()`.
    var holdsNextJoin = false
    /// The games the service has removed.
    var removedGames: Set<String> = []
    /// Runs as a join arrives, before it is answered.
    var whenJoinArrives: () -> Void = {}
    /// The credential that claimed each Invite's Seat.
    private(set) var claims: [String: String] = [:]
    /// Every join the phone sent, in order.
    private(set) var joins: [OnlinePendingJoin] = []
    /// Every action a Seat's game sent, in order, whether or not it was answered.
    private(set) var actionsSent: [OnlineAction] = []
    private(set) var cancellations: [String] = []
    var associations: [String] = []
    var associationStatus = 200
    var matchmakingInstallation: String?
    var cancellationMatched = false
    private var heldJoin: CheckedContinuation<Void, Never>?
    private let arrivals = AsyncStream.makeStream(of: Void.self)

    /// Returns when a join arrives that no earlier call returned for, or at once if the test is
    /// cancelled, as its time limit does.
    func joinArrives() async {
        for await _ in arrivals.stream { return }
    }

    func releaseJoin() {
        heldJoin?.resume()
        heldJoin = nil
    }

    func join(_ join: OnlinePendingJoin) async -> OnlineJoinResult {
        joins.append(join)
        arrivals.continuation.yield()
        whenJoinArrives()
        if holdsNextJoin {
            holdsNextJoin = false
            await withCheckedContinuation { heldJoin = $0 }
        }
        guard reachable else { return .noAnswer }
        guard let gameID = invites[join.invite] else { return .refused }
        if removedGames.contains(gameID) { return .removed }
        if let holder = claims[join.invite], holder != join.credential { return .refused }
        claims[join.invite] = join.credential
        if losesNextReply {
            losesNextReply = false
            return .noAnswer
        }
        var game = joinedGame
        game.id = gameID
        // As the route over HTTPS does: a reply that can't be translated settles nothing.
        guard let reply = try? JSONDecoder().decode(OnlineGameReply.self, from: gameReply(game)) else { return .noAnswer }
        return .joined(OnlineSeat(endpoint: join.endpoint, gameID: gameID, credential: join.credential), reply)
    }

    func service(at endpoint: URL) -> OnlineService { OnlineService(baseURL: endpoint, transport: self) }

    /// A Seat's game reads its state with `GET /v1/games/<id>` and acts with `POST /v1/games/<id>/actions`.
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if request.url?.path == "/v1/matchmaking/joins" {
            matchmakingInstallation = request.value(forHTTPHeaderField: "Authorization")?.replacingOccurrences(of: "Bearer ", with: "")
            return (gameReply(JoinedGame(seat: "white", id: "game-2", state: "waiting")), HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!)
        }
        if request.url?.lastPathComponent == "associate" {
            let body = try JSONDecoder().decode([String: String].self, from: request.httpBody!)
            associations.append(body["installation"]!)
            let responseBody = associationStatus == 200 ? gameReply(JoinedGame(seat: "white", id: "game-1", state: joinedGame.state)) : Data(#"{"error":"gameRemoved"}"#.utf8)
            return (responseBody, HTTPURLResponse(url: request.url!, statusCode: associationStatus, httpVersion: nil, headerFields: nil)!)
        }
        if request.url?.lastPathComponent == "cancel-waiting" {
            let body = try JSONDecoder().decode([String: String].self, from: request.httpBody!)
            cancellations.append(body["cancelId"]!)
            guard reachable else { throw URLError(.cannotConnectToHost) }
            let data: Data
            if cancellationMatched {
                var matched = try JSONSerialization.jsonObject(with: gameReply(JoinedGame(seat: "white", id: "game-1", revision: 1))) as! [String: Any]
                matched["outcome"] = "matched"
                data = try JSONSerialization.data(withJSONObject: matched)
            } else { data = Data(#"{"outcome":"cancelled"}"#.utf8) }
            return (data, HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!)
        }
        let action = try request.httpBody.map { try JSONDecoder().decode(OnlineAction.self, from: $0) }
        if let action { actionsSent.append(action) }
        guard reachable, let url = request.url, url.pathComponents.count > 3 else { throw URLError(.cannotConnectToHost) }
        let id = url.pathComponents[3]
        func answer(_ status: Int, _ body: Data) -> (Data, HTTPURLResponse) {
            (body, HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)!)
        }
        if removedGames.contains(id) { return answer(410, Data(#"{"error":"gameRemoved"}"#.utf8)) }
        let credential = request.value(forHTTPHeaderField: "Authorization")?.replacingOccurrences(of: "Bearer ", with: "")
        let seat = claims.values.contains { $0 == credential } ? "black" : "white"
        guard let action else { return answer(200, gameReply(JoinedGame(seat: seat, id: id, state: joinedGame.state))) }
        var reply = try JSONSerialization.jsonObject(with: gameReply(JoinedGame(seat: seat, id: id, revision: action.expectedRevision + 1))) as! [String: Any]
        reply["acceptedRevision"] = action.expectedRevision + 1
        return answer(200, try JSONSerialization.data(withJSONObject: reply))
    }
}

@MainActor private final class TestServerAddress: OnlineServerAddress {
    var url: URL?
    var saved = ""
    func current() -> URL? { url }
    func save(_ address: String) { saved = address }
}
