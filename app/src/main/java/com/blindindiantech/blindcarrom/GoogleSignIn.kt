package com.blindindiantech.blindcarrom

import android.app.Activity
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Google sign-in through Credential Manager. Web client ID is public. */
object GoogleSignIn {
    private const val WEB_CLIENT_ID = "66236014649-68k5vloesk80uai5vhj8pc79bkc5uol9.apps.googleusercontent.com"

    /** Calls onDone with the Google ID token, or with "" when cancelled or failed. */
    fun start(act: Activity, onDone: (String, String) -> Unit) {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(WEB_CLIENT_ID)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        CredentialManager.create(act).getCredentialAsync(act, request, null, ContextCompat.getMainExecutor(act),
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    val cred = result.credential
                    if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                        try { onDone(GoogleIdTokenCredential.createFrom(cred.data).idToken, "") } catch (ex: Exception) { onDone("", "Parse: " + ex.javaClass.simpleName) }
                    } else onDone("", "Unexpected credential type: " + cred.type)
                }
                override fun onError(e: GetCredentialException) { onDone("", e.javaClass.simpleName + ": " + (e.message ?: "")) }
            })
    }
}