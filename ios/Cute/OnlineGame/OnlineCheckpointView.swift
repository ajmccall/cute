#if DEBUG
import SwiftUI

/// A temporary operator-only connection probe, not an online game or saved seat.
struct OnlineCheckpointView: View {
    let access: OnlineAccess
    @Environment(\.dismiss) private var dismiss
    @State private var endpoint = ""
    @State private var gameID = ""
    @State private var credential = ""
    @State private var status: Status = .idle
    @State private var probe: Probe?

    private enum Probe: Equatable { case authenticated, missingCredential }
    private enum Status {
        case idle, checking, authenticatedWhite(Int), authenticatedBlack(Int), rejected, failed, saved, saveFailed, endpointSaved, endpointInvalid
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    VStack(alignment: .leading) {
                        Text("HTTPS endpoint")
                        TextField("", text: $endpoint)
                            .accessibilityLabel("HTTPS endpoint").keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                    VStack(alignment: .leading) {
                        Text("Game ID")
                        TextField("", text: $gameID)
                            .accessibilityLabel("Game ID").textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                    VStack(alignment: .leading) {
                        Text("Seat credential")
                        SecureField("", text: $credential)
                            .accessibilityLabel("Seat credential").textContentType(.oneTimeCode)
                            .textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                }
                .disabled(probe != nil)
                Section {
                    Button("Save endpoint") { status = access.configureEndpoint(endpoint) ? .endpointSaved : .endpointInvalid }
                    Button("Check authenticated connection") {
                        if credential.isEmpty { status = .failed } else { probe = .authenticated }
                    }
                    .disabled(probe != nil)
                    Button("Check without credential") { probe = .missingCredential }
                        .disabled(probe != nil)
                    if case .authenticatedWhite = status {
                        Button("Save preassigned seat") { saveSeat() }
                    } else if case .authenticatedBlack = status {
                        Button("Save preassigned seat") { saveSeat() }
                    }
                }
                Section { statusText.font(.body) }
                Section {
                    Text("Test only. Credentials are held in memory until this screen is closed; they are not saved.")
                        .font(.body)
                }
            }
            .onAppear { endpoint = access.endpointConfiguration }
            .onChange(of: endpoint) { status = .idle }
            .onChange(of: gameID) { status = .idle }
            .onChange(of: credential) { status = .idle }
            .tint(.primary)
            .navigationTitle("Connection checkpoint")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel", systemImage: "xmark", role: .cancel) { close() }
                        .labelStyle(.iconOnly)
                }
            }
            .task(id: probe) {
                guard let probe else { return }
                status = .checking
                await check(probe)
                self.probe = nil
            }
        }
        .accessibilityAction(.escape) { close() }
    }

    private var statusText: Text {
        switch status {
        case .idle: Text("Ready to check.")
        case .checking: Text("Checking connection…")
        case .authenticatedWhite(let revision): Text("Authenticated: White, revision \(revision)")
        case .authenticatedBlack(let revision): Text("Authenticated: Black, revision \(revision)")
        case .rejected: Text("Missing credential rejected (401).")
        case .failed: Text("Connection could not be confirmed.")
        case .saved: Text("Preassigned seat saved.")
        case .saveFailed: Text("Couldn’t save the preassigned seat.")
        case .endpointSaved: Text("Endpoint saved.")
        case .endpointInvalid: Text("Enter a valid HTTPS endpoint.")
        }
    }

    private func close() {
        credential = ""
        dismiss()
    }

    private func saveSeat() {
        guard let url = URL(string: endpoint.trimmingCharacters(in: .whitespacesAndNewlines)) else { status = .saveFailed; return }
        do {
            try access.provision(OnlineSeat(endpoint: url, gameID: gameID.trimmingCharacters(in: .whitespacesAndNewlines), credential: credential))
            status = .saved
        } catch { status = .saveFailed }
    }

    private func check(_ probe: Probe) async {
        guard let url = URL(string: endpoint.trimmingCharacters(in: .whitespacesAndNewlines)) else {
            status = .failed
            return
        }
        let service = OnlineService(baseURL: url, transport: URLSessionOnlineTransport())
        do {
            let reply = try await service.game(id: gameID.trimmingCharacters(in: .whitespacesAndNewlines),
                                               credential: probe == .authenticated ? credential : nil)
            guard probe == .authenticated else { status = .failed; return }
            switch reply.seat {
            case "white": status = .authenticatedWhite(reply.game.revision)
            case "black": status = .authenticatedBlack(reply.game.revision)
            default: status = .failed
            }
        } catch OnlineServiceError.server(let code, let error) where probe == .missingCredential && code == 401 && error == "invalidCredential" {
            status = .rejected
        } catch {
            status = .failed
        }
    }
}
#endif
