package com.google.firebase.example.makeitso.data.datasource

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.example.makeitso.data.model.UserProfile
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

class AuthRemoteDataSource @Inject constructor(
    private val auth: FirebaseAuth
) {
    val currentUser: FirebaseUser? get() = auth.currentUser

    val currentUserFlow: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    val currentUserIdFlow: Flow<String?> get() = currentUserFlow.map { it?.uid }

    suspend fun signUp(email: String, password: String) {
        auth.createUserWithEmailAndPassword(email, password).await()
    }

    suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email, password).await()
    }

    suspend fun signInWithGoogle(idToken: String) {
        auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
    }

    suspend fun signInWithCustomToken(customToken: String) {
        auth.signInWithCustomToken(customToken).await()
    }

    suspend fun loadProfile(): UserProfile? {
        val user = auth.currentUser ?: return null
        val token = user.getIdToken(false).await()
        val method = when (token.signInProvider) {
            "google.com" -> "Google"
            "password" -> "Email / пароль"
            "custom" -> "Passkey"
            else -> token.signInProvider ?: "—"
        }
        return UserProfile(
            uid = user.uid,
            signInMethod = method,
            email = user.email,
            displayName = user.displayName
        )
    }

    fun signOut() {
        auth.signOut()
    }

    suspend fun deleteAccount() {
        auth.currentUser!!.delete().await()
    }
}