package net.afanasev.otonfm.auth.ui

import android.app.Application
import android.content.Context
import android.widget.Toast
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import net.afanasev.otonfm.R
import net.afanasev.otonfm.auth.data.AuthRepository
import net.afanasev.otonfm.auth.data.DataStoreManager
import net.afanasev.otonfm.auth.data.UserDocument
import net.afanasev.otonfm.auth.data.UserModel
import net.afanasev.otonfm.auth.data.UserRepository
import net.afanasev.otonfm.common.log.Logger

/** How long after a profile edit the next one is allowed. */
internal const val PROFILE_EDIT_COOLDOWN_MS = 60 * 60 * 1000L

/** How long until the profile may be edited again; 0 for a new profile or a finished cooldown. */
internal fun profileEditCooldownRemainingMs(isEdit: Boolean, lastUpdateAt: Long, now: Long): Long =
    if (isEdit) (lastUpdateAt + PROFILE_EDIT_COOLDOWN_MS - now).coerceAtLeast(0) else 0

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface AuthState {
        data object Loading : AuthState
        data object NotAuthenticated : AuthState
        data object NeedsProfileSetup : AuthState
        data class Authenticated(val uid: String, val user: UserModel) : AuthState
    }

    sealed interface ProfileSaveState {
        data object Idle : ProfileSaveState
        data object Saving : ProfileSaveState
        data object Failed : ProfileSaveState
    }

    private val authRepository = AuthRepository()
    private val userRepository = UserRepository()
    private val dataStore = DataStoreManager(application)

    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _navigateToProfileSetup = MutableSharedFlow<Unit>()
    val navigateToProfileSetup: SharedFlow<Unit> = _navigateToProfileSetup.asSharedFlow()

    private val _profileSaveState = MutableStateFlow<ProfileSaveState>(ProfileSaveState.Idle)
    val profileSaveState: StateFlow<ProfileSaveState> = _profileSaveState.asStateFlow()

    private val _profileSaved = MutableSharedFlow<Unit>()

    /** Emits once the server has stored a profile [submitProfile] sent. */
    val profileSaved: SharedFlow<Unit> = _profileSaved.asSharedFlow()

    /**
     * Whether the profile form may be submitted: always for a new profile, and for an edit once
     * [PROFILE_EDIT_COOLDOWN_MS] has passed since the last one. False until the time is loaded.
     */
    val canSubmitProfile: StateFlow<Boolean> =
        combine(
            // Only the edit mode matters: user-document updates mustn't restart the wait.
            _authState.map { it is AuthState.Authenticated }.distinctUntilChanged(),
            dataStore.lastProfileUpdateAt,
        ) { isEdit, lastUpdate -> isEdit to lastUpdate }
            .transformLatest { (isEdit, lastUpdate) ->
                val remaining = profileEditCooldownRemainingMs(isEdit, lastUpdate, System.currentTimeMillis())
                if (remaining > 0) {
                    emit(false)
                    // Re-enables the button once the hour is over, even with nothing else changing.
                    delay(remaining)
                }
                emit(true)
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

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
        // The cooldown is per account: the next account starts with none.
        viewModelScope.launch { dataStore.saveLastProfileUpdateAt(0L) }
    }

    /**
     * Creates the profile, or updates it when the user already has one. The screen stays open
     * while [profileSaveState] is [ProfileSaveState.Saving] and closes on [profileSaved]. Offline,
     * Firestore waits for the server rather than failing, so saving lasts until it's back.
     */
    fun submitProfile(displayName: String, countryFlag: String) {
        val uid = authRepository.currentUser?.uid ?: return
        if (_profileSaveState.value == ProfileSaveState.Saving) return
        val isEdit = _authState.value is AuthState.Authenticated
        _profileSaveState.value = ProfileSaveState.Saving
        viewModelScope.launch {
            try {
                if (isEdit) {
                    userRepository.updateProfile(uid, displayName, countryFlag)
                    // Only a stored edit starts the cooldown.
                    dataStore.saveLastProfileUpdateAt(System.currentTimeMillis())
                } else {
                    // The user's document listener picks up the new profile.
                    userRepository.createUser(uid, displayName, countryFlag)
                }
                _profileSaveState.value = ProfileSaveState.Idle
                _profileSaved.emit(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.logChatError(if (isEdit) "update_profile" else "create_profile", e)
                _profileSaveState.value = ProfileSaveState.Failed
            }
        }
    }

    /** Called when the profile screen opens, so an error from an earlier visit doesn't show. */
    fun clearProfileSaveError() {
        if (_profileSaveState.value == ProfileSaveState.Failed) {
            _profileSaveState.value = ProfileSaveState.Idle
        }
    }

}
