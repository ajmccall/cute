import SwiftUI

/// Choose or change your name (best effort from design 12.2, which has no name screen yet): the headline, the field
/// labelled Name, the naming rules and any error, with Save name as the primary button and Sign out under it.
struct OnlineNameScreen: View {
    let access: OnlineAccess
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var loaded = false
    @FocusState private var editingName: Bool

    private var choice: OnlineAccess.NameChoice? {
        if case .choosingName(let choice) = access.status { return choice }
        return nil
    }

    private var headline: String? {
        guard let choice else { return nil }
        return choice.isInitial ? String(localized: "Choose your name") : String(localized: "Change name")
    }

    var body: some View {
        OutsideGameScreen(headline) {
            if choice != nil {
                field
                OutsideGameParagraph(String(localized: "Use 1–20 characters, including at least one letter or number. Spaces, hyphens, apostrophes and full stops are allowed."))
                if let error = access.nameError {
                    Text(Self.errorText(error))
                        .typeStyle(.body)
                        .foregroundStyle(Theme.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        } buttons: {
            if choice != nil {
                Button(retrying ? String(localized: "Retry") : String(localized: "Save name")) {
                    editingName = false
                    Task { await access.saveName(text) }
                }
                .primaryButton()
                .disabled(access.savingName)
                Button("Sign out") { Task { await access.signOut() } }
                    .secondaryButton()
            }
        }
        .onAppear {
            if !loaded, let choice { text = choice.prefilled; loaded = true }
        }
        .onChange(of: choice == nil) { _, finished in
            if finished { dismiss() }
        }
        .onChange(of: access.nameError) { _, error in
            if let error { AccessibilityNotification.Announcement(Self.errorText(error)).post() }
        }
    }

    /// The field, under its label in `label`: `body` on white in an ink rule, as tall as a button.
    private var field: some View {
        VStack(alignment: .leading, spacing: Theme.space2) {
            Text("Name")
                .typeStyle(.label)
                .foregroundStyle(Theme.inkMuted)
                .accessibilityHidden(true)
            TextField("Name", text: $text)
                .typeStyle(.body)
                .foregroundStyle(Theme.ink)
                .textInputAutocapitalization(.words)
                .focused($editingName)
                .accessibilityLabel("Name")
                .frame(minHeight: Theme.buttonHeight)
                .padding(.horizontal, Theme.space3)
                .background(Theme.white, in: RoundedRectangle(cornerRadius: Theme.radiusSmall))
                .overlay {
                    RoundedRectangle(cornerRadius: Theme.radiusSmall)
                        .strokeBorder(Theme.ink, lineWidth: editingName ? Theme.ruleStrong : Theme.rule)
                }
        }
    }

    /// A save the service couldn't be reached for is retried as it was.
    private var retrying: Bool {
        access.nameError == .unreachable || access.nameError == .unreadable
    }

    private static func errorText(_ error: OnlineAccess.NameError) -> String {
        switch error {
        case .taken: String(localized: "That name is taken.")
        case .invalid: String(localized: "Enter a name that follows the rules.")
        case .unreachable: String(localized: "Couldn’t reach the online game service.")
        case .unreadable: String(localized: "Couldn’t open your saved sign-in.")
        }
    }
}
