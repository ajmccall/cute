import SwiftUI
import UIKit

/// The one gesture that drags a piece, on the board's squares: it says when a finger lifts a piece, moves it and lets it
/// go, or the system takes the touch, with the finger among the squares. It leaves scrolling to the screen unless the
/// piece can lift, and the swipe from the edge of the screen still goes Back, but a drag from any piece elsewhere
/// never does (online-game#C76).
struct PieceDragGesture: UIGestureRecognizerRepresentable {
    enum Phase {
        case lifted(Square, CGPoint)
        case moved(CGPoint)
        case letGo(CGPoint)
        case cancelled
    }

    let grid: SquareGrid
    /// The squares with a piece on them.
    let occupied: Set<Square>
    /// The squares with a piece that can move now.
    let movable: Set<Square>
    let action: (Phase) -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator {
        Coordinator(gesture: self, converter: converter)
    }

    func makeUIGestureRecognizer(context: Context) -> Recognizer {
        let recognizer = Recognizer()
        recognizer.delegate = context.coordinator
        return recognizer
    }

    func updateUIGestureRecognizer(_ recognizer: Recognizer, context: Context) {
        context.coordinator.gesture = self
    }

    func handleUIGestureRecognizerAction(_ recognizer: Recognizer, context: Context) {
        guard let from = context.coordinator.from else { return }
        let finger = context.converter.localLocation
        switch recognizer.state {
        case .began: action(.lifted(from, finger))
        case .changed: action(.moved(finger))
        case .ended: action(.letGo(finger))
        case .cancelled: action(.cancelled)
        default: break
        }
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var gesture: PieceDragGesture
        private let converter: CoordinateSpaceConverter
        /// The touch being followed.
        private weak var finger: UITouch?
        /// The square the touch went down on, when its piece can lift.
        private(set) var from: Square?

        init(gesture: PieceDragGesture, converter: CoordinateSpaceConverter) {
            self.gesture = gesture
            self.converter = converter
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            // One finger at a time: any other is ignored until it lifts.
            if let finger, finger.phase != .ended, finger.phase != .cancelled { return false }
            guard let square = gesture.grid.square(at: converter.convert(globalPoint: touch.location(in: nil))),
                  gesture.occupied.contains(square) else { return false }
            finger = touch
            from = gesture.movable.contains(square) ? square : nil
            return true
        }

        /// The swipe from the edge of the screen comes first.
        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRequireFailureOf other: UIGestureRecognizer) -> Bool {
            other === navigation(of: recognizer)?.interactivePopGestureRecognizer
        }

        /// Going Back from the middle of the screen, and scrolling from a piece that can lift, wait for this to fail.
        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
            other === navigation(of: recognizer)?.interactiveContentPopGestureRecognizer || (from != nil && isScroll(other))
        }

        /// On a piece that can't lift this only holds off going Back: the screen scrolls, and a tap that slides counts.
        func gestureRecognizer(_ recognizer: UIGestureRecognizer,
                               shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            from == nil
        }

        private func isScroll(_ recognizer: UIGestureRecognizer) -> Bool {
            (recognizer.view as? UIScrollView)?.panGestureRecognizer === recognizer
        }

        private func navigation(of recognizer: UIGestureRecognizer) -> UINavigationController? {
            sequence(first: recognizer.view as UIResponder?, next: { $0?.next })
                .lazy.compactMap { $0 as? UINavigationController }.first
        }
    }

    /// Follows one finger, and recognises its drag once it has moved the design's drag distance.
    final class Recognizer: UIGestureRecognizer {
        private var start: CGPoint?

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
            start = touches.first?.location(in: nil)
        }

        override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
            guard let start, let finger = touches.first?.location(in: nil) else { return }
            if state != .possible {
                state = .changed
            } else if hypot(finger.x - start.x, finger.y - start.y) >= CubeTouches.dragDistance {
                state = .began
            }
        }

        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
            state = state == .possible ? .failed : .ended
        }

        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
            state = state == .possible ? .failed : .cancelled
        }

        /// A square's button recognises as soon as it is touched, which would stop every drag.
        override func canBePrevented(by other: UIGestureRecognizer) -> Bool { other.view !== view }
    }
}
