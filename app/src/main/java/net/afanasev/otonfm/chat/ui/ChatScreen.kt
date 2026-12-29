package net.afanasev.otonfm.chat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.afanasev.otonfm.chat.data.MessageModel
import net.afanasev.otonfm.chat.ui.components.ChatInputBar
import net.afanasev.otonfm.chat.ui.components.MessageRow
import net.afanasev.otonfm.chat.ui.components.PinnedMessageBanner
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

    ChatScreen(
        messages = messages,
        pinnedMessage = pinnedMessage,
        inputText = inputText,
        canSend = canSend,
        containsProfanity = containsProfanity,
        onTextChange = chatViewModel::updateInputText,
        onSend = onSend,
    )
}

/** The chat drawn from plain values, so it can be shown without a [ChatViewModel]. */
@Composable
fun ChatScreen(
    messages: List<MessageModel>,
    pinnedMessage: MessageModel?,
    inputText: String,
    canSend: Boolean,
    containsProfanity: Boolean,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    val listState = rememberLazyListState()

    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty() && listState.firstVisibleItemIndex == 0) {
            listState.animateScrollToItem(0)
        }
    }

    val ime = WindowInsets.ime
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
