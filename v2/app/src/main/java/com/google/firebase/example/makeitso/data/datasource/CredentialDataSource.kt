package com.google.firebase.example.makeitso.data.datasource

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.example.makeitso.BuildConfig
import javax.inject.Inject

sealed interface SystemCredential {
    data class Password(val email: String, val password: String) : SystemCredential
    data class Google(val idToken: String) : SystemCredential
}

class CredentialDataSource @Inject constructor() {

    suspend fun savePassword(activity: Activity, email: String, password: String) {
        try {
            CredentialManager.create(activity)
                .createCredential(activity, CreatePasswordRequest(email, password))
        } catch (e: Exception) {
            Log.w("CredentialAuth", "Failed to save password", e)
        }
    }

    suspend fun get(activity: Activity): SystemCredential? {
        val request = GetCredentialRequest(
            listOf(
                GetPasswordOption(),
                GetGoogleIdOption.Builder()
                    .setServerClientId(BuildConfig.WEB_CLIENT_ID)
                    .setFilterByAuthorizedAccounts(false)
                    .build()
            )
        )
        return try {
            val credential = CredentialManager.create(activity)
                .getCredential(activity, request).credential
            when {
                credential is PasswordCredential ->
                    SystemCredential.Password(credential.id, credential.password)
                credential is CustomCredential &&
                        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL ->
                    SystemCredential.Google(GoogleIdTokenCredential.createFrom(credential.data).idToken)
                else -> null
            }
        } catch (e: GetCredentialCancellationException) {
            Log.d("CredentialAuth", "Cancelled by user")
            null
        } catch (e: GetCredentialException) {
            Log.w("CredentialAuth", "Failed to get credential", e)
            null
        }
    }

    suspend fun clearState(context: Context) {
        runCatching {
            CredentialManager.create(context.applicationContext)
                .clearCredentialState(ClearCredentialStateRequest())
        }
    }
}