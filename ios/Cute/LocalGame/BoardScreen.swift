import SwiftUI

/// Pass-and-play's game screen (docs/schema/local-game.md, The game screen; design 6.1–6.9): the band above with the
/// ledger, the top strip, the framed board, the bottom strip, and the band below with its one row. The band below is
/// sized for the tallest row it ever holds and the band above takes the rest, so the board keeps one place and size in
/// every state; confirmations open over the board and the promotion choice on it.
struct BoardScreen: View {
    let game: LocalGame
    @AppStorage("automaticDoubles") private var automaticDoubles = false
    @Environment(\.dismiss) private var dismiss

    @State private var confirmation: Confirmation?
    @State private var showingMore = false
    /// New match chosen in More: asked once More has closed.
    @State private var confirmAfterMore: Confirmation?
    @AccessibilityFocusState private var moreFocused: Bool
    @State private var cubeArena = CubeArena()
    @State private var safeguard = TapSafeguard()
    @AccessibilityFocusState private var headlineFocused: Bool

    enum Confirmation: Identifiable {
        case resign, agreeDraw, replace
        var id: Self { self }
    }

    var body: some View {
        Group {
            // While the saved game is unread there is no board or turn to show.
            if game.couldNotReadSavedGame {
                SafeguardedControls(safeguard, key: game.hasUnsavedChange) { guarded in
                    ReadFailureScreen(unsaved: game.hasUnsavedChange, retrySave: guarded(game.retrySave),
                                      retry: guarded(game.retryRead), newMatch: guarded { confirmation = .replace }) {
                        confirmationDialog
                    }
                }
            } else {
                gameScreen
            }
        }
        .tapSafeguard(safeguard)
        .background(Theme.paper)
        .navigationTitle("Pass-and-play")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Theme.paper, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .fullScreenCover(isPresented: $showingMore, onDismiss: {
            confirmation = confirmAfterMore
            confirmAfterMore = nil
            // Screen readers return to More, which opened the sheet.
            moreFocused = true
        }) {
            MoreSheet(close: { showMore($showingMore, false) }) {
                AutomaticDoublesSwitch(isOn: $automaticDoubles)
                    .disabled(game.isBoardLocked)
            } match: { closeMore in
                Button {
                    if game.newMatchNeedsConfirmation {
                        confirmAfterMore = .replace
                    } else {
                        game.newMatch()
                    }
                    closeMore()
                } label: {
                    MoreRowLabel(title: MoreText.newMatch, description: MoreText.newMatchDescription) { ArrowGlyph() }
                }
                .buttonStyle(MoreRowStyle())
                .accessibilityIdentifier(MoreText.newMatch)
                .disabled(!game.canStartNewMatch)
            }
        }
        .onChange(of: game.bandAbove.spoken) { _, spoken in
            if let prompt = game.prompt {
                // A new decision: focus moves to its headline and the prompt is announced once, with its choices.
                headlineFocused = true
                var announcement = AttributedString(prompt)
                announcement.accessibilitySpeechAnnouncementPriority = .high
                AccessibilityNotification.Announcement(announcement).post()
            } else {
                AccessibilityNotification.Announcement(spoken).post()
            }
        }
    }

    // MARK: Game screen

