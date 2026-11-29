package net.afanasev.otonfm.chat.ui

import android.app.Application
import android.os.SystemClock
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import net.afanasev.otonfm.R
import net.afanasev.otonfm.auth.data.UserModel
import net.afanasev.otonfm.chat.data.ChatRepository
import net.afanasev.otonfm.chat.data.MessageModel
import net.afanasev.otonfm.chat.data.ProfanityFilter
import net.afanasev.otonfm.common.log.Logger

private const val SEND_TIMEOUT_MS = 15_000L

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val chatRepository = ChatRepository()

    private val _messages = MutableStateFlow<List<MessageModel>>(emptyList())
    val messages: StateFlow<List<MessageModel>> = _messages.asStateFlow()

    private val _pinnedMessage = MutableStateFlow<MessageModel?>(null)
    val pinnedMessage: StateFlow<MessageModel?> = _pinnedMessage.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _canSend = MutableStateFlow(true)
    val canSend: StateFlow<Boolean> = _canSend.asStateFlow()

    private val _containsProfanity = MutableStateFlow(false)
    val containsProfanity: StateFlow<Boolean> = _containsProfanity.asStateFlow()

    init {
        chatRepository.observeMessages()
            .onEach { _messages.value = it }
            .launchIn(viewModelScope)
        chatRepository.observePinnedMessage()
            .onEach { _pinnedMessage.value = it }
            .launchIn(viewModelScope)
    }

    fun sendMessage(uid: String, user: UserModel) {
        val text = _inputText.value.trim()
        if (text.isEmpty() || text.length > 500) return
        if (ProfanityFilter.containsProfanity(text)) return
        if (!_canSend.value) return
        _inputText.value = ""
        _canSend.value = false
        viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            // Offline, Firestore queues the write and this waits, without failing, until it
            // reaches the server. Report a long wait; the write still goes through later.
            val slowSend = launch {
                delay(SEND_TIMEOUT_MS)
                Logger.logChatError("send_timeout", null)
            }
            try {
                chatRepository.sendMessage(text, uid, user)
                slowSend.cancel()
                Logger.onChatMessageSend(SystemClock.elapsedRealtime() - startedAt)
                delay(10_000)
                _canSend.value = true
            } catch (e: CancellationException) {
                throw e // the activity is gone: not a send failure
            } catch (e: Exception) {
                slowSend.cancel()
                Logger.logChatError("send", e)
                // Through updateInputText, so the profanity flag matches what the field shows.
                updateInputText(restoredDraft(currentDraft = _inputText.value, failedText = text))
                _canSend.value = true
                Toast.makeText(
                    getApplication(),
                    R.string.chat_send_error,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun updateInputText(text: String) {
        val trimmed = text.take(500)
        _inputText.value = trimmed
        _containsProfanity.value = ProfanityFilter.containsProfanity(trimmed)
    }
}

/**
 * What the input shows after a send fails. The field stays editable while the send waits, so a
 * newer draft typed meanwhile is kept; the failed text comes back only into an empty field.
 */
internal fun restoredDraft(currentDraft: String, failedText: String): String =
    if (currentDraft.isBlank()) failedText else currentDraft
