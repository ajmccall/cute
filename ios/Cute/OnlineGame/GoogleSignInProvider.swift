import Foundation
import GoogleSignIn
import UIKit

enum GoogleSignInError: Error {
    case cancelled
    case failed
}

/// Google's interactive sign-in, behind a protocol so tests can supply a controlled ID token.
protocol GoogleSignInProvider {
    /// Opens Google's sign-in flow with `nonce` in the request and returns the ID token.
    @MainActor func signIn(nonce: String) async throws -> String
    /// Clears Google's own saved sign-in state, even when the service is unreachable.
    @MainActor func signOut()
}

/// The system Google Sign-In SDK. Nothing is sent to the service here: the caller exchanges the ID token and
/// keeps the nonce while the exchange is in flight.
struct SystemGoogleSignInProvider: GoogleSignInProvider {
    @MainActor func signIn(nonce: String) async throws -> String {
        guard let clientID = Bundle.main.object(forInfoDictionaryKey: "GIDClientID") as? String,
              !clientID.isEmpty, !clientID.hasPrefix("$("),
              let presenter = Self.presentingViewController() else {
            throw GoogleSignInError.failed
        }
        let serverClientID = (Bundle.main.object(forInfoDictionaryKey: "GIDServerClientID") as? String)
            .flatMap { $0.isEmpty ? nil : $0 }
        if let serverClientID {
            GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientID, serverClientID: serverClientID)
        } else {
            GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientID)
        }
        return try await withCheckedThrowingContinuation { continuation in
            GIDSignIn.sharedInstance.signIn(withPresenting: presenter, hint: nil, additionalScopes: nil, nonce: nonce) { result, error in
                if let error {
                    let error = error as NSError
                    // GIDSignIn's cancellation code (`kGIDSignInErrorCodeCanceled`).
                    if error.domain == kGIDSignInErrorDomain && error.code == -5 {
                        continuation.resume(throwing: GoogleSignInError.cancelled)
                    } else {
                        continuation.resume(throwing: GoogleSignInError.failed)
                    }
                    return
                }
                guard let token = result?.user.idToken?.tokenString, !token.isEmpty else {
                    continuation.resume(throwing: GoogleSignInError.failed)
                    return
                }
                continuation.resume(returning: token)
            }
        }
    }

    @MainActor func signOut() {
        GIDSignIn.sharedInstance.signOut()
    }

    @MainActor private static func presentingViewController() -> UIViewController? {
        let window = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
            .first { $0.isKeyWindow }
        var controller = window?.rootViewController
        while let presented = controller?.presentedViewController {
            controller = presented
        }
        return controller
    }
}
