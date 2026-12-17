package md.alasdair.cute.onlinegame.data

/** The outcome of Google's sign-in flow, before the service exchanges its ID token. */
sealed interface GoogleSignInResult {
    data class SignedIn(val idToken: String) : GoogleSignInResult

    /** The Player dismissed Google's interface without choosing an account. */
    data object Cancelled : GoogleSignInResult

    /** Google could not sign in, including a build without a configured client ID. */
    data object Failed : GoogleSignInResult
}

/** Google sign-in through Android Credential Manager, behind a seam for local tests. */
interface GoogleSignIn {
    /** Opens Google's sign-in flow for [nonce] and returns its ID token. */
    suspend fun signIn(nonce: String): GoogleSignInResult

    /** Clears Credential Manager's remembered credential state; never throws. */
    suspend fun signOut()
}
