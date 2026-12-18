import SwiftUI

/// The band above the board (components/GameScreen): the eyebrow, the headline, a caption or reason line, then what the
/// mode adds under them, such as Pass-and-play's ledger. Bottom-aligned onto the opponent's strip. Screen readers read
/// the eyebrow, headline and caption or reason as one heading.
struct BandAbove<Below: View>: View {
    let content: BandAboveContent
    /// The tallest contents the band ever holds in this mode, laid out but never shown, so the band keeps their height
    /// in every state and the board below never moves.
    var reserving: [BandAboveContent] = []
    var focus: AccessibilityFocusState<Bool>.Binding
    @ViewBuilder let below: Below
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    /// At accessibility text sizes the tallest contents would fill the first screen with empty band, so the band
    /// takes only what it says; how the screen keeps the board in place there is the large-text layout's (#179).
    private var reserved: [BandAboveContent] { dynamicTypeSize.isAccessibilitySize ? [] : reserving }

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
            }
        }
        .foregroundStyle(Theme.ink)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The match score on one line (components/Ledger): MATCH TO 15 · WHITE 9 · BLACK 11, between a strong rule above and
/// a hairline below, read as one phrase with its units.
struct Ledger: View {
    let score: MatchScore

    var body: some View {
        HStack(spacing: 0) {
            cell(BoardText.ledgerTarget, "\(MatchScore.target.whole)", leading: 0)
            divider
            cell(BoardText.side(.white), BoardText.ledgerValue(score.white), leading: Theme.space2)
            divider
            cell(BoardText.side(.black), BoardText.ledgerValue(score.black), leading: Theme.space2)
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

    private func cell(_ caption: String, _ value: String, leading: CGFloat) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text(caption).typeStyle(.labelSmall).foregroundStyle(Theme.inkMuted)
            Text(verbatim: value).typeStyle(.number).foregroundStyle(Theme.ink)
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
/// for the strip's line wraps, and is never cut short.
struct PlayerStrip: View {
    let side: PieceColor
    /// The name shown, and as screen readers read it: the colour in Pass-and-play; online, You or the opponent's
    /// captured name and colour.
    let name: StripName
    let captures: Captures
    let lead: MaterialLead?
    /// The tag, such as To move, when this strip has one.
    let tag: String?
    var tagIdentifier = "toMove"
    /// The cube, when it sits on this strip.
    let cube: CubeDisplay?
    /// Does what the cube asks; true when it was done.
    var performCube: (CubeAction) -> Bool = { _ in false }

    var body: some View {
        HStack(spacing: Theme.space2) {
            Rectangle().fill(side == .white ? Theme.white : Theme.ink)
                .frame(width: 10, height: 10)
                .overlay(Rectangle().strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong))
                .accessibilityHidden(true)
            Text(name.text)
                .typeStyle(.label)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityLabel(name.spoken)
                .accessibilityIdentifier("strip-\(side.rawValue)")
            CapturesRow(side: side, captures: captures, lead: lead)
            Spacer(minLength: 0)
            if let tag {
                Text(tag)
                    .typeStyle(.label)
                    .foregroundStyle(Theme.onInk)
                    .padding(.vertical, 3)
                    .padding(.horizontal, 7)
                    .background(Theme.ink)
                    // Its own element, so the label is read as written rather than in the tag's capitals.
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(Text(verbatim: tag))
                    .accessibilityAddTraits(.isStaticText)
                    .accessibilityIdentifier(tagIdentifier)
            }
            ZStack {
                if let cube {
                    CubeControl(cube: cube, size: Theme.cubeStrip, perform: performCube)
                }
            }
            .frame(width: Theme.cubeStrip, height: Theme.cubeStrip)
        }
        .foregroundStyle(Theme.ink)
        .padding(.horizontal, Theme.space3)
        .frame(minHeight: Theme.stripHeight)
        .accessibilityElement(children: .contain)
    }
}

/// A colour's captures as piece icons grouped by kind, the same kind overlapping, with +N after them when this colour
/// leads in material (components/Captures). Screen readers hear the captures in words, by kind and count, and the lead
/// by colour and amount, never in points.
struct CapturesRow: View {
    let side: PieceColor
    let captures: Captures
    let lead: MaterialLead?

    var body: some View {
        let groups = captures.groups(by: side)
        let shown = groups.reduce(0) { $0 + $1.count }
        let size = shown > 8 ? 16 : Theme.capturePiece
        HStack(spacing: Theme.space1) {
            HStack(spacing: Theme.space1) {
                ForEach(groups, id: \.kind) { group in
                    HStack(spacing: -size * 0.45) {
                        ForEach(0..<group.count, id: \.self) { _ in
                            Image(PieceImage.name(Piece(color: side.opponent, kind: group.kind)))
                                .resizable()
                                .frame(width: size, height: size)
                        }
                    }
                }
            }
            .frame(minWidth: 1, minHeight: size)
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

/// Asks once before an action that can't be undone (components/ConfirmDialog): an eyebrow naming the action, the
/// question, its consequence, the action and Keep playing. Laid over the dimmed board, never where the tapped control
/// was. Screen readers stay inside it, and their escape gesture keeps playing.
struct ConfirmDialog: View {
    let eyebrow: String
    let question: String
    let consequence: String
    let spokenConsequence: String
    let actionLabel: String
    let action: () -> Void
    let keepPlaying: () -> Void

    @AccessibilityFocusState private var questionFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(eyebrow).typeStyle(.label).accessibilityLabel(eyebrow)
            Text(question)
                .typeStyle(.decision)
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused($questionFocused)
            Text(consequence)
                .typeStyle(.body)
                .accessibilityLabel(spokenConsequence)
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
        Button(actionLabel, action: action)
            .buttonStyle(GameButtonStyle(kind: .primary, minHeight: 48))
    }

    private var keepPlayingButton: some View {
        Button(BoardText.keepPlaying, action: keepPlaying)
            .buttonStyle(GameButtonStyle(kind: .secondary, minHeight: 48))
    }
}
