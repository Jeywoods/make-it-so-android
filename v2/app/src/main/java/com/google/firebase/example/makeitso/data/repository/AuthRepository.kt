package com.google.firebase.example.makeitso.data.repository

import com.google.firebase.auth.FirebaseUser
import com.google.firebase.example.makeitso.data.datasource.AuthRemoteDataSource
import com.google.firebase.example.makeitso.data.model.UserProfile
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class AuthRepository @Inject constructor(
    private val authRemoteDataSource: AuthRemoteDataSource
) {
    val currentUser: FirebaseUser? get() = authRemoteDataSource.currentUser
    val currentUserFlow: Flow<FirebaseUser?> = authRemoteDataSource.currentUserFlow
    val currentUserIdFlow: Flow<String?> = authRemoteDataSource.currentUserIdFlow

    suspend fun signIn(email: String, password: String) =
        authRemoteDataSource.signIn(email, password)

    suspend fun signUp(email: String, password: String) =
        authRemoteDataSource.signUp(email, password)

    suspend fun signInWithGoogle(idToken: String) =
        authRemoteDataSource.signInWithGoogle(idToken)

    suspend fun signInWithCustomToken(customToken: String) =
        authRemoteDataSource.signInWithCustomToken(customToken)

    suspend fun loadProfile(): UserProfile? = authRemoteDataSource.loadProfile()

    fun signOut() = authRemoteDataSource.signOut()

    suspend fun deleteAccount() = authRemoteDataSource.deleteAccount()
}