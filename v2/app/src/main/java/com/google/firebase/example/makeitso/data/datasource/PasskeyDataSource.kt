package com.google.firebase.example.makeitso.data.datasource

import android.app.Activity
import android.util.Log
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.example.makeitso.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

data class PasskeyOptions(
    val optionsJson: String,
    val challenge: String
)

/**
 * Uses Credential Manager for passkey creation/assertion and talks to the
 * passkey relying-party server for challenge creation and verification.
 */
class PasskeyDataSource @Inject constructor(
    private val auth: FirebaseAuth
) {
    suspend fun getRegistrationOptions(): PasskeyOptions {
        val idToken = requireIdToken()
        return post(REGISTER_OPTIONS, idToken).toPasskeyOptions()
    }

    suspend fun getAuthenticationOptions(): PasskeyOptions {
        return post(SIGN_IN_OPTIONS).toPasskeyOptions()
    }

    suspend fun createPasskey(activity: Activity, optionsJson: String): String? {
        return try {
            val response = CredentialManager.create(activity)
                .createCredential(activity, CreatePublicKeyCredentialRequest(optionsJson))
            (response as CreatePublicKeyCredentialResponse).registrationResponseJson
        } catch (e: CreateCredentialException) {
            Log.w(TAG, "Could not create passkey", e)
            null
        }
    }

    suspend fun getPasskey(activity: Activity, optionsJson: String): String? {
        val request = GetCredentialRequest(
            listOf(GetPublicKeyCredentialOption(optionsJson))
        )
        return try {
            val credential = CredentialManager.create(activity)
                .getCredential(activity, request)
                .credential
            (credential as? PublicKeyCredential)?.authenticationResponseJson
        } catch (e: GetCredentialCancellationException) {
            Log.d(TAG, "Passkey selection cancelled")
            null
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Could not get passkey", e)
            null
        }
    }

    suspend fun verifyRegistration(responseJson: String, challenge: String): Boolean {
        val body = JSONObject()
            .put("responseJson", responseJson)
            .put("challenge", challenge)
        return post(REGISTER_VERIFY, requireIdToken(), body).optBoolean("ok")
    }

    suspend fun verifyAuthentication(responseJson: String, challenge: String): String? {
        val body = JSONObject()
            .put("responseJson", responseJson)
            .put("challenge", challenge)
        return post(SIGN_IN_VERIFY, body = body)
            .optString("customToken")
            .takeIf { it.isNotBlank() }
    }

    private suspend fun requireIdToken(): String {
        return auth.currentUser
            ?.getIdToken(false)
            ?.await()
            ?.token
            ?: error("You must be signed in to add a passkey")
    }

    private suspend fun post(
        path: String,
        idToken: String? = null,
        body: JSONObject? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val connection = (URL("${BuildConfig.PASSKEY_SERVER_URL.trimEnd('/')}$path")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doInput = true
            setRequestProperty("Content-Type", "application/json")
            if (idToken != null) {
                setRequestProperty("Authorization", "Bearer $idToken")
            }
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }

        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            if (code !in 200..299) {
                val serverMessage = runCatching {
                    JSONObject(text).optString("error")
                }.getOrNull()
                error(
                    if (serverMessage.isNullOrBlank()) {
                        "Passkey server error ($code)"
                    } else {
                        serverMessage
                    }
                )
            }

            JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.toPasskeyOptions(): PasskeyOptions {
        val optionsJson = optString("optionsJson")
        val challenge = optString("challenge")
        require(optionsJson.isNotBlank() && challenge.isNotBlank()) {
            "Invalid passkey options response"
        }
        return PasskeyOptions(optionsJson, challenge)
    }

    companion object {
        private const val TAG = "PasskeyAuth"
        private const val REGISTER_OPTIONS = "/passkeys/register/options"
        private const val REGISTER_VERIFY = "/passkeys/register/verify"
        private const val SIGN_IN_OPTIONS = "/passkeys/sign-in/options"
        private const val SIGN_IN_VERIFY = "/passkeys/sign-in/verify"
    }
}
