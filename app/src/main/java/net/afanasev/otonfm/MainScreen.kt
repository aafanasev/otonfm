package net.afanasev.otonfm

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.afanasev.otonfm.adminstatus.data.AdminStatusModel
import net.afanasev.otonfm.adminstatus.ui.AdminStatusBar
import net.afanasev.otonfm.adminstatus.ui.AdminStatusViewModel
import net.afanasev.otonfm.chat.ui.components.ChatButton
import net.afanasev.otonfm.common.log.Logger
import net.afanasev.otonfm.menu.MenuButton
import net.afanasev.otonfm.player.ui.PlayerBackground
import net.afanasev.otonfm.player.ui.PlayerContent
import net.afanasev.otonfm.player.ui.PlayerViewModel
import net.afanasev.otonfm.player.ui.components.ShareButton
import net.afanasev.otonfm.player.ui.components.shareTrack

/** The home screen: composes the independent features so they don't need to know each other. */
@Composable
fun MainScreen(
    playerViewModel: PlayerViewModel,
    adminStatusViewModel: AdminStatusViewModel,
    isDarkMode: Boolean,
    useArtworkAsBackground: Boolean,
    onMenuClick: () -> Unit,
    onChatClick: () -> Unit,
) {
    val adminStatus by adminStatusViewModel.adminStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current

    MainScreen(
        adminStatus = adminStatus,
        isDarkMode = isDarkMode,
        onShareClick = {
            Logger.onShareButtonClick()
            shareTrack(context, playerViewModel.title.value)
        },
        onMenuClick = onMenuClick,
        onChatClick = {
            Logger.onChatButtonClick()
            onChatClick()
        },
        background = if (useArtworkAsBackground) {
            { modifier -> PlayerBackground(playerViewModel, modifier) }
        } else {
            null
        },
        player = { modifier, footer ->
            PlayerContent(
                viewModel = playerViewModel,
                isDarkMode = isDarkMode,
                footer = footer,
                modifier = modifier,
            )
        },
    )
}

/**
 * The home screen drawn from plain values and slots, so it can be shown without ViewModels.
 * [background] is null when the theme doesn't draw one. [player] is given the chat button to place,
 * because where it fits depends on the player's layout.
 */
@Composable
fun MainScreen(
    adminStatus: AdminStatusModel?,
    isDarkMode: Boolean,
    onShareClick: () -> Unit,
    onMenuClick: () -> Unit,
    onChatClick: () -> Unit,
    background: (@Composable (Modifier) -> Unit)?,
    player: @Composable (modifier: Modifier, footer: @Composable () -> Unit) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        background?.invoke(Modifier.fillMaxSize())

        Column(modifier = Modifier.fillMaxSize()) {
            TopBar(
                adminStatus = adminStatus,
                isDarkMode = isDarkMode,
                onShareClick = onShareClick,
                onMenuClick = onMenuClick,
            )

            player(Modifier.weight(1f)) {
                ChatButton(
                    onClick = onChatClick,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun TopBar(
    adminStatus: AdminStatusModel?,
    isDarkMode: Boolean,
    onShareClick: () -> Unit,
    onMenuClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShareButton(onClick = onShareClick, isDarkMode = isDarkMode)

        // The pill is as wide as its text, centered; a long message fills the space and scrolls.
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            if (adminStatus != null && adminStatus.isActive) {
                AdminStatusBar(adminStatus = adminStatus)
            }
        }

        MenuButton(
            onNavigate = onMenuClick,
            isDarkMode = isDarkMode,
            modifier = Modifier,
        )
    }
}
