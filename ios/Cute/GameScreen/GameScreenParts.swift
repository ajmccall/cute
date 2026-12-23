import SwiftUI

/// The band above the board (components/GameScreen): the eyebrow, the headline, a caption or reason line, then what the
/// mode adds under them, such as Pass-and-play's ledger. Bottom-aligned onto the opponent's strip; stacked below the
/// board, under the game actions. Screen readers read the eyebrow, headline and caption or reason as one heading.
struct BandAbove<Below: View>: View {
    let content: BandAboveContent
    /// The tallest contents the band ever holds in this mode, laid out but never shown, so the band keeps their height
    /// in every state and the board below never moves.
    var reserving: [BandAboveContent] = []
    var focus: AccessibilityFocusState<Bool>.Binding
    @ViewBuilder let below: Below
    @Environment(\.stacksBands) private var stacked

    /// Stacked below the board, nothing under the band can move, so it takes only what it says.
    private var reserved: [BandAboveContent] { stacked ? [] : reserving }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.space2) {
            ZStack(alignment: .bottomLeading) {
                ForEach(reserved.indices, id: \.self) { index in
                    BandAboveText(content: reserved[index])
                }
                .hidden()
                .accessibilityHidden(true)
                BandAboveText(content: content)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(content.spoken)
                    .accessibilityAddTraits([.isHeader, .isStaticText])
                    .accessibilityIdentifier("status")
                    .accessibilityFocused(focus)
            }
            below
        }
        .padding(.horizontal, Theme.space3)
        .padding(.bottom, Theme.space2)
    }
}

/// The eyebrow, headline, and caption or reason line of the band above.
private struct BandAboveText: View {
    let content: BandAboveContent

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if let eyebrow = content.eyebrow {
                HStack(spacing: Theme.space2) {
                    if content.signal {
                        Rectangle().fill(Theme.signal)
                            .frame(width: 10, height: 10)
                            .overlay(Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.rule))
                    }
                    // Labelled as written, not as shown in capitals, as the strips' names are.
                    Text(eyebrow).typeStyle(.label).accessibilityLabel(eyebrow)
                }
            }
            VStack(alignment: .leading, spacing: Theme.space1) {
                Text(content.headline).typeStyle(.status)
                if let caption = content.caption {
                    Text(caption).typeStyle(.label).foregroundStyle(Theme.inkMuted).accessibilityLabel(caption)
                }
                if let reason = content.reason {
                    Text(reason).typeStyle(.bodySmall).foregroundStyle(Theme.inkSoft)
                }
                if let note = content.note {
                    Text(note).typeStyle(.label).foregroundStyle(Theme.inkMuted).accessibilityLabel(note)
                }
            }
        }
        .foregroundStyle(Theme.ink)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The match score on one line (components/Ledger): MATCH TO 15 · WHITE 9 · BLACK 11, between a strong rule above and
/// a hairline below, read as one phrase with its units. At accessibility text sizes each takes a line of its own, the
/// value at the line's end, as a third of the line would break its caption mid-word.
struct Ledger: View {
    let score: MatchScore
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var cells: [(caption: String, value: String)] {
        [(BoardText.ledgerTarget, "\(MatchScore.target.whole)"),
         (BoardText.side(.white), BoardText.ledgerValue(score.white)),
         (BoardText.side(.black), BoardText.ledgerValue(score.black))]
    }

    var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(spacing: 0) {
                    ForEach(cells, id: \.caption) { cell in
                        HStack(alignment: .firstTextBaseline, spacing: Theme.space2) {
                            caption(cell.caption)
                            Spacer(minLength: 0)
                            value(cell.value)
                        }
                        .padding(.vertical, Theme.space1)
                    }
                }
                .padding(.vertical, Theme.space1)
            } else {
                HStack(spacing: 0) {
                    ForEach(cells.indices, id: \.self) { index in
                        if index > 0 { divider }
                        cell(cells[index].caption, cells[index].value, leading: index == 0 ? 0 : Theme.space2)
                    }
                }
            }
        }
        .frame(minHeight: 32)
        .overlay(alignment: .top) { Theme.ink.frame(height: Theme.ruleStrong) }
        .overlay(alignment: .bottom) { Theme.ink.frame(height: Theme.hairline) }
        .accessibilityElement(children: .ignore)
        .accessibilityAddTraits(.isStaticText)
        .accessibilityLabel(BoardText.ledgerSpoken(score))
        .accessibilityIdentifier("matchScore")
    }

    private var divider: some View {
        Theme.ink.frame(width: Theme.hairline, height: 20)
    }

    private func caption(_ text: String) -> some View {
        Text(text).typeStyle(.labelSmall).foregroundStyle(Theme.inkMuted)
    }

    private func value(_ text: String) -> some View {
        Text(verbatim: text).typeStyle(.number).foregroundStyle(Theme.ink)
    }

    private func cell(_ caption: String, _ value: String, leading: CGFloat) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            self.caption(caption)
            self.value(value)
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.leading, leading)
        .padding(.trailing, Theme.space2)
        .padding(.vertical, Theme.space1)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// One colour's strip at its edge of the board (components/PlayerStrip): its colour square and name, its captures with
