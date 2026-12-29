package net.afanasev.otonfm.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

@Composable
fun PortraitContent(
    title: TrackTitle,
    nextTrackTitle: String,
    buttonState: PlayerButtonState,
    artworkUri: String?,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
    logo: @Composable () -> Unit = {},
    nextTrackPrefix: String = "Next",
) {
    Column(
        // Keeps the play button off the chat button when the player fills the height. Equal at both
        // ends, so it doesn't move a player that has room to spare.
        modifier = modifier.padding(vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        logo()
        Spacer(modifier = Modifier.height(24.dp))
        // Measured last, so on a screen too short for everything the artwork shrinks, not the play
        // button below it. wrapContentWidth lets it be narrower than 90% and stay centered.
        Artwork(
            artworkUri = artworkUri,
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth(0.9f)
                .wrapContentWidth(),
        )
        Spacer(modifier = Modifier.height(24.dp))
        Title(
            title = title,
            modifier = Modifier.fillMaxWidth(0.9f),
        )
        Spacer(modifier = Modifier.height(12.dp))
        NextTrack(
            text = nextTrackTitle,
            modifier = Modifier.fillMaxWidth(0.9f),
            prefix = nextTrackPrefix,
        )
        Spacer(modifier = Modifier.height(32.dp))
        PlayButton(
            buttonState = buttonState,
            onClick = onPlayClick,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun PortraitContentPreview() {
    PortraitContent(
        title = TrackTitle(song = "Teardrop", artist = "Massive Attack"),
        nextTrackTitle = "Portishead - Glory Box",
        buttonState = PlayerButtonState.PLAYING,
        artworkUri = null,
        onPlayClick = {},
    )
}

@Preview(showBackground = true)
@Composable
private fun PortraitContentPreviewLoading() {
    PortraitContent(
        title = TrackTitle(song = ""),
        nextTrackTitle = "",
        buttonState = PlayerButtonState.LOADING,
        artworkUri = null,
        onPlayClick = {},
    )
}
