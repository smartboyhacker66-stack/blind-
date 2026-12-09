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
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider

/** Google से ID token लेना. सफल हो तो टोकन, वरना null. lastError में कारण रहता है. */
object GoogleSignIn {
    @Volatile var lastError: String = ""

    fun getIdToken(activity: Activity, webClientId: String, onDone: (String?) -> Unit) {
        lastError = ""
        // पहले बटन वाला (पूरा) Google साइन-इन फ़्लो: यह बिना पहले से अधिकृत खाते के भी काम करता है
        val primary = GetSignInWithGoogleOption.Builder(webClientId).build()
        request(activity, GetCredentialRequest.Builder().addCredentialOption(primary).build()) { tok, e ->
            if (tok != null || e is GetCredentialCancellationException) { onDone(tok); return@request }
            // बैकअप: bottom-sheet वाला खाता-चयन
            val alt = GetGoogleIdOption.Builder().setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId).setAutoSelectEnabled(false).build()
            request(activity, GetCredentialRequest.Builder().addCredentialOption(alt).build()) { t2, _ -> onDone(t2) }
        }
    }

    /** Google का टोकन Firebase Auth में डालकर Firebase का ID token लौटाता है. google-services.json न हो या कुछ फ़ेल हो तो null (तब सर्वर को Google का टोकन ही भेजा जाता है). */
    fun firebaseToken(googleIdToken: String, onDone: (String?) -> Unit) {
        try {
            val auth = FirebaseAuth.getInstance()
            auth.signInWithCredential(GoogleAuthProvider.getCredential(googleIdToken, null)).addOnCompleteListener { t ->
                val u = if (t.isSuccessful) t.result?.user else null
                if (u == null) { lastError = "firebase: " + (t.exception?.message ?: ""); onDone(null); return@addOnCompleteListener }
                u.getIdToken(false).addOnCompleteListener { r -> onDone(if (r.isSuccessful) r.result?.token else null) }
            }
        } catch (e: Exception) { lastError = "firebase: " + (e.message ?: e.javaClass.simpleName); onDone(null) }
    }

    private fun request(activity: Activity, req: GetCredentialRequest, cb: (String?, GetCredentialException?) -> Unit) {
        try {
            CredentialManager.create(activity).getCredentialAsync(
                activity, req, null, ContextCompat.getMainExecutor(activity),
                object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                    override fun onResult(result: GetCredentialResponse) {
                        val c = result.credential
                        if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                            val t = try { GoogleIdTokenCredential.createFrom(c.data).idToken } catch (e: Exception) { lastError = "parse: " + e.message; null }
                            cb(t, null)
                        } else { lastError = "unexpected credential"; cb(null, null) }
                    }
                    override fun onError(e: GetCredentialException) { lastError = e.javaClass.simpleName + ": " + (e.message ?: ""); cb(null, e) }
                }
            )
        } catch (e: Exception) { lastError = e.javaClass.simpleName + ": " + (e.message ?: ""); cb(null, null) }
    }
}
