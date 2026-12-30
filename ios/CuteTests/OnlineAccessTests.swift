import Foundation
import Testing
@testable import Cute

/// The Online play state machine through `OnlineAccess`, with the contract's HTTP routes in memory and the
/// real Player-scoped secure rules in an in-memory store.
@MainActor @Suite struct OnlineAccessTests {
    // MARK: - Entry and saved sign-in

    @Test func aSavedSignInShowsTheConfirmedGameWithoutAnotherGooglePrompt() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "playing", revision: 4)
        let google = StubGoogle()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: google)
        await access.open()
        guard case .signedIn(let signed) = access.status, case .game(let game) = signed.game else {
            Issue.record("Expected a signed-in Player with their game")
            return
        }
        #expect(signed.name == "Ada")
        #expect(game.reply?.game.id == "game-example")
        #expect(game.reply?.game.revision == 4)
        #expect(game.reply?.game.names.white == "Ada")
        #expect(game.reply?.game.names.black == "Grace")
        #expect(google.nonces.isEmpty, "A valid saved sign-in needs no Google prompt")
        #expect(backend.requests.map(\.path) == ["/v1/me/game"])
        #expect(backend.requests.first?.authorization == "Bearer player-token")
    }

    @Test func noSavedSignInStartsSignedOutWithNoGameAccess() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        #expect(access.signedOutNotice == nil)
        if case .signedOut(nil) = access.status {} else { Issue.record("Expected signed out") }
        #expect(backend.requests.isEmpty)
    }

    @Test func aSavedUnnamedSignInOpensNameChoiceWithoutShowingGameData() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn(name: nil))
        let backend = FakeBackend()
        backend.lookupUnnamed = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        guard case .choosingName(let choice) = access.status else {
            Issue.record("Expected the name screen for an unnamed Player")
            return
        }
        #expect(choice.isInitial)
        #expect(choice.currentName == nil)
        #expect(access.signedInGame == nil)
    }

    @Test func aSavedUnnamedSignInPrefillsItsSavedSuggestionOnReopening() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn(name: nil, suggestedName: "Ada"))
        let backend = FakeBackend()
        backend.lookupUnnamed = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        guard case .choosingName(let choice) = access.status else {
            Issue.record("Reopening during first-time name choice still shows the name screen")
            return
        }
        #expect(choice.prefilled == "Ada")
        #expect(choice.currentName == nil)
        #expect(choice.isInitial)
        #expect(try store.signIn()?.suggestedName == "Ada", "The suggestion stays saved until a name is confirmed")
    }

    @Test func aSavedUnnamedSignInPrefillsItsSuggestionWhenItsGameWasRemoved() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn(name: nil, suggestedName: "Ada"))
        let backend = FakeBackend()
        backend.lookupRemoval = "gameRemoved"
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        guard case .choosingName(let choice) = access.status else {
            Issue.record("An unnamed Player still chooses a name after removal")
            return
        }
        #expect(choice.prefilled == "Ada")
        #expect(choice.isInitial)
    }

    @Test func aSavedUnnamedSignInPrefillsItsSuggestionWhenNoGameExists() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn(name: nil, suggestedName: "Ada"))
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        guard case .choosingName(let choice) = access.status else {
            Issue.record("An unnamed Player chooses a name before Join")
            return
        }
        #expect(choice.prefilled == "Ada")
        #expect(choice.isInitial)
    }

    @Test func anUnreadableSignInOffersRetryWithoutDiscardingTheRecord() async {
        let storage = InMemoryPlayerStorage()
        let store = OnlinePlayerStore.inMemory(signIn: signIn(), storage: storage)
        storage.unreadable = true
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        #expect(access.signedOutNotice == .unreadable)
        storage.unreadable = false
        let kept = try? store.signIn()
        #expect(kept != nil, "The unreadable record is not discarded")
        await access.open()
        #expect(access.signedInGame != nil)
    }

    @Test func aSignInCheckOutageKeepsTheSignInAndOffersRetry() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupFails = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        if case .signInUnreachable = access.status {} else { Issue.record("Expected the sign-in outage state") }
        #expect(access.signedOutNotice == nil, "An outage is not sign-out")
        let kept = try? store.signIn()
        #expect(kept != nil)
        backend.lookupFails = false
        backend.lookupGame = snapshot()
        await access.retrySignIn()
        #expect(access.signedInGame?.reply?.game.id == "game-example")
    }

    @Test(arguments: [false, true])
    func leavingDuringACheckIsNoOutageAndComingBackChecksAgain(alreadyConfirmed: Bool) async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        if alreadyConfirmed { await access.entryAppeared() }
        backend.holdLookup = true
        let visit = Task { await access.entryAppeared() }
        while backend.lookupGate == nil { await Task.yield() }
        visit.cancel()
        backend.releaseLookup()
        await visit.value
        switch access.status {
        case .checkingSignIn: #expect(!alreadyConfirmed)
        case .signedIn(let signed): #expect(!signed.outage)
        default: Issue.record("Leaving is no outage")
        }

        let checks = backend.requests.count
        await access.entryAppeared()
        #expect(backend.requests.count == checks + 1)
        #expect(access.signedInGame?.reply?.game.id == "game-example")
    }

    @Test func comingBackAfterAnOutageChecksAgain() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        backend.lookupFails = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.entryAppeared()
        backend.lookupFails = false
        await access.entryAppeared()
        #expect(access.signedInGame?.reply?.game.id == "game-example")
    }

    @Test func comingBackWhileChoosingANameOrSignedOutChangesNothing() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn(name: nil))
        let backend = FakeBackend()
        backend.lookupUnnamed = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.entryAppeared()
        let checks = backend.requests.count
        await access.entryAppeared()
        if case .choosingName = access.status {} else { Issue.record("The name is still being chosen") }
        #expect(backend.requests.count == checks)

        access.cancelNameChoice()
        await access.entryAppeared()
        if case .signedOut(nil) = access.status {} else { Issue.record("Still signed out") }
        #expect(backend.requests.count == checks)
    }

    @Test func aConfirmedInvalidSavedSignInClearsTheRecordAndShowsTheSignedOutMessage() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.invalidToken = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        #expect(access.signedOutNotice == .invalidSignIn)
        let cleared = try? store.signIn()
        #expect(cleared == nil)
        #expect(access.signedInGame == nil)
    }

    @Test func anOutstandingReplyFromTheOldSignInDoesNotRestoreItsView() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        backend.holdLookup = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        let opening = Task { await access.open() }
        while backend.lookupGate == nil { await Task.yield() }
        await access.signOut()
        #expect(access.signedOutNotice == nil)
        backend.releaseLookup()
        await opening.value
        if case .signedOut(nil) = access.status {} else { Issue.record("An old reply restored a signed-in view") }
        #expect(access.signedInGame == nil)
    }

    @Test func newestSignInOnAnotherPhoneRecoversLatestConfirmedGameOnThisFreshInstall() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: OnlineSignIn(endpoint: serviceAddress, playerToken: "newest-token", playerKey: "ada-sub", name: "Ada"))
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "playing", revision: 7)
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        #expect(access.signedInGame?.reply?.game.revision == 7)
        #expect(backend.requests.map(\.path) == ["/v1/me/game"])
        #expect(backend.requests.contains { $0.path == "/v1/me/joins" } == false, "No join request is reconstructed")
    }

    // MARK: - Google sign-in and name gate

    @Test func signInWithGoogleCreatesAPlayerAndOpensTheSuggestedNameScreen() async throws {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        let google = StubGoogle(subject: "ada-sub")
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: google)
        await access.open()
        await access.signInWithGoogle()
        guard case .choosingName(let choice) = access.status else {
            Issue.record("A new Player must choose a name before Join or Resume")
            return
        }
        #expect(choice.prefilled == "Ada")
        #expect(choice.isInitial)
        #expect(try store.signIn()?.name == nil, "The suggestion is never saved silently")
        #expect(try store.signIn()?.suggestedName == "Ada", "The suggestion is saved for reopening during name choice")
        let session = try #require(backend.requests.first { $0.path == "/v1/sessions" })
        #expect(session.authorization == nil)
        #expect(session.body?["nonce"] as? String == google.nonces.first)
        #expect(session.body?["idToken"] as? String == StubGoogle.token(subject: "ada-sub", nonce: google.nonces[0]))
        #expect(backend.requests.contains { $0.path == "/v1/me/name" } == false)
    }

    @Test func cancellingGoogleSignInReturnsToTheSignedOutEntryWithoutChangingAnything() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        let google = StubGoogle(outcome: .cancelled)
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: google)
        await access.open()
        await access.signInWithGoogle()
        if case .signedOut(nil) = access.status {} else { Issue.record("Expected the signed-out entry with no error") }
        let cleared = try? store.signIn()
        #expect(cleared == nil)
        #expect(backend.requests.isEmpty)
    }

    @Test func anUnsuccessfulGoogleSignInShowsTheGoogleFailureMessage() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle(outcome: .failed))
        await access.open()
        await access.signInWithGoogle()
        #expect(access.signedOutNotice == .signInFailed)
    }

    @Test func anInvalidSessionExchangeShowsTheGoogleFailureMessage() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.sessionStatus = 401
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.signInWithGoogle()
        #expect(access.signedOutNotice == .signInFailed)
        let cleared = try? store.signIn()
        #expect(cleared == nil)
    }

    @Test func anExchangeOutageKeepsTheNonceAndRetryResendsTheSameRequest() async throws {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.sessionFails = true
        let google = StubGoogle()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: google)
        await access.open()
        await access.signInWithGoogle()
        #expect(access.signedOutNotice == .serviceUnreachable)
        let cleared = try? store.signIn()
        #expect(cleared == nil)
        let first = try #require(backend.requests.first { $0.path == "/v1/sessions" })
        backend.sessionFails = false
        await access.retrySignIn()
        let sessionRequests = backend.requests.filter { $0.path == "/v1/sessions" }
        #expect(sessionRequests.count == 2)
        #expect(sessionRequests.first?.body?["nonce"] as? String == sessionRequests.last?.body?["nonce"] as? String)
        #expect(sessionRequests.first?.body?["idToken"] as? String == sessionRequests.last?.body?["idToken"] as? String)
        #expect(google.nonces.count == 1, "Retry reuses the exchange, not a new Google prompt")
        #expect(first.path == "/v1/sessions")
        if case .choosingName = access.status {} else { Issue.record("Expected the name screen after the retried exchange") }
    }

    @Test func signInWithAConfirmedNameShowsTheConfirmedGameStatus() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.sessionReply = makeSessionReply(name: "Ada", suggested: nil)
        backend.lookupGame = snapshot(state: "waiting", revision: 0)
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.signInWithGoogle()
        guard case .signedIn(let signed) = access.status, case .game = signed.game else {
            Issue.record("Expected a signed-in Player with their returned game")
            return
        }
        #expect(signed.name == "Ada")
        #expect((try? store.signIn())?.name == "Ada")
    }

    @Test func savingTheNamePersistsItAndUnblocksGameAccess() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.lookupUnnamed = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.signInWithGoogle()
        await access.saveName("  Ada  ")
        let put = backend.requests.first { $0.path == "/v1/me/name" }
        #expect(put?.body?["name"] as? String == "  Ada  ", "The entered text is sent for the service to normalise")
        #expect(put?.authorization == "Bearer player-token")
        #expect((try? store.signIn())?.name == "Ada")
        #expect((try? store.signIn())?.suggestedName == nil, "Saving the name clears the suggestion")
        #expect(access.signedInName == "Ada")
        if case .signedIn(let signed) = access.status, case .none = signed.game {} else {
            Issue.record("A confirmed name with no game offers Join")
        }
    }

    @Test func aTakenNameKeepsTheEnteredTextAndShowsTheTakenError() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.nameStatus = 409
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.signInWithGoogle()
        await access.saveName("Grace")
        #expect(access.nameError == .taken)
        if case .choosingName = access.status {} else { Issue.record("A taken name stays on the name screen") }
        #expect((try? store.signIn())?.name == nil)
    }

    @Test func anInvalidNameKeepsTheEnteredTextAndShowsTheInvalidError() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.nameStatus = 422
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.signInWithGoogle()
        await access.saveName("Ada 😀")
        #expect(access.nameError == .invalid)
        if case .choosingName = access.status {} else { Issue.record("An invalid name stays on the name screen") }
        #expect((try? store.signIn())?.name == nil)
    }

    @Test func aNameSaveOutageKeepsTheNameScreenAndRetriesTheSameConfirmedResult() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.nameFails = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.signInWithGoogle()
        await access.saveName("Ada")
        #expect(access.nameError == .unreachable)
        #expect((try? store.signIn())?.name == nil)
        backend.nameFails = false
        await access.saveName("Ada")
        #expect(access.nameError == nil)
        #expect(access.signedInName == "Ada")
    }

    @Test func backFromFirstTimeNameChoiceReturnsToTheSignedOutEntryWithoutChoosingAName() async {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.signInWithGoogle()
        access.cancelNameChoice()
        if case .signedOut(nil) = access.status {} else { Issue.record("Back returns to the signed-out entry") }
        let cleared = try? store.signIn()
        #expect(cleared == nil)
        #expect(backend.requests.contains { $0.path == "/v1/me/name" } == false)
    }

    @Test func renamingAConfirmedPlayerLeavesCapturedSeatNamesAndNativeBackUnchanged() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn(name: "Ada"))
        let backend = FakeBackend()
        let original = snapshot(state: "playing", revision: 2, names: ("Ada", "Grace"))
        backend.lookupGame = original
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        access.beginRename()
        guard case .choosingName(let choice) = access.status else {
            Issue.record("Change name opens the same name screen prefilled")
            return
        }
        #expect(choice.prefilled == "Ada")
        #expect(!choice.isInitial)
        access.cancelNameChoice()
        #expect(access.signedInName == "Ada")
        #expect(access.signedInGame?.reply?.game.names.white == "Ada")

        access.beginRename()
        backend.nextName = "Ada2"
        backend.lookupGame = original
        await access.saveName("Ada2")
        #expect(access.signedInName == "Ada2")
        #expect((try? store.signIn())?.name == "Ada2")
        #expect(access.signedInGame?.reply?.game.names.white == "Ada", "A rename never changes the captured Seat name")
        #expect(access.signedInGame?.reply?.game.names.black == "Grace")
    }

    // MARK: - Sign out

    @Test func signOutClearsLocalSignInEvenWhenTheServiceIsUnreachableAndLeavesTheGameAlone() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "waiting")
        let google = StubGoogle()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: google)
        await access.open()
        backend.signOutFails = true
        await access.signOut()
        if case .signedOut(nil) = access.status {} else { Issue.record("Expected signed out") }
        let cleared = try? store.signIn()
        #expect(cleared == nil)
        #expect(google.signOuts == 1)
        #expect(backend.requests.contains { $0.path.contains("cancel-waiting") || $0.path.contains("joins") } == false)
        #expect(backend.requests.contains { $0.method == "DELETE" && $0.path == "/v1/session" && $0.authorization == "Bearer player-token" })
        await access.open()
        if case .signedOut(nil) = access.status {} else { Issue.record("Sign-out survives reopening offline") }
    }

    // MARK: - Join, pending join, removal

    @Test func joinSavesThePendingJoinAndChosenTargetBeforeSendingAndShowsTheWaitingSeat() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        let waiting = snapshot(state: "waiting", revision: 0, names: ("Ada", nil), target: 7)
        backend.joinOutcomes = [.reply(seat: "white", game: waiting)]
        var savedWhenSent: OnlinePendingJoin?
        var statusWhenSent: OnlineAccess.PendingJoinStep?
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        backend.whenJoinArrives = {
            savedWhenSent = try? store.pendingJoin(for: "ada-sub")
            if case .signedIn(let signed) = access.status, case .pendingJoin(let step) = signed.game {
                statusWhenSent = step
            }
        }
        await access.open()
        await access.join(target: .seven)
        let joinRequest = try #require(backend.requests.first { $0.path == "/v1/me/joins" })
        #expect(savedWhenSent?.joinID == joinRequest.body?["joinId"] as? String)
        #expect(savedWhenSent?.playerKey == "ada-sub")
        #expect(savedWhenSent?.target == .seven)
        #expect(joinRequest.body?["target"] as? Int == 7)
        #expect(statusWhenSent == .checking)
        #expect(joinRequest.authorization == "Bearer player-token")
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
        let game = try #require(access.signedInGame)
        #expect(game.reply?.game.state == .waiting)
        #expect(game.reply?.seat == .white)
        #expect(game.reply?.game.match.target == 7)
        #expect(game.reply?.game.names.white == "Ada")
        #expect(game.reply?.game.names.black == nil)
    }

    @Test func aRetryWithoutASavedJoinSendsNothing() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.retryJoin()
        #expect(backend.requests.contains { $0.path == "/v1/me/joins" } == false)
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
        if case .signedIn(let signed) = access.status, case .none = signed.game {} else {
            Issue.record("No retry starts without a saved join")
        }
    }

    @Test func resumingAJoinLeftWhileItWasCheckedSendsItAgain() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.entryAppeared()
        backend.holdJoin = true
        let join = Task { await access.join(target: .seven) }
        while backend.joinGate == nil { await Task.yield() }
        await access.retryJoin()
        #expect(backend.requests.filter { $0.path == "/v1/me/joins" }.count == 1, "It is still being checked")

        // Back to Online play, which checks again as the join's screen goes, then Resume before that check answers.
        backend.holdLookup = true
        let check = Task { await access.entryAppeared() }
        while backend.lookupGate == nil { await Task.yield() }
        join.cancel()
        backend.releaseJoin()
        await join.value
        await access.retryJoin()

        let joins = backend.requests.filter { $0.path == "/v1/me/joins" }
        #expect(joins.count == 2)
        #expect(joins.first?.body?["joinId"] as? String == joins.last?.body?["joinId"] as? String)
        #expect(access.signedInGame != nil)
        backend.releaseLookup()
        await check.value
        #expect(access.signedInGame != nil)
    }

    @Test func aFreshJoinNeverReplacesASavedPendingJoin() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        backend.joinFails = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .seven)
        let saved = try #require(try store.pendingJoin(for: "ada-sub"))
        let joins = backend.requests.filter { $0.path == "/v1/me/joins" }.count
        await access.join(target: .fifteen)
        #expect(backend.requests.filter { $0.path == "/v1/me/joins" }.count == joins)
        #expect((try? store.pendingJoin(for: "ada-sub")) == saved)
    }

    @Test func aPendingJoinThatCannotBeSavedIsNotSent() async {
        let storage = InMemoryPlayerStorage()
        let store = OnlinePlayerStore.inMemory(signIn: signIn(), storage: storage)
        storage.savingAJoinFails = true
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .seven)
        #expect(backend.requests.contains { $0.path == "/v1/me/joins" } == false)
        if case .signedIn(let signed) = access.status, case .pendingJoin(.couldNotSave) = signed.game {} else {
            Issue.record("A join that could not be saved is not sent")
        }
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
    }

    /// Play reads the record for the sign-in, for a join already saved and again as it saves the new one.
    @Test(arguments: [1, 2, 3])
    func aJoinThatCouldNotBeSavedIsSentAsANewOneOnRetry(failingRead: Int) async throws {
        let storage = InMemoryPlayerStorage()
        let store = OnlinePlayerStore.inMemory(signIn: signIn(), storage: storage)
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        storage.failingRead = failingRead
        await access.join(target: .seven)
        #expect(backend.requests.contains { $0.path == "/v1/me/joins" } == false)
        #expect(!access.hasSavedPendingJoin, "Retry sends a new join")

        await access.join(target: .seven)
        let joins = backend.requests.filter { $0.path == "/v1/me/joins" }
        #expect(joins.count == 1)
        #expect(joins.first?.body?["target"] as? Int == 7)
        #expect(access.signedInGame != nil)
    }

    /// Retry reads the record for the sign-in, then for the saved join.
    @Test(arguments: [1, 2])
    func aSavedJoinThatCannotBeReadDuringOneRetryIsSentByTheNext(failingRead: Int) async throws {
        let storage = InMemoryPlayerStorage()
        let store = OnlinePlayerStore.inMemory(signIn: signIn(), storage: storage)
        let backend = FakeBackend()
        backend.joinFails = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .seven)
        let saved = try #require(try store.pendingJoin(for: "ada-sub"))

        storage.failingRead = failingRead
        await access.retryJoin()
        #expect(backend.requests.filter { $0.path == "/v1/me/joins" }.count == 1)
        #expect(access.hasSavedPendingJoin, "Retry still resolves the saved join")

        backend.joinFails = false
        backend.joinOutcomes = [.reply(seat: "white", game: snapshot(state: "waiting", names: ("Ada", nil), target: 7))]
        await access.retryJoin()
        let joins = backend.requests.filter { $0.path == "/v1/me/joins" }
        #expect(joins.count == 2)
        #expect(joins.last?.body?["joinId"] as? String == saved.joinID)
        #expect(joins.last?.body?["target"] as? Int == 7)
        #expect(access.signedInGame?.reply?.game.match.target == 7)
    }

    @Test func aLostJoinReplyStaysPendingAndReopenRetriesTheSameRequestAndTarget() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        backend.joinFails = true
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .seven)
        if case .signedIn(let signed) = access.status, case .pendingJoin(.noAnswer) = signed.game {} else {
            Issue.record("An unanswered join stays pending")
        }
        let first = try #require(backend.requests.first { $0.path == "/v1/me/joins" })
        let saved = try #require(try store.pendingJoin(for: "ada-sub"))
        #expect(saved.joinID == first.body?["joinId"] as? String)
        #expect(saved.target == .seven)
        #expect(first.body?["target"] as? Int == 7)

        backend.joinFails = false
        let waiting = snapshot(state: "waiting", revision: 0, seat: "black", names: (nil, "Ada"), target: 7)
        backend.joinOutcomes = [.reply(seat: "other-seat-not-used", game: waiting)]
        let relaunched = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await relaunched.open()
        // The saved pending join is available to check through Resume, not replaced by a new Join.
        if case .signedIn(let signed) = relaunched.status, case .pendingJoin(.notSent) = signed.game {} else {
            Issue.record("Reopening keeps the unresolved join available to check")
        }
        await relaunched.retryJoin()
        let joins = backend.requests.filter { $0.path == "/v1/me/joins" }
        #expect(joins.count == 2)
        #expect(joins.first?.body?["joinId"] as? String == joins.last?.body?["joinId"] as? String)
        #expect(joins.first?.body?["target"] as? Int == 7)
        #expect(joins.last?.body?["target"] as? Int == 7)
        #expect(joins.first?.authorization == joins.last?.authorization)
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
        #expect(relaunched.signedInGame?.reply?.game.state == .waiting)
        #expect(relaunched.signedInGame?.reply?.game.match.target == 7)
    }

    @Test func aChangedTargetRetryRefusalKeepsTheOriginalPendingJoinForRetry() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        let waiting = snapshot(state: "waiting", revision: 0, names: ("Ada", nil), target: 7)
        backend.joinOutcomes = [.refusal(status: 409, code: "joinIdReused"), .reply(seat: "white", game: waiting)]
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .seven)
        if case .signedIn(let signed) = access.status, case .pendingJoin(.noAnswer) = signed.game {} else {
            Issue.record("A refused retry leaves the join unresolved")
        }
        let saved = try #require(try store.pendingJoin(for: "ada-sub"))
        #expect(saved.target == .seven)
        await access.retryJoin()
        let joins = backend.requests.filter { $0.path == "/v1/me/joins" }
        #expect(joins.count == 2)
        #expect(joins.last?.body?["joinId"] as? String == saved.joinID)
        #expect(joins.last?.body?["target"] as? Int == 7)
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
        #expect(access.signedInGame?.reply?.game.match.target == 7)
    }

    @Test func aReplyWithAnUnsupportedTargetKeepsThePendingJoinForRetry() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        let bad = snapshot(state: "waiting", revision: 0, names: ("Ada", nil), target: 5)
        let good = snapshot(state: "waiting", revision: 0, names: ("Ada", nil), target: 7)
        backend.joinOutcomes = [.reply(seat: "white", game: bad), .reply(seat: "white", game: good)]
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .seven)
        if case .signedIn(let signed) = access.status, case .pendingJoin(.noAnswer) = signed.game {} else {
            Issue.record("An untranslatable reply leaves the join unresolved")
        }
        #expect((try? store.pendingJoin(for: "ada-sub"))?.target == .seven)
        await access.retryJoin()
        #expect(access.signedInGame?.reply?.game.match.target == 7)
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
    }

    @Test func joinThatWinsMatchingShowsTheStartedGame() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        let playing = snapshot(state: "playing", revision: 1, seat: "black", names: ("Grace", "Ada"))
        backend.joinOutcomes = [.reply(seat: "black", game: playing)]
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .fifteen)
        #expect(access.signedInGame?.reply?.game.state == .playing)
        #expect(access.signedInGame?.reply?.seat == .black)
        #expect(access.signedInGame?.reply?.game.names.black == "Ada")
        #expect(access.signedInGame?.reply?.game.names.white == "Grace")
    }

    @Test func joinActiveGameClearsThePendingJoinAndShowsTheCurrentGame() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        let playing = snapshot(state: "playing", revision: 3)
        backend.joinOutcomes = [.refusal(status: 409, code: "activeGame")]
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        backend.lookupGame = playing
        await access.join(target: .fifteen)
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
        #expect(access.signedInGame?.reply?.game.revision == 3)
    }

    /// The Player is already in a match this phone doesn't know about, such as one joined on another phone.
    @Test(arguments: [false, true])
    func aJoinRefusedForAnActiveGameCanBeRetriedAfterAFailedLookup(fromRetry: Bool) async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        if fromRetry {
            backend.joinFails = true
            await access.join(target: .seven)
            backend.joinFails = false
        }
        backend.joinOutcomes = [.refusal(status: 409, code: "activeGame"), .refusal(status: 409, code: "activeGame")]
        backend.lookupFails = true
        if fromRetry { await access.retryJoin() } else { await access.join(target: .seven) }
        if case .signedIn(let signed) = access.status, case .pendingJoin(.noAnswer) = signed.game {} else {
            Issue.record("The screen offers Retry")
        }
        let saved = try store.pendingJoin(for: "ada-sub")
        #expect(saved?.target == .seven, "Retry still has the join to check")

        backend.lookupFails = false
        backend.lookupGame = snapshot(id: "joined-elsewhere", revision: 3)
        await access.retryJoin()
        #expect(access.signedInGame?.id == "joined-elsewhere")
        #expect(try store.pendingJoin(for: "ada-sub") == nil)
        let joinIDs = backend.requests.filter { $0.path == "/v1/me/joins" }.map { $0.body?["joinId"] as? String }
        #expect(joinIDs.count == (fromRetry ? 3 : 2))
        #expect(Set(joinIDs) == [saved?.joinID])
    }

    @Test func anExpiredJoinShowsExpiryAllowsJoinAgainAndClearsThePendingJoin() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = nil
        backend.joinOutcomes = [.refusal(status: 410, code: "gameExpired")]
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        await access.join(target: .fifteen)
        guard case .signedIn(let signed) = access.status, case .gone(.expired) = signed.game else {
            Issue.record("An expired wait is reported as expiry")
            return
        }
        #expect((try? store.pendingJoin(for: "ada-sub")) == nil)
        let waiting = snapshot(state: "waiting", revision: 0)
        backend.joinOutcomes = [.reply(seat: "white", game: waiting)]
        await access.join(target: .fifteen)
        #expect(access.signedInGame?.reply?.game.state == .waiting)
    }

    @Test func lookupRemovalShowsGoneAndAllowsAFreshJoin() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        backend.lookupGame = nil
        backend.lookupRemoval = "gameRemoved"
        await access.foreground()
        guard case .signedIn(let signed) = access.status, case .gone(.removed) = signed.game else {
            Issue.record("A confirmed removal is not absence or an outage")
            return
        }
        let keptSignIn = try? store.signIn()
        #expect(keptSignIn != nil, "A removed game keeps the saved sign-in")
        let waiting = snapshot(state: "waiting", revision: 0)
        backend.lookupRemoval = nil
        backend.joinOutcomes = [.reply(seat: "white", game: waiting)]
        await access.join(target: .fifteen)
        #expect(access.signedInGame?.reply?.game.state == .waiting)
    }

    @Test func aLookupOutageDuringPlayKeepsTheSavedSignInAndRetryRecovers() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        backend.lookupFails = true
        await access.foreground()
        guard case .signedIn(let signed) = access.status else {
            Issue.record("An outage does not sign the Player out")
            return
        }
        #expect(signed.outage)
        #expect(signed.game.isGame, "The last confirmed game status is preserved")
        let keptSignIn = try? store.signIn()
        #expect(keptSignIn != nil)
        backend.lookupFails = false
        await access.foreground()
        guard case .signedIn(let refreshed) = access.status else { return }
        #expect(!refreshed.outage)
        #expect(refreshed.game.isGame)
    }

    @Test func aLostReadinessReplyIsReplayedAfterReopeningOnTheSwappedBoard() async throws {
        let account = "online-ready-\(UUID().uuidString)"
        let storage = KeychainOnlinePlayerStorage(account: account)
        let store = OnlinePlayerStore(storage: storage)
        defer { try? storage.removeForTesting() }
        try store.saveSignIn(signIn())
        let backend = FakeBackend()
        backend.lookupGame = try matchFixture("lookup-between-games")
        let first = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await first.open()
        let board = try #require(first.signedInGame)
        await board.refresh()
        #expect(board.canStartNextGame)
        #expect(!board.canResign)
        #expect(board.canLeaveMatch)
        let old = try #require(board.reply?.game)
        backend.actionFails = true
        await board.startNextGame()
        #expect(board.connection == .disconnected)
        #expect(board.reply?.game == old)
        #expect(try store.pendingAction(for: "ada-sub", matchID: old.match.id)?.gameId == old.id)

        let swapped = try matchFixture("next-game-retry")
        backend.lookupGame = swapped
        backend.actionFails = false
        backend.acceptedAction = (15, swapped)
        let reopened = OnlineAccess(store: OnlinePlayerStore(storage: KeychainOnlinePlayerStorage(account: account)), transport: backend,
                                    address: TestAddress(), google: StubGoogle())
        await reopened.open()
        let newBoard = try #require(reopened.signedInGame)
        #expect(newBoard.reply?.seat == .black)
        await newBoard.refresh()
        let actions = backend.requests.filter { $0.path == "/v1/me/game/actions" }
        #expect(actions.count == 2)
        #expect(actions.first?.body as NSDictionary? == actions.last?.body as NSDictionary?)
        #expect(actions.last?.body?["kind"] as? String == "nextGame")
        #expect(actions.last?.body?["gameId"] as? String == old.id)
        #expect(actions.last?.body?["expectedRevision"] as? Int == 14)
        #expect(try store.pendingAction(for: "ada-sub", matchID: old.match.id) == nil)
        #expect(newBoard.connection == .current)
        #expect(newBoard.reply?.game.revision == 16)
        #expect(newBoard.position == .opening)
        #expect(newBoard.reply?.game.stake == 1)
        #expect(newBoard.reply?.game.match[.black] == 1)
        #expect(newBoard.reply?.game.match[.white] == 0)
        #expect(newBoard.reply?.game.names.name(for: .black) == "Ada")
        #expect(!newBoard.canStartNextGame)

        backend.lookupGame = try matchFixture("next-game-ready")
        await newBoard.refresh(polling: true)
        #expect(newBoard.reply?.game.revision == 16)
        #expect(newBoard.reply?.seat == .black)
    }

    @Test func aLostRequeueIsNotDiscardedByThePreviousCompletedMatchOnReopen() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "matchOver", revision: 17)
        let first = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await first.open()
        backend.joinFails = true
        await first.join(target: .seven)
        let pending = try #require(try store.pendingJoin(for: "ada-sub"))
        #expect(pending.target == .seven)

        let reopened = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await reopened.open()
        #expect(reopened.signedInGame == nil)
        #expect(try store.pendingJoin(for: "ada-sub") == pending)
        backend.joinFails = false
        backend.joinOutcomes = [.reply(seat: "white", game: snapshot(id: "new-game", state: "waiting", names: ("Ada", nil), target: 7))]
        await reopened.retryJoin()
        #expect(reopened.signedInGame?.reply?.game.id == "new-game")
        #expect(reopened.signedInGame?.reply?.game.match.target == 7)
        let requeues = backend.requests.filter { $0.path == "/v1/me/joins" }
        #expect(requeues.map { $0.body?["joinId"] as? String } == [pending.joinID, pending.joinID])
        #expect(requeues.map { $0.body?["target"] as? Int } == [7, 7])
        #expect(try store.pendingJoin(for: "ada-sub") == nil)
    }

    @Test func aCompletedMatchAllowsAnotherJoinWithoutChangingTheSavedSignIn() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "matchOver", revision: 5)
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        #expect(access.signedInGame?.reply?.game.state == .matchOver)
        let nextWaiting = snapshot(id: "game-2", state: "waiting", revision: 0, names: ("Ada", nil), target: 3)
        backend.joinOutcomes = [.reply(seat: "white", game: nextWaiting)]
        await access.join(target: .three)
        #expect(access.signedInGame?.reply?.game.id == "game-2")
        #expect(access.signedInGame?.reply?.game.match.target == 3)
        #expect(backend.requests.contains { $0.path == "/v1/me/joins" && $0.body?["target"] as? Int == 3 })
    }

    @Test func aPlayerCanOnlyCancelExplicitlyAndUncertainCancellationRetriesTheSameRequest() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "waiting", revision: 0, names: ("Ada", nil))
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        let game = try #require(access.signedInGame)
        #expect(backend.requests.contains { $0.path == "/v1/me/cancel-waiting" } == false,
                "Opening a waiting game does not cancel it")
        await game.refresh()
        backend.cancelFails = true
        await game.cancelWaiting()
        #expect(game.connection == .disconnected)
        let first = try #require(backend.requests.first { $0.path == "/v1/me/cancel-waiting" })
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "game-example") == first.body?["cancelId"] as? String)

        backend.cancelFails = false
        let matchedGame = snapshot(state: "playing", revision: 1)
        backend.cancelMatched = (seat: "white", game: matchedGame)
        let relaunched = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await relaunched.open()
        let reopened = try #require(relaunched.signedInGame)
        await reopened.refresh()
        let cancels = backend.requests.filter { $0.path == "/v1/me/cancel-waiting" }
        #expect(cancels.count == 2)
        #expect(cancels.first?.body?["cancelId"] as? String == cancels.last?.body?["cancelId"] as? String)
        #expect(cancels.first?.authorization == cancels.last?.authorization)
        #expect(reopened.connection == .current)
        #expect(reopened.reply?.game.state == .playing)
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "game-example") == nil)
    }

    @Test func aConfirmedCancellationClearsTheWaitingGameAndAllowsAFreshJoin() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "waiting", revision: 0, names: ("Ada", nil))
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        let game = try #require(access.signedInGame)
        await game.refresh()
        await game.cancelWaiting()
        #expect(game.connection == .unavailable)
        #expect(game.cancelled)
        guard case .signedIn(let signed) = access.status, case .gone(.cancelled) = signed.game else {
            Issue.record("A confirmed cancellation is known to the entry")
            return
        }
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "game-example") == nil)
        let waiting = snapshot(id: "game-3", state: "waiting", revision: 0, names: ("Ada", nil))
        backend.joinOutcomes = [.reply(seat: "white", game: waiting)]
        await access.join(target: .fifteen)
        #expect(access.signedInGame?.reply?.game.id == "game-3")
    }

    /// Resume opens the match as it was before the check still running, so the board isn't the copy the check makes.
    @Test(arguments: [true, false])
    func aMatchLostOnABoardOpenedDuringACheckIsKnownToTheEntry(checkEndsFirst: Bool) async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot(state: "waiting", revision: 0, names: ("Ada", nil))
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        let board = try #require(access.signedInGame)
        backend.holdLookup = true
        let check = Task { await access.foreground() }
        while backend.lookupGate == nil { await Task.yield() }
        if checkEndsFirst {
            backend.releaseLookup()
            await check.value
        }

        await board.refresh()
        await board.cancelWaiting()
        #expect(board.cancelled)
        guard case .signedIn(let signed) = access.status, case .gone(.cancelled) = signed.game else {
            Issue.record("The entry learns of the cancellation")
            return
        }

        backend.releaseLookup()
        await check.value
        #expect(access.signedInGame == nil, "A late answer doesn't bring the cancelled match back")
    }

    @Test func anInvalidSignInOnABoardOpenedDuringACheckSignsOut() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        let board = try #require(access.signedInGame)
        await access.foreground()

        backend.invalidToken = true
        await board.refresh()
        #expect(access.signedOutNotice == .invalidSignIn)
    }

    @Test func anOldBoardsInvalidSignInLeavesTheNextPlayerSignedIn() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let google = StubGoogle(subject: "grace-sub")
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: google)
        await access.open()
        let board = try #require(access.signedInGame)
        await access.signOut()
        backend.sessionReply = makeSessionReply(token: "grace-token", name: "Grace", suggested: nil)
        await access.signInWithGoogle()

        backend.invalidToken = true
        await board.refresh()
        #expect(access.signedOutNotice == nil)
        #expect(access.signedInName == "Grace")
    }

    @Test func aNameCanBeChangedAgainWhileTheMatchIsChecked() async {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.entryAppeared()
        access.beginRename()
        backend.holdLookup = true
        let save = Task { await access.saveName("Grace") }
        while backend.lookupGate == nil { await Task.yield() }

        access.beginRename()
        #expect(!access.savingName)
        await access.saveName("Ada")
        #expect(access.signedInName == "Ada")

        backend.releaseLookup()
        await save.value
        #expect(!access.savingName)
        #expect(access.signedInName == "Ada", "The first name's check changes nothing")
    }

    @Test func pendingRequestsAreNeverShownOrReplayedUnderAnotherPlayer() async throws {
        let store = OnlinePlayerStore.inMemory()
        let backend = FakeBackend()
        backend.sessionReply = makeSessionReply(token: "ada-token", name: "Ada", suggested: nil)
        let google = StubGoogle(subject: "ada-sub")
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: google)
        await access.open()
        await access.signInWithGoogle()
        // Fracture the join so a Pending join stays saved under Ada.
        backend.lookupGame = nil
        backend.joinFails = true
        await access.join(target: .fifteen)
        let adaJoin = try #require(try store.pendingJoin(for: "ada-sub"))
        await access.signOut()
        let kept = try? store.pendingJoin(for: "ada-sub")
        #expect(kept != nil, "Signing out keeps the Player's pending join")

        google.subject = "grace-sub"
        backend.sessionReply = makeSessionReply(token: "grace-token", name: "Grace", suggested: nil)
        backend.joinFails = false
        await access.open()
        await access.signInWithGoogle()
        let oldJoin = try? store.pendingJoin(for: "ada-sub")
        #expect(oldJoin == nil, "A new Player's sign-in clears the old Player's request")
        let waiting = snapshot(id: "game-grace", state: "waiting", revision: 0, names: ("Grace", nil))
        backend.joinOutcomes = [.reply(seat: "white", game: waiting)]
        await access.join(target: .fifteen)
        let joins = backend.requests.filter { $0.path == "/v1/me/joins" }
        #expect(joins.last?.body?["joinId"] as? String != adaJoin.joinID)
        #expect(joins.last?.authorization == "Bearer grace-token")
        #expect(access.signedInGame?.reply?.game.id == "game-grace")
    }

    @Test func reopeningAfterRemovalClearsTheOldGamesPendingRequestsBeforeAFreshJoin() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let oldAction = OnlineAction(actionId: UUID().uuidString, gameId: "game-1", expectedRevision: 1, kind: "resign", from: nil, to: nil, promotion: nil)
        try store.savePendingAction(oldAction, for: "ada-sub", matchID: "game-example")
        let backend = FakeBackend()
        backend.lookupRemoval = "gameRemoved"
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        guard case .signedIn(let signed) = access.status, case .gone(.removed) = signed.game else {
            Issue.record("A removed game is reported on reopening")
            return
        }
        #expect(try store.pendingAction(for: "ada-sub", matchID: "game-example") == nil)
        #expect(try store.pendingCancellation(for: "ada-sub", matchID: "game-example") == nil)
        backend.lookupRemoval = nil
        let waiting = snapshot(id: "game-new", state: "waiting", revision: 0, names: ("Ada", nil))
        backend.joinOutcomes = [.reply(seat: "white", game: waiting)]
        await access.join(target: .fifteen)
        #expect(access.signedInGame?.reply?.game.id == "game-new")
    }

    @Test func aGameRemovedWhileOpenIsHiddenFromTheEntryAndAllowsAFreshJoin() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        let game = try #require(access.signedInGame)
        await game.refresh()
        backend.lookupRemoval = "gameExpired"
        await game.refresh()
        #expect(game.connection == .unavailable)
        #expect(game.expired)
        guard case .signedIn(let signed) = access.status, case .gone(.expired) = signed.game else {
            Issue.record("The entry learns of the removal")
            return
        }
        let waiting = snapshot(id: "game-fresh", state: "waiting", revision: 0)
        backend.lookupRemoval = nil
        backend.joinOutcomes = [.reply(seat: "white", game: waiting)]
        await access.join(target: .fifteen)
        #expect(access.signedInGame?.reply?.game.id == "game-fresh")
    }

    @Test func anInvalidSignInDuringPlayHidesTheBoardAndPendingActionStaysPlayerScoped() async throws {
        let store = OnlinePlayerStore.inMemory(signIn: signIn())
        let backend = FakeBackend()
        backend.lookupGame = snapshot()
        let access = OnlineAccess(store: store, transport: backend, address: TestAddress(), google: StubGoogle())
        await access.open()
        let game = try #require(access.signedInGame)
        await game.refresh()
        backend.invalidToken = true
        await game.refresh()
        #expect(access.signedOutNotice == .invalidSignIn)
        #expect(access.signedInGame == nil)
        let clearedSignIn = try? store.signIn()
        #expect(clearedSignIn == nil)
        #expect(game.connection != .current, "Cached game data is not presented as current after sign-out")
    }
}

