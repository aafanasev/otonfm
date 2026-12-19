package net.afanasev.otonfm.chat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import net.afanasev.otonfm.common.ui.components.FlagIcon
import net.afanasev.otonfm.common.ui.components.YAKUTIA_FLAG
import net.afanasev.otonfm.common.ui.components.YAKUTIA_FLAG_DESCRIPTION
import net.afanasev.otonfm.common.ui.components.YakutiaFlag
import net.afanasev.otonfm.chat.data.MessageModel
import net.afanasev.otonfm.chat.data.MessageType
import net.afanasev.otonfm.common.ui.style.OtonFmTheme
import net.afanasev.otonfm.common.ui.style.UserNameColors

private fun colorForName(name: String): Color =
    UserNameColors[name.hashCode().mod(UserNameColors.size)]

@Composable
private fun nameColor(name: String, isAdmin: Boolean): Color =
    if (isAdmin) MaterialTheme.colorScheme.primary else colorForName(name)

@Composable
private fun AuthorHeader(
    authorFlag: String,
    authorName: String,
    authorIsAdmin: Boolean,
    flagSize: Dp = 18.dp,
) {
    FlagIcon(authorFlag, flagSize)
    Spacer(modifier = Modifier.width(4.dp))
    Text(
        text = "$authorName:",
        fontWeight = FontWeight.Bold,
        color = nameColor(authorName, authorIsAdmin),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
fun MessageRow(
    message: MessageModel,
    modifier: Modifier = Modifier,
) {
    when (MessageType.fromValue(message.type)) {
        MessageType.USER_MESSAGE -> UserMessageRow(message, modifier)
        MessageType.SONG_REQUEST -> SongRequestRow(message, modifier)
        MessageType.ADMIN_ANNOUNCEMENT -> AdminAnnouncementRow(message, modifier)
        MessageType.SYSTEM -> SystemMessageRow(message, modifier)
    }
}

@Composable
private fun UserMessageRow(message: MessageModel, modifier: Modifier = Modifier) {
    val nameColor = nameColor(message.authorName, message.authorIsAdmin)
    val isYakutia = message.authorFlag == YAKUTIA_FLAG
    val flagKey = "flag"

    val annotated = buildAnnotatedString {
        if (isYakutia) {
            // The alternate text stands in for the image when the text is read aloud or copied.
            appendInlineContent(flagKey, YAKUTIA_FLAG_DESCRIPTION)
        } else {
            append(message.authorFlag)
        }
        append(" ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = nameColor)) {
            append("${message.authorName}:")
        }
        append(" ")
        append(message.text)
    }

    val inlineContent = if (isYakutia) {
        mapOf(flagKey to InlineTextContent(
            placeholder = Placeholder(
                width = 1.3.em,
                height = 1.3.em,
                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
            )
        ) {
            YakutiaFlag(modifier = Modifier.fillMaxSize())
        })
    } else {
        emptyMap()
    }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp),
    )
}

@Composable
private fun SongRequestRow(message: MessageModel, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AuthorHeader(message.authorFlag, message.authorName, message.authorIsAdmin)
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = "${message.songArtist} — ${message.songTitle}",
                fontStyle = FontStyle.Italic,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (message.text.isNotBlank()) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 20.dp),
            )
        }
    }
}

@Composable
private fun AdminAnnouncementRow(message: MessageModel, modifier: Modifier = Modifier) {
    // A red bar at the start rather than a filled box, so it doesn't look like the pinned banner.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
        )
        Spacer(modifier = Modifier.width(8.dp))
        if (message.isPinned) {
            Icon(
                imageVector = Icons.Filled.PushPin,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = message.text,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SystemMessageRow(message: MessageModel, modifier: Modifier = Modifier) {
    Text(
        text = message.text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

// region Previews

private val previewUserMessage = MessageModel(
    type = MessageType.USER_MESSAGE.value,
    authorName = "Иван",
    authorFlag = "🇷🇺",
    text = "Привет всем!",
)

private val previewAdminMessage = MessageModel(
    type = MessageType.USER_MESSAGE.value,
    authorName = "Admin",
    authorFlag = "🇷🇺",
    authorIsAdmin = true,
    text = "Добро пожаловать на эфир",
)

private val previewSongRequest = MessageModel(
    type = MessageType.SONG_REQUEST.value,
    authorName = "Мария",
    authorFlag = "🇾🇦",
    songArtist = "Земфира",
    songTitle = "Хочешь",
    text = "пожалуйста!",
)

private val previewAnnouncement = MessageModel(
    type = MessageType.ADMIN_ANNOUNCEMENT.value,
    text = "Сегодня прямой эфир в 20:00",
    isPinned = true,
)

private val previewLongMessage = MessageModel(
    type = MessageType.USER_MESSAGE.value,
    authorName = "Александр Александров",
    authorFlag = "🇷🇺",
    text = "Очень длинное сообщение которое точно не влезет в одну строку и раньше сжималось в узкий правый столбец",
)

private val previewSystemMessage = MessageModel(
    type = MessageType.SYSTEM.value,
    text = "Иван присоединился к чату",
)

@Preview(showBackground = true, name = "All types — Light")
@Composable
private fun MessageRowAllTypesLightPreview() {
    OtonFmTheme(isDarkMode = false) {
        Column {
            MessageRow(previewUserMessage)
            MessageRow(previewAdminMessage)
            MessageRow(previewLongMessage)
            MessageRow(previewSongRequest)
            MessageRow(previewAnnouncement)
            MessageRow(previewSystemMessage)
        }
    }
}

@Preview(showBackground = true, name = "All types — Dark")
@Composable
private fun MessageRowAllTypesDarkPreview() {
    OtonFmTheme(isDarkMode = true) {
        Column {
            MessageRow(previewUserMessage)
            MessageRow(previewAdminMessage)
            MessageRow(previewLongMessage)
            MessageRow(previewSongRequest)
            MessageRow(previewAnnouncement)
            MessageRow(previewSystemMessage)
        }
    }
}

// endregion
