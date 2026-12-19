package net.afanasev.otonfm.common.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.afanasev.otonfm.R

/**
 * The stored flag of the Sakha Republic (Yakutia). It has no emoji, so it shows a drawable
 * ([YakutiaFlag]); every other flag is an emoji.
 */
const val YAKUTIA_FLAG = "yakutia"

/** Describes [YakutiaFlag] to screen readers, and stands in for it where text is copied. */
const val YAKUTIA_FLAG_DESCRIPTION = "Yakutia"

@Composable
fun YakutiaFlag(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.flag_yakutia),
        contentDescription = YAKUTIA_FLAG_DESCRIPTION,
        modifier = modifier,
    )
}

@Composable
fun FlagIcon(flag: String, size: Dp) {
    if (flag == YAKUTIA_FLAG) {
        YakutiaFlag(modifier = Modifier.size(size))
    } else {
        Text(text = flag, fontSize = (size / 1.dp * 0.75f).sp)
    }
}
