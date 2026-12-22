import SwiftUI

/// The one selection before Play (online-game#C59, C63): "First to" over 15, 7, 3 and 1 points in order. Built
/// from the outside-game buttons only; the selected option takes the primary style and the selected trait, the
/// others the secondary style. Choosing an option replaces the selection without submitting it.
struct OnlineTargetChoice: View {
    @Binding var selection: OnlineTarget

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.space2) {
            Text(OnlineBoardText.firstTo)
                .typeStyle(.label)
                .foregroundStyle(Theme.inkMuted)
                .accessibilityHidden(true)
            VStack(spacing: Theme.space2) {
                ForEach(OnlineTarget.allCases, id: \.self) { target in
                    let selected = target == selection
                    Button(OnlineBoardText.targetOption(target)) { selection = target }
                        .buttonStyle(CuteButtonStyle(kind: selected ? .primary : .secondary,
                                                     minHeight: Theme.buttonHeight, placement: .outsideGame))
                        .accessibilityIdentifier("target-\(target.rawValue)")
                        .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(OnlineBoardText.firstTo)
        .accessibilityIdentifier("targetChoice")
    }
}
