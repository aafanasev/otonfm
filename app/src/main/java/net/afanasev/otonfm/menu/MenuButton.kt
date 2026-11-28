package net.afanasev.otonfm.menu

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

@Composable
fun MenuButton(
    onNavigate: () -> Unit,
    isDarkMode: Boolean,
    modifier: Modifier,
) {
    IconButton(
        onClick = onNavigate,
        modifier = modifier,
    ) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = "Menu",
            tint = if (isDarkMode) Color.White else Color.Black,
        )
    }
}
