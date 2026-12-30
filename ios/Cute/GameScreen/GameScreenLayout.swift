import SwiftUI

/// The game screen both modes share (docs/schema/local-game.md, The game screen; design Layout specification): the band
/// above, the top strip, the full-width board, the bottom strip, and the band below. The band below is sized for the
/// tallest it ever holds and the band above takes the rest, bottom-aligned onto the top strip, so the board keeps one
/// place and size in every state. The strips and the board are where a dragged cube can be let go.
///
/// When the bands' tallest contents can't fit round the board, at the largest text sizes or on a short phone, both
/// stack below it (local-game#C35): the game actions right under the bottom strip, then the band above, then the
/// answers. Only the last two change height, and the screen, which scrolls, keeps the tallest they have been, so it
/// never scrolls by itself as they shrink. Screen readers still read the band above first.
struct GameScreenLayout<Above: View, Strip: View, Board: View, Below: View, Actions: View, Answers: View>: View {
    let sideAtBottom: PieceColor
    let arena: CubeArena
    @ViewBuilder let above: () -> Above
    @ViewBuilder let strip: (PieceColor) -> Strip
    /// The board at the screen's width.
    @ViewBuilder let board: (CGFloat) -> Board
    /// The band below, while the bands fit round the board.
    @ViewBuilder let below: () -> Below
    /// The game actions, right under the bottom strip, while the bands are stacked.
    @ViewBuilder let actions: () -> Actions
    /// The answers, after the band above, while the bands are stacked.
    @ViewBuilder let answers: () -> Answers

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    /// The heights the bands and the board need at a width and text size, measured while laid out round the board.
    @State private var measured = Measured()
    /// Stacked, the tallest the band above and the answers under it have been on this screen and at this text size.
    @State private var tail = Tail()

    private struct Tail: Equatable {
        var screen: Screen?
        var height: CGFloat = 0
    }

    /// The parts' heights depend on the width and the text size, never on the screen's height, so a screen that
    /// changes height, as when its navigation bar arrives after the first layout, is judged by the same heights.
    private struct Measured: Equatable {
        var content: Content?
        var above: CGFloat = 0
        var group: CGFloat = 0
        var below: CGFloat = 0
    }

    private struct Content: Equatable {
        let width: CGFloat
        let textSize: DynamicTypeSize
    }

    private struct Screen: Equatable {
        let size: CGSize
        let bottomSafeArea: CGFloat
        let textSize: DynamicTypeSize

        var content: Content { Content(width: size.width, textSize: textSize) }
    }

    var body: some View {
        GeometryReader { viewport in
            let screen = Screen(size: viewport.size, bottomSafeArea: viewport.safeAreaInsets.bottom,
                                textSize: dynamicTypeSize)
            ScrollView {
                if stacks(on: screen) {
                    stacked(width: viewport.size.width, screen: screen)
                } else {
                    roundTheBoard(viewport: viewport.size, screen: screen)
                }
            }
            .scrollBounceBehavior(.basedOnSize)
        }
    }

    /// Whether the bands, measured round the board on this screen, need more than its height. The band below may
    /// count the safe area under it, as the design's band below does (Layout specification: its 158 or 112 include
    /// the 34 safe bottom). Until they have been measured there, they are laid out round the board to measure them.
    private func stacks(on screen: Screen) -> Bool {
        guard measured.content == screen.content else { return false }
        return measured.above + measured.group + measured.below > screen.size.height + screen.bottomSafeArea + 0.5
    }

    private func roundTheBoard(viewport: CGSize, screen: Screen) -> some View {
        VStack(spacing: 0) {
            above()
                .onGeometryChange(for: CGFloat.self, of: \.size.height) { measure(\.above, $0, on: screen) }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
            group(width: viewport.width)
                .onGeometryChange(for: CGFloat.self, of: \.size.height) { measure(\.group, $0, on: screen) }
            below()
                .onGeometryChange(for: CGFloat.self, of: \.size.height) { measure(\.below, $0, on: screen) }
        }
        .frame(minHeight: viewport.height)
        .cubeArena(arena)
    }

