package com.google.firebase.example.makeitso.ui.signin

import android.app.Activity
import com.google.firebase.example.makeitso.MainViewModel
import com.google.firebase.example.makeitso.R
import com.google.firebase.example.makeitso.data.datasource.CredentialDataSource
import com.google.firebase.example.makeitso.data.datasource.SystemCredential
import com.google.firebase.example.makeitso.data.model.ErrorMessage
import com.google.firebase.example.makeitso.data.repository.AuthRepository
import com.google.firebase.example.makeitso.data.repository.PasskeyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class SignInViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val credentials: CredentialDataSource,
    private val passkeyRepository: PasskeyRepository
) : MainViewModel() {
    private val _shouldRestartApp = MutableStateFlow(false)
    val shouldRestartApp: StateFlow<Boolean>
        get() = _shouldRestartApp.asStateFlow()

    fun signIn(email: String, password: String, showErrorSnackbar: (ErrorMessage) -> Unit) {
        launchCatching(showErrorSnackbar) {
            authRepository.signIn(email, password)
            _shouldRestartApp.value = true
        }
    }

    fun signInWithSystemDialog(
        activity: Activity,
        showErrorSnackbar: (ErrorMessage) -> Unit,
        silent: Boolean = false
    ) {
        launchCatching(if (silent) { _ -> } else showErrorSnackbar) {
            when (val credential = credentials.get(activity)) {
                is SystemCredential.Password ->
                    authRepository.signIn(credential.email, credential.password)
                is SystemCredential.Google ->
                    authRepository.signInWithGoogle(credential.idToken)
                null -> {
                    if (!silent) {
                        showErrorSnackbar(ErrorMessage.StringError("Нет доступных аккаунтов или вход отменён"))
                    }
                    return@launchCatching
                }
            }
            _shouldRestartApp.value = true
        }
    }

    fun signInWithPasskey(activity: Activity, showErrorSnackbar: (ErrorMessage) -> Unit) {
        launchCatching(showErrorSnackbar) {
            if (passkeyRepository.signInWithPasskey(activity)) {
                _shouldRestartApp.value = true
            } else {
                showErrorSnackbar(ErrorMessage.IdError(R.string.passkey_sign_in_cancelled))
            }
        }
    }
}