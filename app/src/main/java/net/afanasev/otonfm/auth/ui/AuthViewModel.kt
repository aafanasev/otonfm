package net.afanasev.otonfm.auth.ui

import android.app.Application
import android.content.Context
import android.widget.Toast
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import net.afanasev.otonfm.R
import net.afanasev.otonfm.auth.data.AuthRepository
import net.afanasev.otonfm.auth.data.UserDocument
import net.afanasev.otonfm.auth.data.UserModel
import net.afanasev.otonfm.auth.data.UserRepository
import net.afanasev.otonfm.common.log.Logger

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface AuthState {
        data object Loading : AuthState
        data object NotAuthenticated : AuthState
        data object NeedsProfileSetup : AuthState
        data class Authenticated(val uid: String, val user: UserModel) : AuthState
    }

    private val authRepository = AuthRepository()
    private val userRepository = UserRepository()

    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _navigateToProfileSetup = MutableSharedFlow<Unit>()
    val navigateToProfileSetup: SharedFlow<Unit> = _navigateToProfileSetup.asSharedFlow()

    /** Set while signing in, so a new user is taken to the profile setup once it's known. */
    @Volatile private var pendingSignIn = false

    init {
        // flatMapLatest drops the previous user's document listener on every sign-in, sign-out
        // or account switch, so a stale listener can't bring back a signed-out user.
        authRepository.observeAuthState()
            .flatMapLatest { firebaseUser ->
                if (firebaseUser == null) {
                    flowOf(AuthState.NotAuthenticated)
                } else {
                    userRepository.observeUser(firebaseUser.uid)
                        .map { it.toAuthState(firebaseUser.uid) }
                        .onStart { emit(AuthState.Loading) }
                }
            }
            .onEach { state ->
                _authState.value = state
                if (state != AuthState.Loading && pendingSignIn) {
                    pendingSignIn = false
                    if (state == AuthState.NeedsProfileSetup) _navigateToProfileSetup.emit(Unit)
                }
            }
            .launchIn(viewModelScope)
    }

    private fun UserDocument.toAuthState(uid: String): AuthState = when (this) {
        is UserDocument.Found -> AuthState.Authenticated(uid, user)
        UserDocument.Missing -> AuthState.NeedsProfileSetup
        UserDocument.Failed -> AuthState.NotAuthenticated
    }

    fun signIn(context: Context) {
        viewModelScope.launch {
            pendingSignIn = true
            _authState.value = AuthState.Loading
            val result = authRepository.signInWithGoogle(context)
            result.onSuccess { Logger.onChatSignIn() }
            result.onFailure { e ->
                // Closing the account picker is a choice, not an error.
                if (e !is GetCredentialCancellationException) Logger.logChatError("sign_in", e)
                _authState.value = AuthState.NotAuthenticated
                pendingSignIn = false
                Toast.makeText(context, R.string.chat_sign_in_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun requestProfileSetup() {
        viewModelScope.launch {
            _navigateToProfileSetup.emit(Unit)
        }
    }

    fun signOut() {
        authRepository.signOut()
    }

    fun saveProfile(displayName: String, countryFlag: String) {
        val uid = authRepository.currentUser?.uid ?: return
        viewModelScope.launch {
            try {
                // The user's document listener picks up the new profile.
                userRepository.createUser(uid, displayName, countryFlag)
            } catch (e: Exception) {
                Logger.logChatError("create_profile", e)
            }
        }
    }

    fun updateProfile(displayName: String, countryFlag: String) {
        val uid = authRepository.currentUser?.uid ?: return
        viewModelScope.launch {
            try {
                userRepository.updateProfile(uid, displayName, countryFlag)
            } catch (e: Exception) {
                Logger.logChatError("update_profile", e)
            }
        }
    }

}