private let serviceAddress = URL(string: "https://service.test")!

private func signIn(name: String? = "Ada", token: String = "player-token", key: String = "ada-sub",
                    suggestedName: String? = nil) -> OnlineSignIn {
    OnlineSignIn(endpoint: serviceAddress, playerToken: token, playerKey: key, name: name, suggestedName: suggestedName)
}

private func makeSessionReply(token: String = "player-token", name: String?, suggested: String?) -> [String: Any] {
    [
        "playerToken": token,
        "player": ["name": name.map { $0 as Any } ?? NSNull()],
        "suggestedName": suggested.map { $0 as Any } ?? NSNull(),
        "game": NSNull(),
    ]
}

private final class OnlineMatchFixtureBundle: NSObject {}

private func matchFixture(_ name: String) throws -> [String: Any] {
    let url = try #require(Bundle(for: OnlineMatchFixtureBundle.self).url(forResource: name, withExtension: "json"))
    let fixture = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    let reply = try #require(fixture["response"] as? [String: Any])
    return try #require(reply["game"] as? [String: Any])
}

private func snapshot(id: String = "game-example", state: String = "playing", revision: Int = 0,
                      seat: String = "white", names: (String?, String?) = ("Ada", "Grace"),
                      target: Int = 15) -> [String: Any] {
    let fen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    var game: [String: Any] = [
        "id": id, "revision": revision, "seat": seat, "state": state,
        "fen": fen, "inCheck": false,
        "captures": ["white": [String](), "black": [String]()],
        "stake": 1, "nextDoubler": NSNull(), "pendingDouble": NSNull(),
        "pendingDraw": NSNull(), "offerDrawAvailable": false, "drawDeclined": false,
        "result": NSNull(), "legalMoves": [[String: String]](), "moveHistory": [[String: String]](),
        "pendingAutomatic": NSNull(), "automaticOutcome": NSNull(),
        "clocks": ["remainingMs": ["white": 600_000, "black": 600_000], "running": NSNull()],
        "match": ["id": id, "target": target, "scoreHalfPoints": ["white": 0, "black": 0],
                  "ready": NSNull(), "result": NSNull()],
        "names": ["white": names.0.map { $0 as Any } ?? NSNull(), "black": names.1.map { $0 as Any } ?? NSNull()],
    ]
    if state == "matchOver" {
        game["match"] = ["id": id, "target": target, "scoreHalfPoints": ["white": target * 2, "black": 0],
                         "ready": NSNull(), "result": ["reason": "targetReached", "winner": "white"]]
        game["result"] = ["winner": "white", "reason": "resignation", "awardHalfPoints": ["white": 2, "black": 0]]
    }
    if state == "waiting" {
        game["fen"] = NSNull()
        game["inCheck"] = NSNull()
    }
    return game
}

