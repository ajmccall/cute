import SwiftUI
import UIKit

/// The tap safeguard, without delay (local-game#C32; docs/design/handoff.md, Input timing): every tap acts the moment
/// it lands, but a touch already down when a control appears doesn't act on that control when it lifts, and the
/// second tap of a double-tap, a tap within 360 ms and 24 points of a tap on a control that has since gone, is
/// ignored. A first tap on a new screen always counts. Times are seconds since the phone started, places points in the
/// window.
nonisolated struct TapRules {
    static let doubleTapInterval = CubeTouches.doubleTapInterval
    static let doubleTapReach: CGFloat = 24

    /// Controls that appear together and go together, such as one row of answers or one confirmation.
    struct Controls: Hashable, Sendable {
        private let id = UUID()
    }

    /// A tap: when its finger went down and lifted, or is lifting now, where it went down, and how far from there it
    /// has been.
    struct Touch: Equatable, Sendable {
        static let longPress: TimeInterval = 0.5

        var began: TimeInterval
        var ended: TimeInterval
        var location: CGPoint
        var travelled: CGFloat = 0

        /// Not a long press, a drag or a scroll.
        var isQuickTap: Bool { ended - began < Self.longPress && travelled < CubeTouches.dragDistance }
    }

    /// When each set of controls on screen appeared.
    private var shown: [Controls: TimeInterval] = [:]
    /// The last tap a control acted on.
    private var lastTap: (touch: Touch, controls: Controls)?

    mutating func appeared(_ controls: Controls, at time: TimeInterval) {
        shown[controls] = time
    }

    mutating func went(_ controls: Controls) {
        shown[controls] = nil
    }

    /// Whether a tap acts: on these controls, or with `controls` nil on one that stays on the screen, such as a square;
    /// by this touch, or with `touch` nil by a screen reader or a keyboard, which always acts.
    mutating func tap(on controls: Controls?, by touch: Touch?) -> Bool {
        guard let touch else { return true }
        if let controls, let appeared = shown[controls], touch.began < appeared {
            return false
        }
        if let (first, firstControls) = lastTap, shown[firstControls] == nil,
           touch.ended - first.ended <= Self.doubleTapInterval + 1e-9,
           hypot(touch.location.x - first.location.x, touch.location.y - first.location.y)
               <= Self.doubleTapReach + 1e-9 {
            return false
        }
        if let controls {
            lastTap = (touch, controls)
        }
        return true
    }
}

/// One screen's tap safeguard: it watches where touches land, and the controls it guards ask it whether a tap acts.
/// Give the screen `.tapSafeguard(_:)`, wrap controls that come and go in `SafeguardedControls`, and pass taps on
/// controls that stay, such as squares, through `screened(_:)`.
@MainActor
final class TapSafeguard {
    private var rules = TapRules()
    fileprivate let watcher = TouchWatcher()

    fileprivate func appeared(_ controls: TapRules.Controls) {
        rules.appeared(controls, at: ProcessInfo.processInfo.systemUptime)
    }

    fileprivate func went(_ controls: TapRules.Controls) {
        rules.went(controls)
    }

    /// Does what a tap on these controls asks, unless the safeguard ignores the tap.
    fileprivate func tap(on controls: TapRules.Controls?, _ action: () -> Void) {
        tap(on: controls, by: watcher.lifting(), action)
    }

    fileprivate func tap(on controls: TapRules.Controls?, by touch: TapRules.Touch?, _ action: () -> Void) {
        if rules.tap(on: controls, by: touch) {
            action()
        }
    }

    /// Does this for a quick tap on the screen itself: not a long press, a drag or a scroll, nor the second tap of a
    /// double-tap whose first went to a control that has since gone.
    func ifQuick(_ action: () -> Void) {
        if watcher.lifting()?.isQuickTap != false { tap(on: nil, action) }
    }

    /// A tap on a control that stays on the screen, such as a square: it acts unless it is the second tap of a
    /// double-tap whose first went to a control that has since gone.
    func screened<Value>(_ action: @escaping (Value) -> Void) -> (Value) -> Void {
        { [weak self] value in
            guard let self else { return action(value) }
            tap(on: nil) { action(value) }
        }
    }
}

