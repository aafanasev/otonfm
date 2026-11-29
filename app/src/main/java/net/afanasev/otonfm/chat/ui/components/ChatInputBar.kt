package net.afanasev.otonfm.chat.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.afanasev.otonfm.R

@Composable
fun ChatInputBar(
    text: String,
    containsProfanity: Boolean,
    canSend: Boolean,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isValid = text.isNotBlank() && !containsProfanity && canSend
    val fieldColor = MaterialTheme.colorScheme.surfaceContainerHigh

    // Aligned to the top, so the profanity error below the field doesn't move the button.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // A filled pill with no outline. The error shows in the text below and the cursor.
        TextField(
            value = text,
            onValueChange = onTextChange,
            placeholder = {
                Text(
                    text = stringResource(R.string.chat_input_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            isError = containsProfanity,
            supportingText = if (containsProfanity) {
                { Text(stringResource(R.string.chat_profanity_error)) }
            } else null,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { if (isValid) onSend() }),
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = fieldColor,
                unfocusedContainerColor = fieldColor,
                errorContainerColor = fieldColor,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        FilledIconButton(
            onClick = onSend,
            enabled = isValid,
            colors = IconButtonDefaults.filledIconButtonColors(
                disabledContainerColor = fieldColor,
            ),
            modifier = Modifier
                .padding(top = 4.dp)
                .size(48.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = stringResource(R.string.chat_send),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ChatInputBarEmptyPreview() {
    ChatInputBar(text = "", containsProfanity = false, canSend = true, onTextChange = {}, onSend = {})
}

@Preview(showBackground = true)
@Composable
private fun ChatInputBarWithTextPreview() {
    ChatInputBar(text = "Hello, world!", containsProfanity = false, canSend = true, onTextChange = {}, onSend = {})
}

@Preview(showBackground = true)
@Composable
private fun ChatInputBarProfanityErrorPreview() {
    ChatInputBar(text = "badword", containsProfanity = true, canSend = true, onTextChange = {}, onSend = {})
}