    private var gameScreen: some View {
        GeometryReader { viewport in
            ScrollView {
                VStack(spacing: 0) {
                    BandAbove(content: game.bandAbove, reserving: BandAboveContent.passAndPlayTallest,
                              focus: $headlineFocused) {
                        Ledger(score: game.matchScore)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                    VStack(spacing: Theme.space1) {
                        strip(game.sideAtBottom.opponent)
                        board(width: viewport.size.width)
                            .cubeTarget(.board, in: cubeArena)
                            .zIndex(1)
                        strip(game.sideAtBottom)
                    }
                    .zIndex(1)
                    bandBelow
                }
                .frame(minHeight: viewport.size.height)
                .cubeArena(cubeArena)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
    }

    private func strip(_ side: PieceColor) -> some View {
        let cube = shownCube.flatMap { cube in cube.place == .strip(side) ? cube : nil }
        return PlayerStrip(side: side, captures: game.captures, lead: game.materialLead,
                           showsToMove: game.isInPlay && !game.isBoardLocked && game.position.sideToMove == side,
                           cube: cube, performCube: performCube)
            .cubeTarget(.strip(side), in: cubeArena)
            // A cube dragged from this strip, or travelling to it, passes over the board.
            .zIndex(cubeArena.lifted == .strip(side) ? 2 : 0)
    }

    /// The cube, paused like the game actions while a confirmation is open.
    private var shownCube: CubeDisplay? {
        guard var cube = game.cube else { return nil }
        if confirmation != nil { cube.control = .none }
        return cube
    }

    /// Does what a cube gesture or its screen-reader action asks; true when it was saved.
    private func performCube(_ action: CubeAction) -> Bool {
        switch action {
        case .double: game.offerDouble()
        case .take: game.takeDouble()
        case .decline: game.declineDouble()
        }
    }

    private func board(width: CGFloat) -> some View {
        let promotion = game.promotionTarget.map { target in
            GameBoard.Promotion(target: target, color: game.position.sideToMove,
                                choose: safeguard.screened(game.choosePromotion))
        }
        return GameBoard(
            position: game.position, sideAtBottom: game.sideAtBottom, selection: game.selection,
            destinations: game.isChoosingPromotion ? [] : game.legalDestinations,
            checked: game.checkedKing, locked: game.isBoardLocked || confirmation != nil,
            summary: game.boardSummary,
            centreCube: shownCube.flatMap { $0.place == .centre ? $0 : nil }, performCube: performCube,
            promotion: promotion, interactive: confirmation == nil, tap: safeguard.screened(game.tap))
        .frame(width: width, height: width)
        .overlay {
            if confirmation != nil {
                // 104 below the board's top edge, or higher, or scrolling within the board, as the text size needs:
                // one layout at every size, so the confirmation's text stays the same text as it grows.
                GeometryReader { space in
                    ScrollView {
                        ConfirmationPlacement(boardHeight: space.size.height) { confirmationDialog }
                            .padding(.horizontal, Theme.space6)
                    }
                    .scrollBounceBehavior(.basedOnSize)
                }
            }
        }
    }

    // MARK: Band below

    /// The one row, sized for the tallest it ever holds at this text size, so the board above never moves.
    private var bandBelow: some View {
        ZStack(alignment: game.bandBelow.isActions ? .top : .bottom) {
            // The tallest rows the band holds, laid out but never shown, so it keeps their height in every state.
            Group {
                ButtonRow {
                    AnswerButton(answer: AnswerContent(label: "Take", consequence: BoardText.takeConsequence(stake: 32))) {}
                    AnswerButton(answer: AnswerContent(label: "Decline", consequence: BoardText.declineConsequence(
                        offerer: .black, stake: 32, endsMatch: true))) {}
                }
                ButtonRow {
                    AnswerButton(answer: AnswerContent(
                        label: "Continue", consequence: BoardText.automaticContinueConsequence(stake: 32))) {}
                    AnswerButton(answer: AnswerContent(
                        label: "Stop", consequence: BoardText.automaticStopConsequence(stake: 32, spoken: false))) {}
                }
            }
            .hidden()
            .accessibilityHidden(true)
            .allowsHitTesting(false)
            bandBelowRow
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, Theme.space3)
        .padding(.top, Theme.space2)
        .padding(.bottom, Theme.space1)
    }

    /// The row's controls are new whenever what it offers changes or the board turns to the other player, so a touch
    /// or a double-tap's second tap meant for the row before can't act on them (local-game#C32).
    private var bandBelowRow: some View {
        SafeguardedControls(safeguard, key: BandBelowKey(row: game.bandBelow, facing: game.sideAtBottom)) { guarded in
            bandBelowButtons(guarded)
        }
    }

    private struct BandBelowKey: Hashable {
        let row: LocalGame.BandBelow
        let facing: PieceColor
    }

    @ViewBuilder
    private func bandBelowButtons(_ guarded: TapGuard) -> some View {
        let paused = confirmation != nil
        switch game.bandBelow {
        case .actions:
            ButtonRow {
                Button("Agree draw", action: guarded { confirmation = .agreeDraw })
                Button("Resign", action: guarded { confirmation = .resign })
                moreButton(.gameAction, guarded)
            }
            .buttonStyle(.gameAction)
            .disabled(paused)
        case let .doubleAnswers(take, decline):
            ButtonRow {
                AnswerButton(answer: take, action: guarded { game.takeDouble() })
                AnswerButton(answer: decline, action: guarded { game.declineDouble() })
            }
        case let .automaticAnswers(continuing, stop):
            ButtonRow {
                AnswerButton(answer: continuing, action: guarded { game.answerAutomatic(continuePlaying: true) })
                AnswerButton(answer: stop, action: guarded { game.answerAutomatic(continuePlaying: false) })
            }
        case let .cancelPromotion(square):
            ButtonRow {
                Button(BoardText.promotionCancel(keeping: square), action: guarded(game.cancelPromotion))
                    .buttonStyle(.gameAction)
            }
        case .retry:
            ButtonRow {
                Button(BoardText.retry, action: guarded(game.retrySave))
                    .buttonStyle(.primaryAction)
                    .accessibilityHint(Text("Saves the change again"))
                    .accessibilityIdentifier("retrySave")
            }
        case .nextSteps:
            ButtonRow {
                Button("Next game", action: guarded(game.nextGame))
                    .buttonStyle(.primaryAction)
                Button("New match", action: guarded { confirmation = .replace })
                    .buttonStyle(.secondaryAction)
                moreButton(.secondaryAction, guarded)
            }
            .disabled(paused)
        case .matchOverSteps:
            ButtonRow {
                Button("New match", action: guarded(game.newMatch))
                    .buttonStyle(.primaryAction)
                Button("Home", action: guarded { dismiss() })
                    .buttonStyle(.secondaryAction)
            }
        }
    }

    private func moreButton(_ style: GameButtonStyle, _ guarded: TapGuard) -> some View {
        Button(MoreText.title, action: guarded { showMore($showingMore, true) })
            .buttonStyle(style)
            .accessibilityFocused($moreFocused)
    }

    // MARK: Confirmations

    @ViewBuilder
    private var confirmationDialog: some View {
        if let confirmation {
            SafeguardedControls(safeguard, key: confirmation) { guarded in
                confirmationDialog(confirmation, guarded)
            }
        }
    }

    @ViewBuilder
    private func confirmationDialog(_ confirmation: Confirmation, _ guarded: TapGuard) -> some View {
        let close = guarded { self.confirmation = nil }
        switch confirmation {
        case .resign:
            let winner = game.position.sideToMove.opponent
            let stake = game.stake ?? 1
            let consequence = BoardText.resignConsequence(
                winner: winner, stake: stake,
                endsMatch: game.matchScore[winner] + Points(stake) >= MatchScore.target)
            ConfirmDialog(eyebrow: BoardText.resignEyebrow, question: BoardText.confirmResign(game.position.sideToMove),
                          consequence: consequence, spokenConsequence: consequence,
                          actionLabel: BoardText.resignEyebrow,
                          action: guarded { self.confirmation = nil; game.resign() }, keepPlaying: close)
        case .agreeDraw:
            let stake = game.stake ?? 1
            ConfirmDialog(eyebrow: BoardText.drawEyebrow, question: BoardText.drawQuestion,
                          consequence: BoardText.drawConsequence(stake: stake, spoken: false),
                          spokenConsequence: BoardText.drawConsequence(stake: stake, spoken: true),
                          actionLabel: BoardText.drawEyebrow,
                          action: guarded { self.confirmation = nil; game.agreeDraw() }, keepPlaying: close)
        case .replace:
            ConfirmDialog(eyebrow: BoardText.replaceEyebrow, question: BoardText.replaceQuestion,
                          consequence: BoardText.replaceConsequence(game.matchScore, spoken: false),
                          spokenConsequence: BoardText.replaceConsequence(game.matchScore, spoken: true),
                          actionLabel: BoardText.replaceAction,
                          action: guarded { self.confirmation = nil; game.newMatch() }, keepPlaying: close)
        }
    }
}

/// The saved game couldn't be read (design 11.1, best effort with the schema's copy): no board or turn, only the
/// failure, Retry, and New match, which asks first. A new match that then can't be saved adds its own notice and Retry.
private struct ReadFailureScreen<Dialog: View>: View {
    let unsaved: Bool
    let retrySave: () -> Void
    let retry: () -> Void
    let newMatch: () -> Void
    @ViewBuilder let dialog: Dialog

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.space2) {
                    Text(BoardText.readFailure)
                        .typeStyle(.status)
                        .accessibilityAddTraits(.isHeader)
                        .accessibilityIdentifier("readFailureNotice")
                    if unsaved {
                        Text(BoardText.writeFailure)
                            .typeStyle(.body)
                            .accessibilityIdentifier("writeFailureNotice")
                    }
                }
                .foregroundStyle(Theme.ink)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, Theme.space4)
                .padding(.top, Theme.space2)
            }
            .scrollBounceBehavior(.basedOnSize)
            VStack(spacing: 10) {
                if unsaved {
                    ButtonRow {
                        Button(BoardText.retry, action: retrySave)
                            .buttonStyle(.primaryAction)
                            .accessibilityHint(Text("Saves the change again"))
                            .accessibilityIdentifier("retrySave")
                    }
                }
                ButtonRow {
                    Button(BoardText.retry, action: retry)
                        .buttonStyle(.primaryAction)
                        .accessibilityHint(Text("Opens the saved game again"))
                        .accessibilityIdentifier("retryRead")
                }
                ButtonRow {
                    Button("New match", action: newMatch)
                        .buttonStyle(.secondaryAction)
                }
            }
            .padding(.horizontal, Theme.space4)
            .padding(.bottom, Theme.space2)
        }
        .overlay {
            dialog.padding(.horizontal, Theme.space6)
        }
    }
}

/// Places the confirmation 104 below the board's top edge, as the design does, or higher when that would take it past
/// the board's bottom, and no higher than 8 below the top; taller than the board, it runs on and the board scrolls it.
private struct ConfirmationPlacement: Layout {
    let boardHeight: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 0
        let height = subviews.first?.sizeThatFits(ProposedViewSize(width: width, height: nil)).height ?? 0
        return CGSize(width: width, height: max(boardHeight, top(for: height) + height + 8))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let dialog = subviews.first else { return }
        let height = dialog.sizeThatFits(ProposedViewSize(width: bounds.width, height: nil)).height
        dialog.place(at: CGPoint(x: bounds.minX, y: bounds.minY + top(for: height)),
                     proposal: ProposedViewSize(width: bounds.width, height: height))
    }

    private func top(for height: CGFloat) -> CGFloat {
        min(104, max(8, boardHeight - height - 8))
    }
}