    private func stacked(width: CGFloat, screen: Screen) -> some View {
        VStack(spacing: 0) {
            group(width: width)
            actions()
                .padding(.horizontal, Theme.space3)
                .padding(.top, Theme.space2)
            VStack(spacing: 0) {
                above()
                    .padding(.top, Theme.space4)
                    // Read first, as it is when it lies above the board (local-game#C36).
                    .accessibilitySortPriority(1)
                answers()
                    .padding(.horizontal, Theme.space3)
                    .padding(.bottom, Theme.space4)
            }
            .onGeometryChange(for: CGFloat.self, of: \.size.height) { height in
                tail = tail.screen == screen ? Tail(screen: screen, height: max(tail.height, height))
                    : Tail(screen: screen, height: height)
            }
            // Never shorter than it has been, so the screen never scrolls by itself as a prompt goes.
            .frame(minHeight: tail.screen == screen ? tail.height : 0, alignment: .top)
        }
        .environment(\.stacksBands, true)
        .accessibilityElement(children: .contain)
        .cubeArena(arena)
    }

    private func measure(_ part: WritableKeyPath<Measured, CGFloat>, _ height: CGFloat, on screen: Screen) {
        // A part whose height doesn't change at a new width or text size keeps the height it had, and isn't
        // measured again.
        measured.content = screen.content
        measured[keyPath: part] = height
    }

    private func group(width: CGFloat) -> some View {
        VStack(spacing: Theme.space1) {
            placed(sideAtBottom.opponent)
            board(width)
                .cubeTarget(.board, in: arena)
                .zIndex(1)
            placed(sideAtBottom)
        }
        .zIndex(1)
    }

    private func placed(_ side: PieceColor) -> some View {
        strip(side)
            .cubeTarget(.strip(side), in: arena)
            // A cube dragged from this strip, or travelling to it, passes over the board.
            .zIndex(arena.lifted == .strip(side) ? 2 : 0)
    }
}

extension EnvironmentValues {
    /// Whether the game screen's bands are stacked below the board (local-game#C35).
    @Entry var stacksBands = false
}

extension View {
    /// Lays a confirmation over this board while it is shown: 104 below the board's top edge, or higher, or scrolling
    /// within the board, as the text size needs; one layout at every size, so its text stays the same text as it grows.
    func confirmationOver<Dialog: View>(_ shown: Bool, @ViewBuilder dialog: () -> Dialog) -> some View {
        let dialog = dialog()
        return overlay {
            if shown {
                GeometryReader { space in
                    ScrollView {
                        ConfirmationPlacement(boardHeight: space.size.height) { dialog }
                            .padding(.horizontal, Theme.space6)
                    }
                    .scrollBounceBehavior(.basedOnSize)
                }
            }
        }
    }

    /// Announces the band above once whenever what it says changes; a new question moves focus to its headline and is
    /// announced with its choices instead (local-game#C36). `withoutFocus` is what to announce, when it says
    /// anything, in place of the band and leaving focus where it is (online-game#C58).
    func announcingBand(_ spoken: String, prompt: @escaping () -> String?,
                        withoutFocus: @escaping () -> String? = { nil },
                        focus: AccessibilityFocusState<Bool>.Binding) -> some View {
        onChange(of: spoken) { _, spoken in
            if let prompt = prompt() {
                focus.wrappedValue = true
                announceFirst(prompt)
            } else if let quiet = withoutFocus() {
                announceFirst(quiet)
            } else {
                AccessibilityNotification.Announcement(spoken).post()
                noteAnnouncement(spoken)
            }
        }
    }
}

extension View {
    /// Announces this once whenever `key` changes, leaving focus where it is.
    func announcing(_ text: String?, once key: some Equatable) -> some View {
        onChange(of: key) {
            if let text { announceFirst(text) }
        }
    }
}

/// Announces this so that other speech doesn't cut it off.
private func announceFirst(_ text: String) {
    var announcement = AttributedString(text)
    announcement.accessibilitySpeechAnnouncementPriority = .high
    AccessibilityNotification.Announcement(announcement).post()
    noteAnnouncement(text)
}

/// Debug builds note each announcement for UI tests (`UITestHarness`), which can't hear VoiceOver.
private func noteAnnouncement(_ text: String) {
    #if DEBUG
    UITestHarness.noteAnnouncement(text)
    #endif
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