private extension OnlineAccess.GameState {
    var isGame: Bool {
        if case .game = self { return true }
        return false
    }
}

/// The contract's HTTP routes in memory, with per-test outcomes and request evidence.
@MainActor private final class FakeBackend: OnlineTransport {
    struct Request {
        let method: String
        let path: String
        let body: [String: Any]?
        let authorization: String?
    }
    enum JoinOutcome {
        case reply(seat: String, game: [String: Any])
        case refusal(status: Int, code: String)
    }
    private(set) var requests: [Request] = []
    var invalidToken = false
    var sessionReply: [String: Any] = makeSessionReply(name: nil, suggested: "Ada")
    var sessionStatus: Int?
    var sessionFails = false
    var lookupGame: [String: Any]?
    var lookupRemoval: String?
    var lookupUnnamed = false
    var lookupFails = false
    var holdLookup = false
    var lookupGate: CheckedContinuation<Void, Never>?
    var nameStatus: Int?
    var nameFails = false
    var nextName: String?
    var joinOutcomes: [JoinOutcome] = []
    var joinFails = false
    var whenJoinArrives: () -> Void = {}
    var holdJoin = false
    var joinGate: CheckedContinuation<Void, Never>?
    var cancelFails = false
    var cancelMatched: (seat: String, game: [String: Any])?
    var actionFails = false
    var acceptedAction: (revision: Int, game: [String: Any])?
    var actionRejectStatus: Int?
    var signOutFails = false

