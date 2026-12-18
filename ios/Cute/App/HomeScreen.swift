import SwiftUI

/// Home (design 1.2, spec 12.1): the lockup over the two mode rows, on paper, with no bar of its own.
struct HomeScreen: View {
    let game: LocalGame
    let online: OnlineAccess

    var body: some View {
        GeometryReader { screen in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Spacer(minLength: Theme.space6)
                    Lockup()
                    Spacer(minLength: Theme.space8)
                    modes
                }
                .padding(.horizontal, Theme.space5)
                .padding(.bottom, Self.listBottom)
                .frame(maxWidth: .infinity, minHeight: screen.size.height, alignment: .leading)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .ignoresSafeArea(edges: .bottom)
        .background(Theme.paper)
        .navigationTitle("Home")
        .namedOnBack("Home")
        .toolbar(.hidden, for: .navigationBar)
    }

    /// The mode list ends 40 above the screen's edge, the home indicator's 34 included.
    private static let listBottom: CGFloat = 40

    private var modes: some View {
        VStack(spacing: 0) {
            Rectangle().fill(Theme.ink).frame(height: Theme.ruleStrong)
            ModeRow(title: "Pass-and-play", description: "Two players on one phone. Play a match to 15 points.") {
                BoardScreen(game: game)
            }
            ModeRow(title: "Online play", description: "Two players on separate phones using the same Wi-Fi.") {
                OnlineEntryScreen(access: online)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Choose how to play")
    }
}

/// The Chess Up to 11 lockup: artwork that keeps its size at every text size, read as one heading. Home draws it at
/// its full width, About at 160.
struct Lockup: View {
    var width: CGFloat = Theme.lockup.width

    var body: some View {
        Image("Lockup")
            .resizable()
            .frame(width: width, height: width * Theme.lockup.height / Theme.lockup.width)
            .accessibilityRemoveTraits(.isImage)
            .accessibilityAddTraits(.isHeader)
            .accessibilityLabel("Chess Up to 11")
    }
}

/// A Home row that opens a mode: its title and description, and a square forward arrow. The whole row is one button.
private struct ModeRow<Destination: View>: View {
    let title: LocalizedStringKey
    let description: LocalizedStringKey
    @ViewBuilder let destination: () -> Destination

    var body: some View {
        NavigationLink {
            destination()
        } label: {
            HStack(spacing: Theme.space4) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(title).typeStyle(.option).foregroundStyle(Theme.ink)
                    Text(description).typeStyle(.body).foregroundStyle(Theme.inkSoft)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .multilineTextAlignment(.leading)
                ForwardArrow()
            }
            .padding(.vertical, 18)
            .padding(.horizontal, 2)
            .frame(minHeight: 120)
            .overlay(alignment: .bottom) {
                Rectangle().fill(Theme.ink).frame(height: Theme.hairline)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(ModeRowStyle())
    }
}

/// A pressed row inverts its arrow, ink for paper, as the design's pressed controls do.
private struct ModeRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .environment(\.forwardArrowPressed, configuration.isPressed)
    }
}

/// The forward arrow in a 44 square with a strong ink rule (an inline line icon: 2.2 stroke, square caps, 20 grid).
private struct ForwardArrow: View {
    @Environment(\.forwardArrowPressed) private var pressed

    var body: some View {
        ArrowGlyph(colour: pressed ? Theme.paper : Theme.ink)
            .frame(width: Theme.tapMin, height: Theme.tapMin)
        .background(pressed ? Theme.ink : .clear)
        .border(Theme.ink, width: Theme.ruleStrong)
        .accessibilityHidden(true)
    }
}

/// The forward arrow, an inline line icon: 2.2 stroke, square caps, on a 20 grid. Home boxes it; More and About's
/// rows draw it bare.
struct ArrowGlyph: View {
    var colour = Theme.ink

    var body: some View {
        Path { path in
            path.move(to: CGPoint(x: 3, y: 10)); path.addLine(to: CGPoint(x: 16, y: 10))
            path.move(to: CGPoint(x: 11, y: 5)); path.addLine(to: CGPoint(x: 16, y: 10)); path.addLine(to: CGPoint(x: 11, y: 15))
        }
        .stroke(colour, style: StrokeStyle(lineWidth: 2.2, lineCap: .square))
        .frame(width: 20, height: 20)
        .accessibilityHidden(true)
    }
}

private extension EnvironmentValues {
    @Entry var forwardArrowPressed = false
}
