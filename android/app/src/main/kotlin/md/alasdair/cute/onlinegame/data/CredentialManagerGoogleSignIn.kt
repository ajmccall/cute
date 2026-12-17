package md.alasdair.cute.onlinegame.data

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import md.alasdair.cute.BuildConfig

/**
 * Google sign-in through Credential Manager 1.6.0 and googleid 1.2.1. The web client ID is the
 * ID token audience the service verifies; it comes from local build configuration, never the
 * repository.
 */
@Singleton
class CredentialManagerGoogleSignIn @Inject constructor(
    @ApplicationContext private val context: Context
) : GoogleSignIn {
    private val manager by lazy { CredentialManager.create(context) }

    override suspend fun signIn(nonce: String): GoogleSignInResult {
        val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (clientId.isBlank()) return GoogleSignInResult.Failed
        return try {
            val response = try {
                requestCredential(nonce, clientId, filterByAuthorizedAccounts = true)
            } catch (_: NoCredentialException) {
                requestCredential(nonce, clientId, filterByAuthorizedAccounts = false)
            }
            val credential = response.credential
            if (credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleSignInResult.Failed
            } else {
                GoogleSignInResult.SignedIn(
                    GoogleIdTokenCredential.createFrom(credential.data).idToken
                )
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.Failed
        } catch (_: GoogleIdTokenParsingException) {
            GoogleSignInResult.Failed
        } catch (_: GetCredentialException) {
            GoogleSignInResult.Failed
        } catch (_: Exception) {
            GoogleSignInResult.Failed
        }
    }

    private suspend fun requestCredential(
        nonce: String,
        clientId: String,
        filterByAuthorizedAccounts: Boolean
    ) = manager.getCredential(
        context,
        GetCredentialRequest.Builder()
            .addCredentialOption(
                GetGoogleIdOption.Builder()
                    .setServerClientId(clientId)
                    .setNonce(nonce)
                    .setFilterByAuthorizedAccounts(filterByAuthorizedAccounts)
                    .setAutoSelectEnabled(filterByAuthorizedAccounts)
                    .build()
            )
            .build()
    )

    override suspend fun signOut() {
        try {
            manager.clearCredentialState(ClearCredentialStateRequest())
        } catch (_: Exception) {
            // Clearing the local sign-in is what signs this phone out; Google state is best effort.
        }
    }
}
