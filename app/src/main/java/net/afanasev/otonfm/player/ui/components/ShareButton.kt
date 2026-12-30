package net.afanasev.otonfm.player.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import net.afanasev.otonfm.R

@Composable
fun ShareButton(
    onClick: () -> Unit,
    isDarkMode: Boolean,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = Icons.Filled.Share,
            contentDescription = stringResource(R.string.player_share),
            tint = if (isDarkMode) Color.White else Color.Black,
        )
    }
}

/** Opens the system share dialog with [title] and a link to the station. */
fun shareTrack(context: Context, title: TrackTitle) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, title.toShareText(stationName = context.getString(R.string.app_name)))
    context.startActivity(Intent.createChooser(intent, null))
}

/** The track, or the station's name before a track is known, with the link on its own line. */
internal fun TrackTitle.toShareText(stationName: String): String {
    val track = when {
        song.isEmpty() -> stationName
        artist.isEmpty() -> song
        else -> "$artist - $song"
    }
    return "$track\nhttps://oton.fm"
}
