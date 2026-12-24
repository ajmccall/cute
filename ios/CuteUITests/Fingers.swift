import XCTest

/// Touches XCUITest's own gestures can't give: a finger held down while another taps, and a double-tap with a gap
/// between its taps, as a person's has. (`doubleTap()` puts its second tap down the moment its first lifts, before
/// the app has drawn what the first tap did.) Built on XCTest's event synthesis (`XCPointerEventPath` and
/// `XCSynthesizedEventRecord`), which XCUITest's own taps use but which it doesn't publish, so it is reached through
/// the Objective-C runtime. Test code only.
///
/// In one event every finger goes down at its start: a finger put down later also taps at the start, and a second
/// press of one finger doesn't lift it in between. So a double-tap is two `tap(at:)`s in a row, which land about
/// 0.3 s apart, end to end, and the phone counts as one double-tap.
@MainActor
enum Fingers {
    /// One finger, down at the start and up after `up` seconds, at one point on the screen.
    struct Touch {
        let point: CGPoint
        let up: TimeInterval
    }

    struct Unavailable: Error, CustomStringConvertible {
        let description: String
    }

    /// The middle of an element, on the screen.
    static func centre(of element: XCUIElement) -> CGPoint {
        CGPoint(x: element.frame.midX, y: element.frame.midY)
    }

    /// A quick tap at one point, returning once it has lifted.
    static func tap(at point: CGPoint) throws {
        try play([Touch(point: point, up: 0.05)])
    }

    /// Plays the touches as one event, each as its own finger, and returns once they have all lifted.
    static func play(_ touches: [Touch]) throws {
        try synthesize(try record(touches.map { touch in
            try path(from: touch.point) { try send($0, "liftUpAtOffset:", touch.up) }
        }))
    }

    /// Drags several fingers at once, each from one point to another, lifting them there.
    static func drag(_ drags: [(from: CGPoint, to: CGPoint)]) throws {
        try synthesize(try record(drags.map { from, to in
            try path(from: from) { path in
                for step in 1...10 {
                    let part = CGFloat(step) / 10
                    try move(path, to: CGPoint(x: from.x + (to.x - from.x) * part, y: from.y + (to.y - from.y) * part),
                             at: 0.1 + 0.025 * Double(step))
                }
                try send(path, "liftUpAtOffset:", 0.5)
            }
        }))
    }

    /// Drags one finger to a point and holds it there while another, down from the start, lifts as a tap does, then
    /// lets go.
    static func dragHolding(from start: CGPoint, to end: CGPoint, whileTapping point: CGPoint) throws {
        let dragging = try path(from: start) { path in
            for step in 1...10 {
                let part = CGFloat(step) / 10
                try move(path, to: CGPoint(x: start.x + (end.x - start.x) * part, y: start.y + (end.y - start.y) * part),
                         at: 0.1 + 0.025 * Double(step))
            }
            try send(path, "liftUpAtOffset:", 1.2)
        }
        let tapping = try path(from: point) { try send($0, "liftUpAtOffset:", 0.6) }
        try synthesize(try record([dragging, tapping]))
    }

    private static func record(_ paths: [NSObject]) throws -> NSObject {
        let record = try make("XCSynthesizedEventRecord", "initWithName:interfaceOrientation:") {
            (receiver, selector, imp) in
            typealias Initialiser = @convention(c) (AnyObject, Selector, NSString, Int) -> AnyObject
            return unsafeBitCast(imp, to: Initialiser.self)(receiver, selector, "Fingers" as NSString,
                                                            UIInterfaceOrientation.portrait.rawValue)
        }
        for path in paths { try send(record, "addPointerEventPath:", path) }
        return record
    }

    /// One finger, down at a point from the start, and what it then does.
    private static func path(from point: CGPoint, _ then: (NSObject) throws -> Void) throws -> NSObject {
        let path = try make("XCPointerEventPath", "initForTouchAtPoint:offset:") { receiver, selector, imp in
            typealias Initialiser = @convention(c) (AnyObject, Selector, CGPoint, Double) -> AnyObject
            return unsafeBitCast(imp, to: Initialiser.self)(receiver, selector, point, 0)
        }
        try then(path)
        return path
    }

    private static func move(_ path: NSObject, to point: CGPoint, at offset: Double) throws {
        let selector = NSSelectorFromString("moveToPoint:atOffset:")
        guard path.responds(to: selector) else { throw Unavailable(description: "moveToPoint:atOffset:") }
        typealias Method = @convention(c) (AnyObject, Selector, CGPoint, Double) -> Void
        unsafeBitCast(path.method(for: selector), to: Method.self)(path, selector, point, offset)
    }

    private static func synthesize(_ record: NSObject) throws {
        let synthesize = NSSelectorFromString("synthesizeWithError:")
        guard record.responds(to: synthesize) else { throw Unavailable(description: "synthesizeWithError:") }
        typealias Synthesize = @convention(c) (AnyObject, Selector, UnsafeMutablePointer<NSError?>?) -> Bool
        var error: NSError?
        let done = unsafeBitCast(record.method(for: synthesize), to: Synthesize.self)(record, synthesize, &error)
        if !done { throw error ?? Unavailable(description: "the event wasn't synthesized") }
    }

    private static func make(_ className: String, _ initialiser: String,
                             _ call: (AnyObject, Selector, IMP) -> AnyObject) throws -> NSObject {
        guard let type = NSClassFromString(className) as? NSObject.Type else {
            throw Unavailable(description: className)
        }
        let selector = NSSelectorFromString(initialiser)
        let allocated = type.perform(NSSelectorFromString("alloc")).takeUnretainedValue()
        guard let imp = (allocated as? NSObject)?.method(for: selector) else {
            throw Unavailable(description: "\(className) \(initialiser)")
        }
        guard let made = call(allocated, selector, imp) as? NSObject else {
            throw Unavailable(description: "\(className) \(initialiser)")
        }
        return made
    }

    private static func send(_ receiver: NSObject, _ name: String, _ offset: Double) throws {
        let selector = NSSelectorFromString(name)
        guard receiver.responds(to: selector) else { throw Unavailable(description: name) }
        typealias Method = @convention(c) (AnyObject, Selector, Double) -> Void
        unsafeBitCast(receiver.method(for: selector), to: Method.self)(receiver, selector, offset)
    }

    private static func send(_ receiver: NSObject, _ name: String, _ object: NSObject) throws {
        let selector = NSSelectorFromString(name)
        guard receiver.responds(to: selector) else { throw Unavailable(description: name) }
        _ = receiver.perform(selector, with: object)
    }
}
