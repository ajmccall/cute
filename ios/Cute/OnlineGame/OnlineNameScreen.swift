import SwiftUI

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

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if let choice {
                    Text("Name")
                        .font(.headline)
                    TextField("Name", text: $text)
                        .textFieldStyle(.roundedBorder)
                        .textInputAutocapitalization(.words)
                        .focused($editingName)
                        .accessibilityLabel("Name")
                    Text("Use 1–20 characters, including at least one letter or number. Spaces, hyphens, apostrophes and full stops are allowed.")
                        .fixedSize(horizontal: false, vertical: true)
                    if let error = access.nameError {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(Self.errorText(error))
                                .fixedSize(horizontal: false, vertical: true)
                            switch error {
                            case .unreachable, .unreadable:
                                Button("Retry") { Task { await access.saveName(text) } }
                            case .taken, .invalid:
                                EmptyView()
                            }
                        }
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        Button("Save name") {
                            editingName = false
                            Task { await access.saveName(text) }
                        }
                        .disabled(access.savingName)
                        Button("Sign out") { Task { await access.signOut() } }
                    }
                    .buttonStyle(.bordered)
                    .tint(.primary)
                }
            }
            .font(.body)
            .padding()
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .tint(.primary)
        .navigationTitle(choice?.isInitial == true ? String(localized: "Choose your name") : String(localized: "Change name"))
        .navigationBarTitleDisplayMode(.inline)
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

    private static func errorText(_ error: OnlineAccess.NameError) -> String {
        switch error {
        case .taken: String(localized: "That name is taken.")
        case .invalid: String(localized: "Enter a name that follows the rules.")
        case .unreachable: String(localized: "Couldn’t reach the online game service.")
        case .unreadable: String(localized: "Couldn’t open your saved sign-in.")
        }
    }
}