/// What a control in `SafeguardedControls` calls in place of its action.
struct TapGuard {
    fileprivate let safeguard: TapSafeguard
    fileprivate let controls: TapRules.Controls

    /// The action, done when the safeguard lets the tap act.
    func callAsFunction(_ action: @escaping () -> Void) -> () -> Void {
        { [safeguard, controls] in safeguard.tap(on: controls, action) }
    }

    /// The action, done for each finger's tap that the safeguard lets act. The button under it answers only a screen
    /// reader or a keyboard, with `withoutAFinger(_:)`.
    func eachTap(_ action: @escaping () -> Void) -> EachTap {
        EachTap { [safeguard, controls] touch in safeguard.tap(on: controls, by: touch, action) }
    }

    /// The action, done when no finger asks for it: when a screen reader or a keyboard does.
    func withoutAFinger(_ action: @escaping () -> Void) -> () -> Void {
        { [safeguard] in if safeguard.watcher.lifting() == nil { action() } }
    }
}

/// Controls that appear together and go together, such as one row of answers: each new `key` makes them new
/// controls, so a touch that went down on the ones before doesn't act on them, and a double-tap's second tap on them
/// stays with its first.
struct SafeguardedControls<Key: Hashable, Content: View>: View {
    let safeguard: TapSafeguard
    let key: Key
    @ViewBuilder let content: (TapGuard) -> Content

    init(_ safeguard: TapSafeguard, key: Key, @ViewBuilder content: @escaping (TapGuard) -> Content) {
        self.safeguard = safeguard
        self.key = key
        self.content = content
    }

    var body: some View {
        Shown(safeguard: safeguard, content: content)
            .id(key)
    }

    private struct Shown: View {
        let safeguard: TapSafeguard
        let content: (TapGuard) -> Content
        @State private var controls = TapRules.Controls()

        var body: some View {
            content(TapGuard(safeguard: safeguard, controls: controls))
                .onAppear { safeguard.appeared(controls) }
                .onDisappear { safeguard.went(controls) }
        }
    }
}

extension SafeguardedControls where Key == Bool {
    /// Controls that stay the same controls for as long as they're shown, such as More.
    init(_ safeguard: TapSafeguard, @ViewBuilder content: @escaping (TapGuard) -> Content) {
        self.init(safeguard, key: true, content: content)
    }
}

extension View {
    /// Gives this screen its tap safeguard, which watches every touch on the screen without taking any.
    func tapSafeguard(_ safeguard: TapSafeguard) -> some View {
        background(TouchWatcherHost(watcher: safeguard.watcher).accessibilityHidden(true))
    }
}

/// Notes where and when each touch on the window goes down and lifts, and never recognises, cancels or delays one.
final class TouchWatcher: UIGestureRecognizer, UIGestureRecognizerDelegate {
    /// How long after the app has seen a touch lift a control can still be acting on it.
    private static let liftLatency: TimeInterval = 0.5

    /// The touches on the screen, each as if it lifted when it was last seen.
    private var down: [ObjectIdentifier: TapRules.Touch] = [:]
    /// The last touch to lift, and when the app saw it lift.
    private var lifted: (touch: TapRules.Touch, seen: TimeInterval)?
    /// The last view to put this on its window, and the only one that takes it off.
    fileprivate weak var host: UIView?

    init() {
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
        delegate = self
    }

