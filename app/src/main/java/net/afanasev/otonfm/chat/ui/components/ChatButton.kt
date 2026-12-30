package net.afanasev.otonfm.chat.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.afanasev.otonfm.R
import net.afanasev.otonfm.common.ui.components.Pill
import net.afanasev.otonfm.common.ui.style.OtonFmTheme

/**
 * Opens the chat from the home screen. The fill is lighter than the player's dark covers, so the
 * button stands out on them, and neutral, so the play button stays the only red one.
 */
@Composable
fun ChatButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Pill(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                shape = CircleShape,
            ),
        containerColor = MaterialTheme.colorScheme.surfaceBright.copy(alpha = 0.85f),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Chat,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.chat_button_label),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Preview
@Composable
private fun ChatButtonPreview() {
    OtonFmTheme(isDarkMode = false) {
        ChatButton(onClick = {})
    }
}

@Preview(backgroundColor = 0xFF000000, showBackground = true)
@Composable
private fun ChatButtonDarkPreview() {
    OtonFmTheme(isDarkMode = true) {
        ChatButton(onClick = {})
    }
}
