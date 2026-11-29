package net.afanasev.otonfm.player.ui.components.background.winter

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider

private class WinterSceneProvider : PreviewParameterProvider<WinterScene> {
    override val values = WinterScene.entries.asSequence()
}

/** Every scene frozen 12 seconds in. Run it on a device to see the animation. */
@Preview(widthDp = 360, heightDp = 780)
@Composable
private fun WinterScenePreview(
    @PreviewParameter(WinterSceneProvider::class) scene: WinterScene,
) {
    WinterSceneContent(scene, time = { 12f }, modifier = Modifier.fillMaxSize())
}