    func releaseJoin() {
        joinGate?.resume()
        joinGate = nil
    }

    func releaseLookup() {
        lookupGate?.resume()
        lookupGate = nil
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let method = request.httpMethod ?? "GET"
        let path = request.url?.path ?? ""
        let body = request.httpBody.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
        let authorization = request.value(forHTTPHeaderField: "Authorization")
        requests.append(Request(method: method, path: path, body: body, authorization: authorization))

        if method == "DELETE" && path == "/v1/session" {
            if signOutFails { throw URLError(.cannotConnectToHost) }
            return respond(request, 204, nil)
        }
        if method == "POST" && path == "/v1/sessions" {
            if sessionStatus == 401 { return respond(request, 401, ["error": "invalidCredential"]) }
            if sessionFails { throw URLError(.cannotConnectToHost) }
            lookupUnnamed = ((sessionReply["player"] as? [String: Any])?["name"] as? String) == nil
            return respond(request, 200, sessionReply)
        }
        if invalidToken { return respond(request, 401, ["error": "invalidCredential"]) }
        switch (method, path) {
        case ("GET", "/v1/me/game"):
            if holdLookup {
                holdLookup = false
                await withCheckedContinuation { lookupGate = $0 }
                // As URLSession does once the screen that asked has gone.
                if Task.isCancelled { throw URLError(.cancelled) }
            }
            if lookupFails { throw URLError(.cannotConnectToHost) }
            if let lookupRemoval { return respond(request, 410, ["error": lookupRemoval]) }
            if lookupUnnamed { return respond(request, 422, ["error": "actionNotAllowed"]) }
            return respond(request, 200, ["game": lookupGame.map { $0 as Any } ?? NSNull()])
        case ("PUT", "/v1/me/name"):
            if let nameStatus {
                switch nameStatus {
                case 409: return respond(request, 409, ["error": "nameTaken"])
                case 422: return respond(request, 422, ["error": "invalidName"])
                default: return respond(request, nameStatus, ["error": "tryLater"])
                }
            }
            if nameFails { throw URLError(.cannotConnectToHost) }
            let entered = body?["name"] as? String ?? ""
            let normalized = nextName ?? entered.trimmingCharacters(in: .whitespacesAndNewlines)
            lookupUnnamed = false
            return respond(request, 200, ["player": ["name": normalized], "game": lookupGame.map { $0 as Any } ?? NSNull()])
        case ("POST", "/v1/me/joins"):
            whenJoinArrives()
            if holdJoin {
                holdJoin = false
                await withCheckedContinuation { joinGate = $0 }
                if Task.isCancelled { throw URLError(.cancelled) }
            }
            if joinFails { throw URLError(.cannotConnectToHost) }
            let outcome = joinOutcomes.isEmpty ? JoinOutcome.reply(seat: "white", game: snapshot(state: "waiting", names: ("Ada", nil))) : joinOutcomes.removeFirst()
            switch outcome {
            case .reply(let seat, let game):
                lookupGame = game
                let snapshotSeat = game["seat"] as? String ?? seat
                return respond(request, 200, ["seat": snapshotSeat, "game": game])
            case .refusal(let status, let code):
                return respond(request, status, ["error": code])
            }
        case ("POST", "/v1/me/cancel-waiting"):
            if cancelFails { throw URLError(.cannotConnectToHost) }
            if let cancelMatched {
                lookupGame = cancelMatched.game
                return respond(request, 200, ["outcome": "matched", "seat": cancelMatched.seat, "game": cancelMatched.game])
            }
            return respond(request, 200, ["outcome": "cancelled"])
        case ("POST", "/v1/me/game/actions"):
            if actionFails { throw URLError(.cannotConnectToHost) }
            if let actionRejectStatus {
                let code = actionRejectStatus == 409 ? "staleRevision" : "actionNotAllowed"
                return respond(request, actionRejectStatus, ["error": code])
            }
            if let acceptedAction {
                return respond(request, 200, ["seat": acceptedAction.game["seat"] as? String ?? "white",
                                              "acceptedRevision": acceptedAction.revision, "game": acceptedAction.game])
            }
            var game = lookupGame ?? snapshot(revision: 0)
            let seat = game["seat"] as? String ?? "white"
            let accepted = (game["revision"] as? Int ?? 0) + 1
            game["revision"] = accepted
            lookupGame = game
            return respond(request, 200, ["seat": seat, "acceptedRevision": accepted, "game": game])
        default:
            return respond(request, 400, ["error": "invalidRequest"])
        }
    }