/// any material lead, its tag, and at the end the cube's place, kept free when the cube is elsewhere. A name too long
/// for the strip's line wraps, and is never cut short; online the opponent's gives up their colour first. At accessibility text sizes, where one line can't hold them, the
/// captures and the tag share a second line under the name, which keeps the height of the tallest it can hold, so the
/// strip's height never changes in a game (local-game#C35). Online the Clock ends that line, and where the text is too
/// large for the captures to fit there as well, they always have a line of their own.
struct PlayerStrip: View {
    let side: PieceColor
    /// The name shown, and as screen readers read it: the colour in Pass-and-play; online, You or the opponent's
    /// captured name and colour.
    let name: StripName
    /// Online, this Player's match total after the name, behind a rule, without units (online-game#C42); at
    /// accessibility text sizes it starts the second line instead. Screen readers hear it, with its units, in the name.
    var score: String?
    let captures: Captures
    let lead: MaterialLead?
    /// The tag, such as To move, when this strip has one.
    let tag: String?
    var tagIdentifier = "toMove"
    /// In Pass-and-play, the tag this strip can show: at accessibility text sizes, its tag's line keeps the tag's height.
    var reservingTag: String?
    /// Online, this Player's Clock. Only its own view reads it, so that a second passing redraws nothing else.
    var clock: (() -> ClockContent?)?
    /// The cube, when it sits on this strip.
    let cube: CubeDisplay?
    /// Does what the cube asks; true when it was done.
    var performCube: (CubeAction) -> Bool = { _ in false }
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Theme.space1) {
                    HStack(spacing: Theme.space2) {
                        colourSquare
                        nameOnItsOwn
                        Spacer(minLength: 0)
                        cubePlace(Theme.cubeStripLargeText)
                    }
                    if let clock {
                        clockLine(clock)
                    } else {
                        ZStack(alignment: .leading) {
                            // The line keeps the height of the largest lead beside the tag the strip can show.
                            secondLine(lead: largestLead, tag: reservingTag.map(tagLabel))
                                .hidden()
                                .accessibilityHidden(true)
                            secondLine(lead: CapturesRow(side: side, captures: captures, lead: lead), tag: tag.map(tagView))
                        }
                    }
                }
                .padding(.vertical, Theme.space1)
            } else {
                HStack(spacing: Theme.space2) {
                    colourSquare
                    if let clock {
                        if let alone = name.alone {
                            nameAndCaptures(alone)
                        } else {
                            nameAndTotal(name.text, onOneLine: true)
                            capturesAndTag
                        }
                        ClockView(side: side, clock: clock)
                    } else {
                        nameAndTotal(name.text)
                        CapturesRow(side: side, captures: captures, lead: lead)
                        Spacer(minLength: 0)
                        if let tag {
                            tagView(tag)
                        }
                    }
                    cubePlace(Theme.cubeStrip)
                }
            }
        }
        .foregroundStyle(Theme.ink)
        .padding(.horizontal, Theme.space3)
        .frame(minHeight: Theme.stripHeight)
        .accessibilityElement(children: .contain)
    }

    private var colourSquare: some View {
        Rectangle().fill(side == .white ? Theme.white : Theme.ink)
            .frame(width: 10, height: 10)
            .overlay(Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong))
            .accessibilityHidden(true)
    }

    /// The name, and online the total after it, as one element, read as the name's spoken label: outside the capitals the
    /// name is drawn in, with the total and its units.
    private func nameAndTotal(_ text: String, onOneLine: Bool = false) -> some View {
        HStack(spacing: Theme.space2) {
            Text(text)
                .typeStyle(.label)
                .fixedSize(horizontal: onOneLine, vertical: true)
            if let score, !dynamicTypeSize.isAccessibilitySize {
                Theme.ink.frame(width: Theme.rule, height: 20)
                // Named, so an audit can find it again to check it scrolled clear of the bar.
                Text(verbatim: score).typeStyle(.number).fixedSize().accessibilityIdentifier("score-\(side.rawValue)")
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(name.spoken)
        .accessibilityAddTraits(.isStaticText)
        .accessibilityIdentifier("strip-\(side.rawValue)")
    }

    /// The name with no captures beside it. The opponent's is shown without their colour where both don't fit on one line
    /// (online-game#C32), and a name still too long wraps.
    @ViewBuilder private var nameOnItsOwn: some View {
        if let alone = name.alone {
            ViewThatFits(in: .horizontal) {
                nameAndTotal(name.text, onOneLine: true)
                nameAndTotal(alone)
            }
        } else {
            nameAndTotal(name.text)
        }
    }

    /// The opponent's name and captures on the strip's one line (online-game#C32): the name with their colour, then the
    /// name alone, with the captured pieces overlapping more to make room, then the name on two lines. Where it would need
    /// more than two, the captures are hidden, as yours are beside Not confirmed.
    private func nameAndCaptures(_ alone: String) -> some View {
        let captures = CapturesRow(side: side, captures: captures, lead: lead)
        return ZStack(alignment: .leading) {
            nameOnItsOwn.hidden().accessibilityHidden(true)
            // As tall as two lines of the name.
            Text(verbatim: "\(alone)\n\(alone)").typeStyle(.label).lineLimit(2).hidden().accessibilityHidden(true)
                .frame(maxWidth: .infinity)
                .overlay(alignment: .leading) {
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: Theme.space2) {
                            nameAndTotal(name.text, onOneLine: true)
                            captures
                        }
                        HStack(spacing: Theme.space2) {
                            nameAndTotal(alone, onOneLine: true)
                            CapturesRow(side: side, captures: self.captures, lead: lead, overlapsToFit: true)
                        }
                        ViewThatFits(in: .vertical) {
                            HStack(spacing: Theme.space2) {
                                nameAndTotal(alone)
                                captures.fixedSize()
                            }
                            nameOnItsOwn
                        }
                    }
                }
        }
    }

    /// The captures and lead, and the tag at the end of the line, which has the width it needs first: the captured
    /// pieces overlap more to make room.
    private func secondLine(lead: some View, tag: (some View)?) -> some View {
        HStack(spacing: Theme.space2) {
            lead
            Spacer(minLength: 0)
            if let tag {
                tag.layoutPriority(1)
            }
        }
    }

    /// Between the name and the Clock: the captures, then the tag. The captures are hidden while they don't both fit
    /// (online-game#C38).
    @ViewBuilder private var capturesAndTag: some View {
        let captures = CapturesRow(side: side, captures: captures, lead: lead)
        if let tag {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 0) {
                    captures
                    Spacer(minLength: Theme.space2)
                    tagView(tag)
                }
                HStack(spacing: 0) {
                    Spacer(minLength: 0)
                    tagView(tag)
                }
            }
        } else {
            captures
            Spacer(minLength: 0)
        }
    }

    /// Keeps the place of the largest lead.
    private var largestLead: some View {
        Text(verbatim: "+39").typeStyle(.number).hidden().accessibilityHidden(true)
    }

    /// Online, what is under the name at accessibility text sizes: the match total, the captures and the tag, then the
    /// Clock, which is always there. The total starts it, so a long name keeps the first line's width (online-game#C32).
    /// Where a long total and a large lead don't both fit beside the Clock, the captures have a line of their own under
    /// the total. It is there from the start, so that a capture never moves the board (local-game#C30).
    private func clockLine(_ clock: @escaping () -> ClockContent?) -> some View {
        let captures = CapturesRow(side: side, captures: captures, lead: lead, overlapsToFit: true)
        return HStack(alignment: .top, spacing: Theme.space2) {
            ViewThatFits(in: .horizontal) {
                // The tag is left out while it doesn't fit, because the headline says it (online-game#C38).
                if let tag {
                    oneLine(captures, tag: tagView(tag))
                }
                oneLine(captures, tag: nil as EmptyView?)
                VStack(alignment: .leading, spacing: Theme.space1) {
                    if let score {
                        total(score)
                    }
                    ZStack(alignment: .leading) {
                        largestLead
                        captures
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            ClockView(side: side, clock: clock)
        }
    }

    /// The match total, the captures and the tag on one line, at least as wide as a long total and the largest lead make
    /// it, so that whether it fits doesn't change with them.
    private func oneLine(_ captures: some View, tag: (some View)?) -> some View {
        func line(_ score: String?, _ captures: some View) -> some View {
            HStack(spacing: Theme.space2) {
                if let score {
                    total(score)
                    Theme.ink.frame(width: Theme.rule, height: 20).accessibilityHidden(true)
                }
                captures
            }
        }
        return ZStack(alignment: .leading) {
            secondLine(lead: line(score.map { _ in "39½" }, HStack(spacing: Theme.space1) {
                Color.clear.frame(width: Theme.capturePiece, height: Theme.capturePiece)
                largestLead
            }), tag: nil as EmptyView?)
            .hidden()
            .accessibilityHidden(true)
            secondLine(lead: line(score, captures), tag: tag)
        }
    }

    /// The match total under the name. Screen readers hear it in the name.
    private func total(_ score: String) -> some View {
        Text(verbatim: score).typeStyle(.number).fixedSize().accessibilityHidden(true)
            .accessibilityIdentifier("score-\(side.rawValue)")
    }

    private func tagLabel(_ tag: String) -> some View {
        Text(tag)
            .typeStyle(.label)
            .fixedSize(horizontal: false, vertical: true)
            .foregroundStyle(Theme.onInk)
            .padding(.vertical, 3)
            .padding(.horizontal, 7)
            .background(Theme.ink)
    }

    private func tagView(_ tag: String) -> some View {
        tagLabel(tag)
            // Its own element, so the label is read as written rather than in the tag's capitals.
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(verbatim: tag))
            .accessibilityAddTraits(.isStaticText)
            .accessibilityIdentifier(tagIdentifier)
    }

    private func cubePlace(_ size: CGFloat) -> some View {
        ZStack {
            if let cube {
                CubeControl(cube: cube, size: size, perform: performCube)
            }
        }
        .frame(width: size, height: size)
    }
}

/// A Player's Clock on their strip, online only (components/Clock): filled while it runs, outlined while it is their turn
/// and it is stopped, and otherwise plain. As wide as the widest time, so nothing moves as it counts down. Screen readers
/// read it as text when it is focused, and it isn't announced as it changes (online-game#C71).
private struct ClockView: View {
    let side: PieceColor
    let clock: () -> ClockContent?
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if let clock = clock() {
            let border = dynamicTypeSize.isAccessibilitySize ? Theme.clockBorderLargeText : Theme.ruleStrong
            ZStack(alignment: .trailing) {
                Text(verbatim: "10:00").hidden()
                Text(verbatim: clock.time)
            }
            .typeStyle(.number)
            .foregroundStyle(clock.look == .filled ? Theme.onInk : Theme.ink)
            .padding(.horizontal, 5 + border)
            .frame(minHeight: Theme.clockHeight)
            // Paper on the strip's paper: a clear one would leave screen readers a frame around the digits only.
            .background(clock.look == .filled ? Theme.ink : Theme.paper)
            .overlay {
                if clock.look == .outlined { Rectangle().strokeBorder(Theme.ink, lineWidth: border) }
            }
            .fixedSize()
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(verbatim: clock.label))
            .accessibilityAddTraits(.isStaticText)
            .accessibilityIdentifier("clock-\(side.rawValue)")
        }
    }
}

