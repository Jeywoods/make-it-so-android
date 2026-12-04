package com.google.firebase.example.makeitso.data.model

data class UserProfile(
    val uid: String,
    val signInMethod: String,
    val email: String?,
    val displayName: String?
)