    /// The touch a control acting now was tapped with: the one that has just lifted, or else the last to go down;
    /// nil when no finger is on the screen or has just left it, as when a screen reader or a keyboard acts.
    func lifting() -> TapRules.Touch? {
        let now = ProcessInfo.processInfo.systemUptime
        if let lifted, now - lifted.seen <= Self.liftLatency {
            return lifted.touch
        }
        guard var touch = down.values.max(by: { $0.began < $1.began }) else { return nil }
        touch.ended = now
        return touch
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        for touch in touches {
            down[ObjectIdentifier(touch)] = TapRules.Touch(began: touch.timestamp, ended: touch.timestamp,
                                                           location: touch.location(in: nil))
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        for touch in touches { note(touch) }
    }

    /// Notes how far a touch has been from where it went down.
    private func note(_ touch: UITouch) {
        guard let noted = down[ObjectIdentifier(touch)] else { return }
        let finger = touch.location(in: nil)
        down[ObjectIdentifier(touch)]?.travelled = max(noted.travelled, hypot(finger.x - noted.location.x, finger.y - noted.location.y))
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        lift(touches)
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        lift(touches)
    }

    private func lift(_ touches: Set<UITouch>) {
        for touch in touches {
            note(touch)
            guard var noted = down.removeValue(forKey: ObjectIdentifier(touch)) else { continue }
            noted.ended = touch.timestamp
            lifted = (noted, ProcessInfo.processInfo.systemUptime)
        }
        if down.isEmpty { state = .failed }
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                           shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
    }
}

/// Every tap on a button that can be tapped quickly and repeatedly, the moment each finger lifts (online-game#C78). A
/// `Button` in a scroll view misses a tap that lands while SwiftUI is still finishing the one before. This only watches
/// the touches, and the button under it still shows that it is pressed.
struct EachTap: UIGestureRecognizerRepresentable {
    fileprivate let action: (TapRules.Touch) -> Void

    func makeUIGestureRecognizer(context: Context) -> Recognizer { Recognizer() }

    func updateUIGestureRecognizer(_ recognizer: Recognizer, context: Context) {
        recognizer.action = action
    }

    final class Recognizer: UIGestureRecognizer, UIGestureRecognizerDelegate {
        /// How far a finger can slide from where it went down and still be tapping the button, as UIKit's buttons have it.
        private static let slide: CGFloat = 70

        fileprivate var action: (TapRules.Touch) -> Void = { _ in }
        private var down: [ObjectIdentifier: TapRules.Touch] = [:]

        init() {
            super.init(target: nil, action: nil)
            delegate = self
        }

        /// Alongside every other gesture, or it misses taps as the button does, except that a scroll or the swipe back
        /// takes the touch away.
        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                               shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            !(other is UIPanGestureRecognizer)
        }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
            for touch in touches {
                down[ObjectIdentifier(touch)] = TapRules.Touch(began: touch.timestamp, ended: touch.timestamp,
                                                               location: touch.location(in: nil))
            }
        }

        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
            for touch in touches {
                guard var tap = down.removeValue(forKey: ObjectIdentifier(touch)) else { continue }
                let end = touch.location(in: nil)
                tap.ended = touch.timestamp
                tap.travelled = hypot(end.x - tap.location.x, end.y - tap.location.y)
                if tap.travelled < Self.slide { action(tap) }
            }
            if down.isEmpty { state = .failed }
        }

        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
            for touch in touches { down[ObjectIdentifier(touch)] = nil }
            if down.isEmpty { state = .failed }
        }

        override func reset() {
            down = [:]
        }
    }
}

/// Puts the screen's touch watcher on the window the screen is in, for as long as it is there. When one thing replaces
/// another on the screen, as the board does the waiting screen, SwiftUI can give the new one a host of its own, and the
/// old one leaves the window last. So the newest host keeps the watcher there, and touches already down stay watched.
private struct TouchWatcherHost: UIViewRepresentable {
    let watcher: TouchWatcher

    func makeUIView(context: Context) -> HostView {
        HostView(watcher: watcher)
    }

    func updateUIView(_ view: HostView, context: Context) {}

    final class HostView: UIView {
        let watcher: TouchWatcher

        init(watcher: TouchWatcher) {
            self.watcher = watcher
            super.init(frame: .zero)
            isUserInteractionEnabled = false
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if window != nil { watcher.host = self }
            guard watcher.host === self, watcher.view !== window else { return }
            watcher.view?.removeGestureRecognizer(watcher)
            window?.addGestureRecognizer(watcher)
        }
    }
}