/// A colour's captures as piece icons grouped by kind, the same kind overlapping, with +N after them when this colour
/// leads in material (components/Captures). Screen readers hear the captures in words, by kind and count, and the lead
/// by colour and amount, never in points.
struct CapturesRow: View {
    let side: PieceColor
    let captures: Captures
    let lead: MaterialLead?
    /// Counts as fitting wherever its pieces fit overlapped as far as they go, for a `ViewThatFits` around it.
    var overlapsToFit = false

    var body: some View {
        let groups = captures.groups(by: side)
        let shown = groups.reduce(0) { $0 + $1.count }
        let size = shown > 8 ? 16 : Theme.capturePiece
        HStack(spacing: Theme.space1) {
            CaptureIcons(size: size, gap: Theme.space1) {
                ForEach(groups, id: \.kind) { group in
                    ForEach(0..<group.count, id: \.self) { index in
                        Image(PieceImage.name(Piece(color: side.opponent, kind: group.kind)))
                            .resizable()
                            .frame(width: size, height: size)
                            .layoutValue(key: StartsGroup.self, value: index == 0)
                    }
                }
            }
            .frame(minWidth: 1, idealWidth: overlapsToFit ? size : nil, minHeight: size)
            .accessibilityElement(children: .ignore)
            .accessibilityAddTraits(.isStaticText)
            .accessibilityLabel(BoardText.captures(captures, by: side))
            .accessibilityIdentifier("captures-\(side.rawValue)")
            if let lead, lead.side == side {
                Text(BoardText.advantage(lead, spoken: false))
                    .typeStyle(.number)
                    .fixedSize()
                    .accessibilityLabel(BoardText.advantage(lead, spoken: true))
                    .accessibilityIdentifier("advantage")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("captures-row-\(side.rawValue)")
    }
}

/// Captured pieces in a row, the same kind overlapping and the kinds apart. Offered less width than that needs, as on a
/// strip at the largest text sizes beside a tag, every piece overlaps the one before it more, so the row fits and the
/// line keeps its height; screen readers hear the captures in words either way.
private struct CaptureIcons: Layout {
    let size: CGFloat
    /// The gap between kinds.
    let gap: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let natural = naturalWidth(subviews)
        let width = proposal.width.map { min(natural, max($0, subviews.isEmpty ? 0 : size)) } ?? natural
        return CGSize(width: width, height: subviews.isEmpty ? 0 : size)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let natural = naturalWidth(subviews)
        // How much of each step from one piece to the next is kept: all of it when the row has the width it needs.
        let kept = natural > size ? max(0, min(1, (bounds.width - size) / (natural - size))) : 1
        var x = bounds.minX
        for (index, subview) in subviews.enumerated() {
            if index > 0 { x += step(before: subview) * kept }
            subview.place(at: CGPoint(x: x, y: bounds.minY), proposal: ProposedViewSize(width: size, height: size))
        }
    }

    private func naturalWidth(_ subviews: Subviews) -> CGFloat {
        guard !subviews.isEmpty else { return 0 }
        return subviews.dropFirst().reduce(size) { $0 + step(before: $1) }
    }

    /// The step from the piece before to this one: a whole piece and a gap to a new kind, a little over half a piece
    /// within a kind.
    private func step(before subview: LayoutSubview) -> CGFloat {
        subview[StartsGroup.self] ? size + gap : size * 0.55
    }
}

/// Whether a captured piece is the first of its kind in the row.
nonisolated private struct StartsGroup: LayoutValueKey {
    static let defaultValue = false
}

/// Asks once before an action that can't be undone (components/ConfirmDialog): an eyebrow naming the action, the
/// question, its consequence, the action and Keep playing. Laid over the dimmed board, never where the tapped control
/// was. Screen readers stay inside it, and their escape gesture keeps playing.
struct ConfirmDialog: View {
    let content: ConfirmationContent
    let action: () -> Void
    /// The way back, which changes nothing.
    let keepPlaying: () -> Void

