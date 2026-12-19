import SwiftUI
import UIKit

/// The cube as the doubling control (docs/schema/local-game.md, The cube as the control; design components/Cube):
/// drawn at its design size, with a touch area of at least 44 points centred on it. While live, a double-tap acts, and
/// a drag carries the cube with the finger and acts where it is let go, or puts it back; a single tap does nothing.
/// One light haptic marks a gesture that acted. When the cube changes place it travels there from where it was, over
/// 200 ms (at once with Reduce Motion). Screen readers get one button, named by its stake and place, whose activation
/// and actions do what the gestures do, without a haptic.
///
/// Drags are read against the targets a `CubeArena` collects; the screen that shows the cube provides one.
struct CubeControl: View {
    let cube: CubeDisplay
    let size: CGFloat
    /// Does what the cube asks; true when it was done, so a gesture's haptic marks only what happened.
    let perform: (CubeAction) -> Bool

    @Environment(CubeArena.self) private var arena: CubeArena?
    @Environment(\.stacksBands) private var stacked
    @State private var touches = CubeTouches()
    @State private var dragged = CGSize.zero
    @State private var isDragging = false
    /// How far from its place the cube is drawn while it travels there.
    @State private var travel = CGSize.zero

    private var touchSide: CGFloat { max(size, Theme.tapMin) }

    var body: some View {
        CubeView(stake: cube.stake, state: cube.state, size: size, raised: cube.control != .none)
            .offset(x: dragged.width + travel.width, y: dragged.height + travel.height)
            .background {
                if isDragging, case .strip = cube.place {
                    // The place it left, outlined while it travels.
                    RoundedRectangle(cornerRadius: Theme.radiusSmall)
                        .strokeBorder(Theme.ink, style: StrokeStyle(lineWidth: Theme.rule, dash: [4, 3]))
                        .frame(width: size, height: size)
                }
            }
            .frame(width: touchSide, height: touchSide)
            .contentShape(Rectangle())
            .onGeometryChange(for: CubeArena.Seen.self) { [place = cube.place] proxy in
                let frame = proxy.frame(in: .named(CubeArena.space))
                return CubeArena.Seen(place: place, centre: CGPoint(x: frame.midX, y: frame.midY))
            } action: { seen in
                arrive(seen)
            }
            .gesture(drag, isEnabled: cube.control != .none)
            .simultaneousGesture(tap, isEnabled: cube.control != .none)
            .onChange(of: cube) { _, _ in
                touches.reset()
                dragged = .zero
                isDragging = false
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(cube.label)
            .accessibilityHint(cube.hint ?? "")
            .accessibilityAddTraits(.isButton)
            .accessibilityAction {
                if let activation = cube.activation { _ = perform(activation) }
            }
            .accessibilityActions {
                ForEach(cube.actions, id: \.self) { action in
                    Button(action.name) { _ = perform(action) }
                }
            }
            .accessibilityIdentifier("cube")
            .disabled(cube.control == .none)
            // The touch area overhangs the cube's place without changing the layout around it.
            .padding(-(touchSide - size) / 2)
    }

    /// Settles the cube at its place: from the last place a cube was seen in, it travels here, drawn over the board.
    /// The same place moving, as a strip does when the board turns, is no journey.
    private func arrive(_ seen: CubeArena.Seen) {
        guard let arena else { return }
        let last = arena.lastCube
        arena.lastCube = seen
        guard let last, last.place != seen.place, !UIAccessibility.isReduceMotionEnabled else { return }
        let place = seen.place
        travel = CGSize(width: last.centre.x - seen.centre.x, height: last.centre.y - seen.centre.y)
        arena.lifted = place
        withAnimation(.easeInOut(duration: 0.2)) {
            travel = .zero
        } completion: {
            if arena.lifted == place { arena.lifted = nil }
        }
    }

    /// A tap: the second of a double-tap acts.
    private var tap: some Gesture {
        TapGesture().onEnded {
            if touches.tapEnded(at: .now), let action = cube.control.doubleTap, perform(action) {
                CubeFeedback.gestureActed()
            }
        }
    }

    /// A drag carries the cube with the finger, and acts where it is let go or puts the cube back.
    private var drag: some Gesture {
        DragGesture(minimumDistance: CubeTouches.dragDistance, coordinateSpace: .named(CubeArena.space))
            .onChanged { value in
                if !isDragging {
                    isDragging = true
                    touches.reset()
                    arena?.lifted = cube.place
                }
                dragged = value.translation
            }
            .onEnded { value in
                isDragging = false
                arena?.lifted = nil
                let action = arena.flatMap { cube.control.drop(at: value.location, on: $0.targets(stacked: stacked)) }
                // Where it was let go is where it travels on from.
                let seen = arena?.lastCube
                if let seen {
                    arena?.lastCube = CubeArena.Seen(place: seen.place, centre: CGPoint(
                        x: seen.centre.x + value.translation.width, y: seen.centre.y + value.translation.height))
                }
                if let action, perform(action) {
                    CubeFeedback.gestureActed()
                    dragged = .zero
                } else {
                    arena?.lastCube = seen
                    withAnimation(UIAccessibility.isReduceMotionEnabled ? nil : .easeInOut(duration: 0.2)) {
                        dragged = .zero
                    }
                }
            }
    }
}

/// Where the cube moves on one screen: the board's frame and each strip, gathered in the screen's coordinate space;
/// where the cube was last seen, so a cube in a new place travels from there; and which place's cube is moving over
/// the board, dragged or travelling, so the strip holding it can be drawn above the board.
@Observable
final class CubeArena {
    static let space = "cubeArena"