    private func respond(_ request: URLRequest, _ status: Int, _ object: Any?) -> (Data, HTTPURLResponse) {
        let data = object.map { try! JSONSerialization.data(withJSONObject: $0) } ?? Data()
        return (data, HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
}

/// The saved record in memory, with injectable failures.
@MainActor private final class InMemoryPlayerStorage: OnlinePlayerRecordStorage {
    struct Failure: Error {}
    private var saved: OnlinePlayerRecord?
    var unreadable = false
    var savingAJoinFails = false
    /// The one read that fails from here: 1 is the next.
    var failingRead: Int?

    func read() throws -> OnlinePlayerRecord? {
        if let left = failingRead {
            failingRead = left > 1 ? left - 1 : nil
            if left == 1 { throw Failure() }
        }
        if unreadable { throw Failure() }
        return saved
    }

    func write(_ record: OnlinePlayerRecord) throws {
        if savingAJoinFails, let join = record.pendingJoin, join != saved?.pendingJoin { throw Failure() }
        saved = record
    }
}

private extension OnlinePlayerStore {
    @MainActor static func inMemory(signIn: OnlineSignIn? = nil, storage: InMemoryPlayerStorage = InMemoryPlayerStorage()) -> OnlinePlayerStore {
        let store = OnlinePlayerStore(storage: storage)
        if let signIn { try! store.saveSignIn(signIn) }
        return store
    }
}

@MainActor private final class StubGoogle: GoogleSignInProvider {
    enum Outcome { case success, cancelled, failed }
    var subject: String
    var outcome: Outcome
    private(set) var nonces: [String] = []
    private(set) var signOuts = 0

    init(subject: String = "ada-sub", outcome: Outcome = .success) {
        self.subject = subject
        self.outcome = outcome
    }

    func signIn(nonce: String) async throws -> String {
        nonces.append(nonce)
        switch outcome {
        case .success: return Self.token(subject: subject, nonce: nonce)
        case .cancelled: throw GoogleSignInError.cancelled
        case .failed: throw GoogleSignInError.failed
        }
    }

    func signOut() { signOuts += 1 }

    nonisolated static func token(subject: String, nonce: String) -> String {
        func encode(_ object: [String: String]) -> String {
            let data = try! JSONSerialization.data(withJSONObject: object, options: .sortedKeys)
            return data.base64EncodedString()
                .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
                .replacingOccurrences(of: "=", with: "")
        }
        return "\(encode(["alg": "RS256"])).\(encode(["sub": subject, "nonce": nonce])).test-signature"
    }
}

@MainActor private final class TestAddress: OnlineServerAddress {
    var url: URL? = serviceAddress
    func current() -> URL? { url }
}