    @AccessibilityFocusState private var questionFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(content.eyebrow).typeStyle(.label).accessibilityLabel(content.eyebrow)
            Text(content.question)
                .typeStyle(.decision)
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused($questionFocused)
            Text(content.consequence)
                .typeStyle(.body)
                .accessibilityLabel(content.spokenConsequence)
                .accessibilityIdentifier("consequence")
            ViewThatFits(in: .horizontal) {
                ButtonRow { buttons }
                VStack(spacing: Theme.space2) {
                    ButtonRow { actionButton }
                    ButtonRow { keepPlayingButton }
                }
            }
        }
        .foregroundStyle(Theme.ink)
        .fixedSize(horizontal: false, vertical: true)
        .padding(Theme.space4)
        .background(Theme.white)
        .overlay(Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong))
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityIdentifier("confirmation")
        .accessibilityAction(.escape, keepPlaying)
        .onAppear { questionFocused = true }
    }

    @ViewBuilder private var buttons: some View {
        actionButton
        keepPlayingButton
    }

    private var actionButton: some View {
        Button(content.action, action: action)
            .buttonStyle(CuteButtonStyle(kind: .primary, minHeight: 48))
    }

    private var keepPlayingButton: some View {
        Button(content.wayBack, action: keepPlaying)
            .buttonStyle(CuteButtonStyle(kind: .secondary, minHeight: 48))
    }
}
