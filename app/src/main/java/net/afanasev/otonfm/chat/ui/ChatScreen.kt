package net.afanasev.otonfm.chat.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.afanasev.otonfm.chat.data.MessageModel
import net.afanasev.otonfm.chat.ui.components.AudioSubmissionCard
import net.afanasev.otonfm.chat.ui.components.ChatInputBar
import net.afanasev.otonfm.chat.ui.components.MessageRow
import net.afanasev.otonfm.chat.ui.components.PinnedMessageBanner
import net.afanasev.otonfm.common.config.AudioSubmission
import net.afanasev.otonfm.common.config.RemoteConfig
import net.afanasev.otonfm.common.log.Logger
import kotlin.math.roundToInt

/** The share of the screen the chat sheet takes while the keyboard leaves it enough room. */
private const val SHEET_FRACTION = 0.75f

/**
 * The least height the chat keeps above the keyboard: room for the pinned banner, a few messages
 * and the input bar.
 */
private val MinChatHeight = 240.dp

@Composable
fun ChatScreen(chatViewModel: ChatViewModel, onSend: () -> Unit) {
    val messages by chatViewModel.messages.collectAsStateWithLifecycle()
    val inputText by chatViewModel.inputText.collectAsStateWithLifecycle()
    val canSend by chatViewModel.canSend.collectAsStateWithLifecycle()
    val containsProfanity by chatViewModel.containsProfanity.collectAsStateWithLifecycle()
    val pinnedMessage by chatViewModel.pinnedMessage.collectAsStateWithLifecycle()
    val audioSubmission by RemoteConfig.audioSubmission.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var telegramInstalled by remember { mutableStateOf(isTelegramInstalled(context)) }
    // Telegram may be installed or removed while the chat is in the background.
    LifecycleResumeEffect(Unit) {
        telegramInstalled = isTelegramInstalled(context)
        onPauseOrDispose {}
    }

    ChatScreen(
        messages = messages,
        pinnedMessage = pinnedMessage,
        audioSubmission = audioSubmission.takeIf { telegramInstalled },
        inputText = inputText,
        canSend = canSend,
        containsProfanity = containsProfanity,
        onTextChange = chatViewModel::updateInputText,
        onSend = onSend,
        onAudioSubmissionClick = { submission ->
            Logger.onAudioSubmissionClick()
            context.startActivity(Intent(Intent.ACTION_VIEW, submission.telegramUrl.toUri()))
        },
    )
}

/**
 * Whether any Telegram app is installed, including Telegram X and other clients. On Android 11
 * and later it sees only the apps matching the `tg` intent in the manifest's `queries`.
 */
private fun isTelegramInstalled(context: Context): Boolean =
    Intent(Intent.ACTION_VIEW, "tg://resolve".toUri()).resolveActivity(context.packageManager) != null

/** The chat drawn from plain values, so it can be shown without a [ChatViewModel]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    messages: List<MessageModel>,
    pinnedMessage: MessageModel?,
    audioSubmission: AudioSubmission?,
    inputText: String,
    canSend: Boolean,
    containsProfanity: Boolean,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onAudioSubmissionClick: (AudioSubmission) -> Unit,
) {
    val listState = rememberLazyListState()

    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty() && listState.firstVisibleItemIndex == 0) {
            listState.animateScrollToItem(0)
        }
    }

    val ime = WindowInsets.ime
    // The target changes when the keyboard starts to move, so the card folds and unfolds along
    // with it. isImeVisible may change only once the keyboard has closed.
    val keyboardOpen = WindowInsets.imeAnimationTarget.getBottom(LocalDensity.current) > 0
    Column(
        modifier = Modifier
            // Reads the keyboard while measuring, so its animation relayouts without recomposing.
            .layout { measurable, constraints ->
                val height = chatSheetHeight(
                    maxHeight = constraints.maxHeight,
                    imeHeight = ime.getBottom(this),
                    minChatHeight = MinChatHeight.roundToPx(),
                )
                val placeable = measurable.measure(
                    constraints.copy(minHeight = height, maxHeight = height)
                )
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .imePadding()
    ) {
        // Hidden while typing, to leave the messages room above the keyboard.
        AnimatedVisibility(visible = audioSubmission != null && !keyboardOpen) {
            audioSubmission?.let {
                AudioSubmissionCard(audioSubmission = it, onClick = { onAudioSubmissionClick(it) })
            }
        }
        pinnedMessage?.let { PinnedMessageBanner(message = it) }
        LazyColumn(
            state = listState,
            reverseLayout = true,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            items(messages.asReversed(), key = { it.id }) { message ->
                MessageRow(message = message)
            }
        }

        ChatInputBar(
            text = inputText,
            containsProfanity = containsProfanity,
            canSend = canSend,
            onTextChange = onTextChange,
            onSend = onSend,
        )
    }
}

/**
 * The chat sheet's height, before the keyboard's padding: [SHEET_FRACTION] of [maxHeight], or more
 * while that would leave the chat less than [minChatHeight] above the keyboard, as in landscape.
 * It never grows past [maxHeight].
 */
internal fun chatSheetHeight(maxHeight: Int, imeHeight: Int, minChatHeight: Int): Int =
    maxOf((maxHeight * SHEET_FRACTION).roundToInt(), minOf(maxHeight, imeHeight + minChatHeight))
