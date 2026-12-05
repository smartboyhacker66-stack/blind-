package com.blindindiantech.blindcarrom

import android.app.Activity
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider

/**
 * Firebase 'Sign in with Google'.
 * Google खाता चुनने पर Firebase Auth में साइन-इन होता है और Firebase ID token मिलता है; सर्वर उसी की जाँच करता है.
 * Web client ID google-services प्लगइन से आती है (app/google-services.json); फ़ाइल न हो तो NOT_CONFIGURED लौटता है.
 */
object GoogleSignIn {
    const val OK = ""
    const val NOT_CONFIGURED = "not_configured"
    const val CANCELLED = "cancelled"
    const val NO_ACCOUNT = "no_account"
    const val FAILED = "failed"

    private fun webClientId(a: Activity): String {
        val id = a.resources.getIdentifier("default_web_client_id", "string", a.packageName)
        return if (id == 0) "" else a.getString(id)
    }

    fun isConfigured(a: Activity): Boolean = webClientId(a).isNotEmpty() && FirebaseApp.getApps(a).isNotEmpty()

    /** सफल हो तो (Firebase ID token, OK), वरना (null, कारण). onDone मुख्य थ्रेड पर चलता है. */
    fun getIdToken(activity: Activity, onDone: (String?, String) -> Unit) {
        val clientId = webClientId(activity)
        if (clientId.isEmpty() || FirebaseApp.getApps(activity).isEmpty()) { onDone(null, NOT_CONFIGURED); return }
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build())
            .build()
        CredentialManager.create(activity).getCredentialAsync(
            activity, request, null, ContextCompat.getMainExecutor(activity),
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    val c = result.credential
                    val googleToken: String? =
                        if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                            try { GoogleIdTokenCredential.createFrom(c.data).idToken } catch (e: Exception) { null }
                        } else null
                    if (googleToken == null) { onDone(null, FAILED); return }
                    val auth = FirebaseAuth.getInstance()
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(googleToken, null)).addOnCompleteListener { signIn ->
                        val user = auth.currentUser
                        if (!signIn.isSuccessful || user == null) { onDone(null, FAILED); return@addOnCompleteListener }
                        user.getIdToken(true).addOnCompleteListener { t ->
                            val tok: String? = if (t.isSuccessful) t.result?.token else null
                            auth.signOut()   // खेल का अपना सत्र सर्वर देता है; Firebase सत्र की ज़रूरत नहीं
                            if (tok.isNullOrEmpty()) onDone(null, FAILED) else onDone(tok, OK)
                        }
                    }
                }
                override fun onError(e: GetCredentialException) {
                    onDone(null, when (e) {
                        is GetCredentialCancellationException -> CANCELLED
                        is NoCredentialException -> NO_ACCOUNT
                        else -> FAILED
                    })
                }
            }
        )
    }
}
