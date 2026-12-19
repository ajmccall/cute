import SwiftUI

/// The doubling cube as the design draws it (components/Cube): a square in its stake's heat with the numeral and six
/// ticks, one filled per double, so the stake reads without colour. Its state shows without colour too: held flat with
/// a solid border, live on a raised ink edge, offered dashed with a paper halo (and raised for the player answering),
/// an automatic double with a second ring. One accessibility element; `CubeControl` gives it its label and actions.
struct CubeView: View {
    let stake: Int
    let state: CubeDisplay.State
    let size: CGFloat
    /// Stands on its raised edge: its player can use it now.
    var raised = false

    /// The doubling level: 0 at 1, 6 at 64.
    private var level: Int { min(6, max(0, Int(log2(Double(max(stake, 1))).rounded()))) }
    private var textColour: Color { level == 6 ? Theme.onHeat6 : Theme.ink }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Theme.radiusSmall)
        VStack(spacing: size * 0.07) {
            FixedText(text: "\(stake)", style: .cube(side: size), colour: textColour)
            HStack(spacing: max(2, size * 0.04)) {
                ForEach(0..<6, id: \.self) { tick in
                    Rectangle()
                        .fill(tick < level ? textColour : textColour.opacity(level == 6 ? 0.35 : 0.18))
                        .frame(width: max(3, size * 0.08), height: max(2, size * 0.05))
                }
            }
        }
        .frame(width: size, height: size)
        .background(shape.fill(Theme.heat[level]))
        .overlay {
            shape.strokeBorder(Theme.ink, style: state == .offered
                ? StrokeStyle(lineWidth: Theme.ruleStrong, dash: [4, 3])
                : StrokeStyle(lineWidth: Theme.ruleStrong))
        }
        .background(alignment: .bottom) {
            if raised {
                // The raised edge it stands on.
                shape.fill(Theme.ink).offset(y: Theme.cubeRaise)
            }
        }
        .background {
            if state == .offered {
                shape.fill(Theme.paper).padding(-3)
            }
        }
        .overlay {
            if state == .automatic {
                RoundedRectangle(cornerRadius: Theme.radiusSmall + 4)
                    .strokeBorder(Theme.ink, lineWidth: Theme.ruleStrong)
                    .padding(-5)
            }
        }
        .accessibilityElement(children: .ignore)
    }
}
