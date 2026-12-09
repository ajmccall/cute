import CoreGraphics

/// Deferred coverage, not an exemption: a cropped contrast report creates a debt that only a
/// successful audit of that same, fully visible element can discharge. No app identifiers or
/// contrast thresholds belong in this policy.
struct ScrollContrastCoverage<Identity: Hashable> {
    enum Visibility { case full, cropped, unknown }
    enum Failure: Error { case incomplete, invalidRecheck, budgetExhausted }

    private var pending: [Identity] = []
    private var covered: Set<Identity> = []
    private var rechecks = 0
    let maximumRechecks: Int

    init(maximumRechecks: Int = 24) {
        self.maximumRechecks = maximumRechecks
    }

    mutating func deferContrast(on identity: Identity?, visibility: Visibility) -> Bool {
        guard let identity, visibility == .cropped else { return false }
        if !covered.contains(identity), !pending.contains(identity) { pending.append(identity) }
        return true
    }

    mutating func nextRecheck() throws -> Identity? {
        guard let next = pending.first else { return nil }
        guard rechecks < maximumRechecks else { throw Failure.budgetExhausted }
        rechecks += 1
        return next
    }

    mutating func recordRecheck(of identity: Identity, visibility: Visibility, passed: Bool) throws {
        guard pending.contains(identity), visibility == .full, passed else { throw Failure.invalidRecheck }
        pending.removeAll { $0 == identity }
        covered.insert(identity)
    }

    func requireComplete() throws {
        guard pending.isEmpty else { throw Failure.incomplete }
    }

    static func viewport(window: CGRect, scroll: CGRect, safeArea: CGRect?, navigationBars: [CGRect]) -> CGRect? {
        guard valid(window), valid(scroll), let safeArea, valid(safeArea),
              navigationBars.allSatisfy(valid) else { return nil }
        var visible = scroll.intersection(window).intersection(safeArea)
        guard valid(visible) else { return nil }
        for bar in navigationBars where bar.intersects(visible) {
            // Native navigation chrome occludes the top of scrolling content, not its descendants.
            let top = max(visible.minY, bar.maxY)
            visible = CGRect(x: visible.minX, y: top, width: visible.width,
                             height: visible.maxY - top)
        }
        return valid(visible) ? visible : nil
    }

    static func visibility(of frame: CGRect, in viewport: CGRect?) -> Visibility {
        guard valid(frame), let viewport, valid(viewport) else { return .unknown }
        return viewport.contains(frame) ? .full : .cropped
    }

    private static func valid(_ rect: CGRect) -> Bool {
        !rect.isNull && !rect.isInfinite && !rect.isEmpty
            && [rect.origin.x, rect.origin.y, rect.width, rect.height].allSatisfy(\.isFinite)
            && rect.width > 0 && rect.height > 0
    }
}
