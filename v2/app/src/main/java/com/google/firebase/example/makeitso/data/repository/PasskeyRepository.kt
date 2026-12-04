package com.google.firebase.example.makeitso.data.repository

import android.app.Activity
import com.google.firebase.example.makeitso.data.datasource.AuthRemoteDataSource
import com.google.firebase.example.makeitso.data.datasource.PasskeyDataSource
import javax.inject.Inject

class PasskeyRepository @Inject constructor(
    private val passkeyDataSource: PasskeyDataSource,
    private val authRemoteDataSource: AuthRemoteDataSource
) {
    suspend fun addPasskey(activity: Activity): Boolean {
        val options = passkeyDataSource.getRegistrationOptions()
        val response = passkeyDataSource.createPasskey(activity, options.optionsJson)
            ?: return false
        return passkeyDataSource.verifyRegistration(response, options.challenge)
    }

    suspend fun signInWithPasskey(activity: Activity): Boolean {
        val options = passkeyDataSource.getAuthenticationOptions()
        val response = passkeyDataSource.getPasskey(activity, options.optionsJson)
            ?: return false
        val customToken = passkeyDataSource.verifyAuthentication(response, options.challenge)
            ?: return false
        authRemoteDataSource.signInWithCustomToken(customToken)
        return true
    }
}
