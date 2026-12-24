import SwiftUI

/// One online match's board. Its owner, `OnlineJoinScreen`, shows a signed-out message instead and returns to Online
/// play's fresh target choice when `playAgain` is called.
struct OnlineBoardScreen: View {
    let game: OnlineGame
    let playAgain: () -> Void
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.goHome) private var goHome
    /// The game shown when Resign was tapped, which the confirmed resignation is tied to.
    @State private var confirmingResignation: OnlineSnapshot?
    /// The game shown when Leave match was tapped.
    @State private var leavingMatch: OnlineSnapshot?
    /// The game shown when Leave match was tapped in More, whose confirmation opens once More has closed.
    @State private var leaveAfterMore: OnlineSnapshot?
    @State private var showingMore = false
    /// The last draw offer announced since this board opened, so that it is announced in full once (online-game#C58).
    @State private var announcedOffer: String?
    /// The band's last change was announced while disconnected, so only its Clock line can be news (online-game#C38).
    @State private var announcedOffline = false
    @AccessibilityFocusState private var moreFocused: Bool
    @AccessibilityFocusState private var headlineFocused: Bool
    @State private var cubeArena = CubeArena()
    @State private var safeguard = TapSafeguard()

    /// Whether a confirmation is open over the board, which pauses everything under it.
    private var confirming: Bool {
        confirmingResignation != nil || leavingMatch != nil
    }

    var body: some View {
        Group {
            if game.reply?.game.state == .waiting {
                OnlineWaitingScreen(game: game)
            } else if game.reply == nil {
                noGameContent
            } else {
                boardContent
            }
        }
        .tapSafeguard(safeguard)
        .background(Theme.paper)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            // The confirmed target is the title while waiting and on the board (online-game#C32, C42), announced with
            // point units; the connection chip is at the end of the bar on both (online-game Screens and surfaces).
            if game.reply != nil {
                ToolbarItem(placement: .principal) {
                    Text(game.title)
                        .typeStyle(.navigationTitle)
                        .foregroundStyle(Theme.ink)
                        .accessibilityLabel(game.titleSpoken)
                        .accessibilityIdentifier("matchTitle")
                        .fixedSize()
                        // At the standard text size a 390-point-wide phone is 2 points short of the bar's own gaps round
                        // "Match to 15", and the system then drops Back's name (home#C12). The title is drawn as wide.
                        .padding(.horizontal, -2)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    ConnectionChip(connection: game.connection)
                }
                .sharedBackgroundVisibility(.hidden)
            }
        }
        .namedOnBack("Online play")
        // A double, an automatic double, the end of the game or losing the connection closes Resign's confirmation
        // without resigning; a move, a draw offer or its answer leaves it open (online-game#C38, C46).
        .onChange(of: game.canResign) { _, canResign in
            if !canResign { confirmingResignation = nil }
        }
        // Losing the connection or the end of the match closes Leave match's without leaving, or stops it opening once
        // More has closed (online-game#C38).
        .onChange(of: game.canLeaveMatch) { _, canLeaveMatch in
            if !canLeaveMatch {
                leavingMatch = nil
                leaveAfterMore = nil
            }
        }
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            await game.refreshWhileVisible()
        }
        // The board opens at the latest position after leaving the screen or the app (online-game#C81). An app that is only
        // inactive, as under Control Centre, hasn't been left.
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { game.returnToLatest() }
        }
        .onDisappear { game.returnToLatest() }
    }

    /// No confirmed game to show: still checking, or it couldn't be confirmed, or the service says it's gone.
    private var noGameContent: some View {
        OutsideGameScreen(String(localized: "Online play")) {
            switch game.connection {
            case .checking, .unconfirmed:
                OutsideGameParagraph(String(localized: "Checking game…"))
            case .disconnected:
                OutsideGameParagraph(String(localized: "Couldn’t confirm the latest game state."))
            case .unavailable:
                OutsideGameParagraph(removalText)
            case .current:
                EmptyView()
            }
        } buttons: {
            switch game.connection {
            case .disconnected:
                Button("Retry") { Task { await game.refresh() } }
                    .primaryButton()
            case .checking, .unconfirmed, .unavailable, .current:
                EmptyView()
            }
        }
    }

    private var removalText: String {
        if game.cancelled { return String(localized: "Your waiting game was cancelled.") }
        if game.expired { return String(localized: "Your waiting game expired.") }
        return String(localized: "This match is no longer available.")
    }

    // MARK: Game screen

    /// The game screen from this phone's point of view (online-game#C40; design 2.1–5.6): your strip at the bottom, the
    /// band above, and the band below's two rows, the actions right under your strip and the answer row at the bottom.
    @ViewBuilder private var boardContent: some View {
        if let reply = game.reply, let latest = reply.game.position, let shown = game.shown {
            GameScreenLayout(sideAtBottom: reply.seat, arena: cubeArena) {
                BandAbove(content: game.bandAbove, reserving: game.reservedBands, focus: $headlineFocused) {
                    EmptyView()
                }
            } strip: { side in
                PlayerStrip(side: side, name: game.stripName(side), score: game.stripScore(side), captures: reply.game.captures,
                            lead: MaterialLead(in: latest), tag: game.tag(on: side),
                            tagIdentifier: "tag-\(side.rawValue)", clock: { game.clock(on: side) },
                            cube: shownCube.flatMap { $0.place == .strip(side) ? $0 : nil }, performCube: performCube)
            } board: { width in
                board(shown, seat: reply.seat)
                    .frame(width: width, height: width)
                    .confirmationOver(confirming) {
                        SafeguardedControls(safeguard, key: [confirmingResignation != nil, leavingMatch != nil]) { guarded in
                            confirmationDialog(guarded)
                        }
                    }
            } below: {
                bandBelow
            } actions: {
                actionsRow
                    .fixedSize(horizontal: false, vertical: true)
            } answers: {
                // Stacked, the answers follow the band above.
                answerRow
                    .fixedSize(horizontal: false, vertical: true)
            }
            // While looking back, a quick tap on anything but a button goes to the latest position and does nothing
            // else (online-game#C80). An open confirmation pauses it with everything else under it.
            .contentShape(Rectangle())
            .gesture(TapGesture().onEnded { safeguard.ifQuick(game.returnToLatest) },
                     isEnabled: game.isLookingBack && !confirming)
            .background(ClockCountdown(clocks: game.clocks, onBoard: true))
            .announcing(game.lowTimeAnnouncement?.text, once: game.lowTimeAnnouncement?.gameID)
            .announcing(game.stepAnnouncement, once: game.stepsTaken)
            .announcingBand(game.bandAbove.spoken, prompt: { game.prompt }, withoutFocus: {
                let stillOffline = announcedOffline && game.connection == .disconnected
                announcedOffline = game.connection == .disconnected
                if stillOffline { return game.bandAbove.reason }
                guard let offer = game.offerAnnouncement(alreadyAnnounced: announcedOffer) else { return nil }
                announcedOffer = offer.offerId
                return offer.text
            }, focus: $headlineFocused)
            .fullScreenCover(isPresented: $showingMore, onDismiss: {
                if let snapshot = leaveAfterMore {
                    leavingMatch = snapshot
                    leaveAfterMore = nil
                } else {
                    moreFocused = true
                }
            }) {
                more(matchIsOver: reply.game.state == .matchOver)
            }
        }
    }

    /// More (online-game#C37): Automatic doubles always on, This match with Leave match while the match isn't over,
    /// and Help. Leave match asks first, over the board, once More has closed.
    @ViewBuilder private func more(matchIsOver: Bool) -> some View {
        let close = { showMore($showingMore, false) }
        if matchIsOver {
            MoreSheet(close: close) { automaticDoublesRow }
        } else {
            MoreSheet(close: close) {
                automaticDoublesRow
            } match: { closeMore in
                Button {
                    leaveAfterMore = game.reply?.game
                    closeMore()
                } label: {
                    MoreRowLabel(title: OnlineBoardText.leaveMatch, description: OnlineBoardText.leaveMatchDescription) {
                        ArrowGlyph()
                    }
                }
                .buttonStyle(MoreRowStyle())
                .accessibilityIdentifier(OnlineBoardText.leaveMatch)
                .disabled(!game.canLeaveMatch)
            }
        }
    }

    private var automaticDoublesRow: some View {
        MoreRowLabel(title: MoreText.automaticDoubles, description: OnlineBoardText.automaticAlwaysOnDescription,
                     stacksTrailing: true) {
            Text(OnlineBoardText.automaticAlwaysOn).typeStyle(.label).foregroundStyle(Theme.ink)
        }
        .accessibilityElement(children: .combine)
    }

    /// The cube, paused like the game actions while a confirmation is open.
    private var shownCube: CubeDisplay? { game.cube?.paused(confirming) }

    /// Sends what a cube gesture or its screen-reader action asks, when this seat may do it now.
    private func performCube(_ action: CubeAction) -> Bool {
        switch action {
        case .double:
            guard game.canOfferDouble else { return false }
            Task.immediate { await game.offerDouble() }
        case .take, .decline:
            guard game.canAnswerDouble else { return false }
            Task { await game.answerDouble(take: action == .take) }
        }
        return true
    }

    private func board(_ shown: OnlineGame.ShownBoard, seat: PieceColor) -> some View {
        let promotion = game.promotionTarget.map { target in
            GameBoard.Promotion(target: target, color: seat, choose: safeguard.screened { kind in
                Task.immediate { await game.choosePromotion(kind) }
            })
        }
        let goToLatest = GameBoard.SummaryAction(label: OnlineBoardText.goToLatest, perform: game.returnToLatest)
        return GameBoard(
            position: shown.position, sideAtBottom: seat, selection: game.selection,
            destinations: promotion == nil ? game.destinations : [],
            checked: shown.checkedKing, notConfirmed: shown.notConfirmed,
            lastMove: shown.lastMove.map { [$0.from, $0.to] } ?? [], slide: game.slide,
            isLookingBack: game.isLookingBack, summaryAction: game.isLookingBack ? goToLatest : nil,
            // Dimmed behind the promotion choice too (design 2.6, 3.15).
            locked: game.isBoardLocked || game.isLookingBack || promotion != nil || confirming,
            summary: game.boardSummary,
            centreCube: shownCube.flatMap { $0.place == .centre ? $0 : nil }, performCube: performCube,
            promotion: promotion, interactive: !confirming,
            tap: safeguard.screened { square in Task.immediate { await game.tapSquare(square) } },
            dragging: GameBoard.Dragging(
                movable: game.movableSquares, destinations: { game.destinations }, select: game.tap,
                move: { square in Task.immediate { await game.tapSquare(square) } }, clearSelection: game.clearPendingSelection))
    }

    /// The confirmation open over the board: Resign or Leave match.
    @ViewBuilder private func confirmationDialog(_ guarded: TapGuard) -> some View {
        if let snapshot = confirmingResignation {
            ConfirmDialog(content: game.resignQuestion(snapshot),
                          action: guarded { confirmingResignation = nil; Task { await game.resign(snapshot) } },
                          keepPlaying: guarded { confirmingResignation = nil })
        } else if let snapshot = leavingMatch {
            ConfirmDialog(content: game.leaveMatchQuestion,
                          action: guarded { leavingMatch = nil; Task { await game.leaveMatch(snapshot) } },
                          keepPlaying: guarded { leavingMatch = nil })
        }
    }

    // MARK: Band below

    /// Two rows that never overlap (online-game#C36): the actions row right under your strip, which never moves and
    /// pauses in place while anything waits, and under it the answer row, where everything that comes to you appears.
    /// The answer row keeps the height of the tallest it ever holds, so the board above never moves.
    private var bandBelow: some View {
        VStack(spacing: Theme.space2) {
            actionsRow
            answerRowKeepingItsHeight
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, Theme.space3)
        .padding(.top, Theme.space2)
    }

    /// Offer draw, Resign, More and the move arrows, side by side, or stacked below the board at the largest text
    /// sizes, full width one under the other after the arrows (local-game#C35). After a game only the arrows are left.
    /// Offer draw and Resign are each a new control whenever it goes live or pauses, so a finger already on it then
    /// doesn't act when it lifts (local-game#C32); More stays live and stays the same control.
    private var actionsRow: some View {
        let offerDrawLive = game.actions.offerDraw && !confirming
        let resignLive = game.actions.resign && !confirming
        return SafeguardedControls(safeguard) { guarded in
            OnlineActionsRow(showsActions: !game.isOver, arrows: MoveArrows(
                previousLive: game.canStepBack && !confirming, nextLive: game.canStepForward && !confirming,
                lookingBack: game.isLookingBack, guarded: guarded, previous: game.stepBack, next: game.stepForward)) {
                gameActions(offerDrawLive: offerDrawLive, resignLive: resignLive)
            }
        }
    }

    @ViewBuilder private func gameActions(offerDrawLive: Bool, resignLive: Bool) -> some View {
        Group {
            SafeguardedControls(safeguard, key: offerDrawLive) { guarded in
                Button(action: guarded { Task { await game.offerDraw() } }) {
                    // As tall as its longer label needs, so the board above never moves (local-game#C30).
                    ZStack {
                        Text(OnlineBoardText.drawOfferOpen).hidden()
                        Text(game.offerDrawLabel)
                    }
                }
                .disabled(!offerDrawLive)
            }
            SafeguardedControls(safeguard, key: resignLive) { guarded in
                Button(BoardText.resignEyebrow, action: guarded { confirmingResignation = game.reply?.game })
                    .disabled(!resignLive)
            }
            SafeguardedControls(safeguard) { guarded in
                Button(MoreText.title, action: guarded { showMore($showingMore, true) })
                    .accessibilityFocused($moreFocused)
            }
        }
        .buttonStyle(.gameAction)
        .keepsItsTaps()
    }

    /// The answer row, at the bottom of space kept for the tallest answers it holds, laid out but never shown.
    private var answerRowKeepingItsHeight: some View {
        ZStack(alignment: .bottom) {
            TallestAnswers(decline: OnlineBoardText.declineConsequence(stake: 32, endsMatch: true))
            answerRow
        }
    }

    /// What comes to you is a new set of controls whenever it changes, so a finger already down where it appears, or
    /// the second tap of a double-tap on what was there before, doesn't act on it (local-game#C32).
    private var answerRow: some View {
        SafeguardedControls(safeguard, key: game.answerRow) { guarded in
            answers(game.answerRow, guarded)
        }
    }

    @ViewBuilder private func answers(_ row: OnlineGame.AnswerRow, _ guarded: TapGuard) -> some View {
        switch row {
        case .none:
            EmptyView()
        case let .doubleAnswers(take, decline):
            answerButtons(paused: !game.canAnswerDouble || confirming) {
                AnswerButton(answer: take, action: guarded { Task { await game.answerDouble(take: true) } })
                AnswerButton(answer: decline, action: guarded { Task { await game.answerDouble(take: false) } })
            }
        case let .automaticAnswers(continuing, stop):
            answerButtons(paused: !game.canAnswerAutomatic) {
                AnswerButton(answer: continuing, action: guarded { Task { await game.answerAutomatic(.continuePlay) } })
                AnswerButton(answer: stop, action: guarded { Task { await game.answerAutomatic(.stop) } })
            }
        case let .drawAnswers(accept, decline):
            answerButtons(paused: !game.canAnswerDraw || confirming) {
                AnswerButton(answer: accept, action: guarded { Task { await game.answerDraw(accept: true) } })
                AnswerButton(answer: decline, action: guarded { Task { await game.answerDraw(accept: false) } })
            }
        case let .cancelPromotion(square):
            answerButtons {
                Button(BoardText.promotionCancel(keeping: square), action: guarded(game.cancelPromotion))
                    .buttonStyle(.gameAction)
            }
        case .retry:
            answerButtons {
                Button(BoardText.retry, action: guarded { Task { await game.refresh() } })
                    .buttonStyle(.primaryAction)
            }
        case let .betweenGames(nextGame):
            answerButtons {
                if nextGame {
                    Button(OnlineBoardText.nextGame, action: guarded { Task { await game.startNextGame() } })
                        .buttonStyle(.primaryAction)
                        .disabled(!game.canStartNextGame || confirming)
                }
                Button(OnlineBoardText.leaveMatch, action: guarded { leavingMatch = game.reply?.game })
                    .buttonStyle(.secondaryAction)
                    .disabled(!game.canLeaveMatch || confirming)
            }
        case .nextSteps:
            answerButtons {
                Button(OnlineBoardText.playAgain, action: guarded(playAgain))
                    .buttonStyle(.primaryAction)
                    .disabled(!game.canPlayAgain)
                Button(OnlineBoardText.home, action: guarded { goHome() })
                    .buttonStyle(.secondaryAction)
            }
        }
    }

    /// One row of answers. A tap on a paused one does nothing, also while looking back.
    private func answerButtons(paused: Bool = false, @ViewBuilder _ buttons: () -> some View) -> some View {
        let buttons = buttons()
        return BandButtons { buttons.disabled(paused).keepsItsTaps() }
    }
}

/// Counts the running Clock down while the board or Resume is open, again from each reply. A view of its own, so that a
/// reply with only newer times doesn't redraw the board.
struct ClockCountdown: View {
    let clocks: OnlineClocks
    let onBoard: Bool

    var body: some View {
        Color.clear.task(id: clocks.readAt) { await clocks.countDown(onBoard: onBoard) }
    }
}
