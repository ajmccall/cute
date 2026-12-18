import SwiftUI
import UIKit

/// The cube as the doubling control (docs/schema/local-game.md, The cube as the control; design components/Cube):
/// drawn at its design size, with a touch area of at least 44 points centred on it. While live, a double-tap acts, and
/// a drag carries the cube with the finger and acts where it is let go, or puts it back; a single tap does nothing.
/// One light haptic marks a gesture that acted. Screen readers get one button, named by its stake and place, whose
/// activation and actions do what the gestures do, without a haptic.
///
/// Drags are read against the targets a `CubeArena` collects; the screen that shows the cube provides one.
struct CubeControl: View {
    let cube: CubeDisplay
    let size: CGFloat
    /// Does what the cube asks; true when it was done, so a gesture's haptic marks only what happened.
    let perform: (CubeAction) -> Bool

    @Environment(CubeArena.self) private var arena: CubeArena?
    @State private var touches = CubeTouches()
    @State private var dragged = CGSize.zero
    @State private var isDragging = false

    private var touchSide: CGFloat { max(size, Theme.tapMin) }

    var body: some View {
        CubeView(stake: cube.stake, state: cube.state, size: size, raised: cube.control != .none)
            .offset(dragged)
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
            .gesture(drag, isEnabled: cube.control != .none)
            .simultaneousGesture(tap, isEnabled: cube.control != .none)
            .onChange(of: cube) { _, _ in
                touches.reset()
                dragged = .zero
                isDragging = false
                arena?.dragging = nil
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
                    arena?.dragging = cube.place
                }
                dragged = value.translation
            }
            .onEnded { value in
                isDragging = false
                arena?.dragging = nil
                let action = arena.flatMap { cube.control.drop(at: value.location, on: $0.targets) }
                if let action, perform(action) {
                    CubeFeedback.gestureActed()
                    dragged = .zero
                } else {
                    withAnimation(UIAccessibility.isReduceMotionEnabled ? nil : .easeInOut(duration: 0.2)) {
                        dragged = .zero
                    }
                }
            }
    }
}

/// Where the cube can be dragged on one screen: the board's frame and each strip, gathered in the screen's
/// coordinate space, and which cube, if any, is being dragged, so its strip can be drawn over the board.
@Observable
final class CubeArena {
    static let space = "cubeArena"

    var targets = CubeTargets()
    /// The place of the cube being dragged.
    var dragging: CubeDisplay.Place?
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
        onGeometryChange(for: PlacedTarget.self) { PlacedTarget(target: target, frame: $0.frame(in: .named(CubeArena.space))) }
            action: { placed in
                switch placed.target {
                case .board: arena.targets.board = placed.frame
                case let .strip(side): arena.targets.strips[side] = placed.frame
                }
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