    nonisolated struct Seen: Equatable, Sendable {
        let place: CubeDisplay.Place
        let centre: CGPoint
    }

    /// Where a dragged cube can be let go in each of the game screen's arrangements, round the board and stacked
    /// below it (local-game#C35), each as its own views report it, so the one being taken away when the screen first
    /// stacks can't leave its places in the other's.
    private var targetsWhenStacked: [Bool: CubeTargets] = [:]

    func targets(stacked: Bool) -> CubeTargets {
        targetsWhenStacked[stacked] ?? CubeTargets()
    }

    func place(_ target: CubeTarget, at frame: CGRect, stacked: Bool) {
        var targets = targets(stacked: stacked)
        switch target {
        case .board: targets.board = frame
        case let .strip(side): targets.strips[side] = frame
        }
        targetsWhenStacked[stacked] = targets
    }

    /// The place of the cube moving over the board.
    var lifted: CubeDisplay.Place?
    @ObservationIgnored var lastCube: Seen?
}

/// What a drag of the cube can be let go on.
nonisolated enum CubeTarget: Hashable, Sendable {
    case board
    case strip(PieceColor)
}

extension View {
    /// Makes this view the space a cube is dragged in, with the targets its `cubeTarget` views report.
    func cubeArena(_ arena: CubeArena) -> some View {
        coordinateSpace(.named(CubeArena.space))
            .environment(arena)
    }

    /// Reports this view's frame to the arena as somewhere a dragged cube can be let go, again whenever the view
    /// moves or becomes another target, as a strip does when the board turns.
    func cubeTarget(_ target: CubeTarget, in arena: CubeArena) -> some View {
        modifier(CubeTargetReport(target: target, arena: arena))
    }
}

private struct CubeTargetReport: ViewModifier {
    let target: CubeTarget
    let arena: CubeArena
    @Environment(\.stacksBands) private var stacked

    func body(content: Content) -> some View {
        content.onGeometryChange(for: PlacedTarget.self) {
            PlacedTarget(target: target, frame: $0.frame(in: .named(CubeArena.space)))
        } action: { [stacked] placed in
            arena.place(placed.target, at: placed.frame, stacked: stacked)
        }
    }
}

/// A target and where it is.
private nonisolated struct PlacedTarget: Equatable, Sendable {
    let target: CubeTarget
    let frame: CGRect
}

/// The one haptic the game gives: a light impact when a cube gesture acts (design Motion and feedback).
enum CubeFeedback {
    static func gestureActed() {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        #if DEBUG
        UITestHarness.noteHaptic()
        #endif
    }
}
