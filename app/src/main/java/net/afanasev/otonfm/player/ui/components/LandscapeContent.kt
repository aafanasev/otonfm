package net.afanasev.otonfm.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

@Composable
fun LandscapeContent(
    title: TrackTitle,
    nextTrackTitle: String,
    buttonState: PlayerButtonState,
    artworkUri: String?,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
    logo: @Composable () -> Unit = {},
    nextTrackPrefix: String = "Next",
    footer: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Artwork(
                    artworkUri = artworkUri,
                    modifier = Modifier.fillMaxHeight(0.8f),
                )
            }
            footer()
        }
        Column(
            // Keeps the play button off the bottom edge when the column fills the height.
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Measured last, so on a screen too short for everything the logo shrinks, not the play
            // button.
            Box(
                modifier = Modifier.weight(1f, fill = false),
                contentAlignment = Alignment.Center,
            ) {
                logo()
            }
            Spacer(modifier = Modifier.height(18.dp))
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
            Spacer(modifier = Modifier.height(24.dp))
            PlayButton(
                buttonState = buttonState,
                onClick = onPlayClick,
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 720, heightDp = 360)
@Composable
private fun LandscapeContentPreview() {
    LandscapeContent(
        title = TrackTitle(song = "Teardrop", artist = "Massive Attack"),
        nextTrackTitle = "Portishead - Glory Box",
        buttonState = PlayerButtonState.PLAYING,
        artworkUri = null,
        onPlayClick = {},
    )
}

@Preview(showBackground = true, widthDp = 720, heightDp = 360)
@Composable
private fun LandscapeContentPreviewLoading() {
    LandscapeContent(
        title = TrackTitle(song = ""),
        nextTrackTitle = "",
        buttonState = PlayerButtonState.LOADING,
        artworkUri = null,
        onPlayClick = {},
    )
}
