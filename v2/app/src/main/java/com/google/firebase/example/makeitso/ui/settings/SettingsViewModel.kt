package com.google.firebase.example.makeitso.ui.settings

import android.app.Activity
import android.content.Context
import com.google.firebase.example.makeitso.MainViewModel
import com.google.firebase.example.makeitso.R
import com.google.firebase.example.makeitso.data.datasource.CredentialDataSource
import com.google.firebase.example.makeitso.data.model.ErrorMessage
import com.google.firebase.example.makeitso.data.model.UserProfile
import com.google.firebase.example.makeitso.data.repository.AuthRepository
import com.google.firebase.example.makeitso.data.repository.PasskeyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val credentials: CredentialDataSource,
    private val passkeyRepository: PasskeyRepository
) : MainViewModel() {
    private val _profile = MutableStateFlow<UserProfile?>(null)
    val profile: StateFlow<UserProfile?>
        get() = _profile.asStateFlow()

    fun loadCurrentUser(showErrorSnackbar: (ErrorMessage) -> Unit) {
        launchCatching(showErrorSnackbar) {
            _profile.value = authRepository.loadProfile()
        }
    }

    fun addPasskey(activity: Activity, showErrorSnackbar: (ErrorMessage) -> Unit) {
        launchCatching(showErrorSnackbar) {
            if (passkeyRepository.addPasskey(activity)) {
                showErrorSnackbar(ErrorMessage.IdError(R.string.passkey_added))
            } else {
                showErrorSnackbar(ErrorMessage.IdError(R.string.passkey_add_cancelled))
            }
        }
    }

    fun signOut(context: Context, showErrorSnackbar: (ErrorMessage) -> Unit) {
        launchCatching(showErrorSnackbar) {
            authRepository.signOut()
            credentials.clearState(context)
        }
    }

    fun deleteAccount(context: Context, showErrorSnackbar: (ErrorMessage) -> Unit) {
        launchCatching(showErrorSnackbar) {
            authRepository.deleteAccount()
            credentials.clearState(context)
        }
    }
}