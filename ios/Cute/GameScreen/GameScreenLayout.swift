import SwiftUI

/// The game screen both modes share (docs/schema/local-game.md, The game screen; design Layout specification): the band
/// above, the top strip, the full-width board, the bottom strip, and the band below. The band below is sized for the
/// tallest it ever holds and the band above takes the rest, bottom-aligned onto the top strip, so the board keeps one
/// place and size in every state. The strips and the board are where a dragged cube can be let go.
struct GameScreenLayout<Above: View, Strip: View, Board: View, Below: View>: View {
    let sideAtBottom: PieceColor
    let arena: CubeArena
    @ViewBuilder let above: () -> Above
    @ViewBuilder let strip: (PieceColor) -> Strip
    /// The board at the screen's width.
    @ViewBuilder let board: (CGFloat) -> Board
    @ViewBuilder let below: () -> Below

    var body: some View {
        GeometryReader { viewport in
            ScrollView {
                VStack(spacing: 0) {
                    above()
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                    VStack(spacing: Theme.space1) {
                        placed(sideAtBottom.opponent)
                        board(viewport.size.width)
                            .cubeTarget(.board, in: arena)
                            .zIndex(1)
                        placed(sideAtBottom)
                    }
                    .zIndex(1)
                    below()
                }
                .frame(minHeight: viewport.size.height)
                .cubeArena(arena)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
    }

    private func placed(_ side: PieceColor) -> some View {
        strip(side)
            .cubeTarget(.strip(side), in: arena)
            // A cube dragged from this strip, or travelling to it, passes over the board.
            .zIndex(arena.lifted == .strip(side) ? 2 : 0)
    }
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
    /// announced with its choices instead (local-game#C36).
    func announcingBand(_ spoken: String, prompt: @escaping () -> String?,
                        focus: AccessibilityFocusState<Bool>.Binding) -> some View {
        onChange(of: spoken) { _, spoken in
            if let prompt = prompt() {
                focus.wrappedValue = true
                var announcement = AttributedString(prompt)
                announcement.accessibilitySpeechAnnouncementPriority = .high
                AccessibilityNotification.Announcement(announcement).post()
            } else {
                AccessibilityNotification.Announcement(spoken).post()
            }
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
