package net.afanasev.otonfm.player.ui.components.background.winter

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.afanasev.otonfm.common.ui.style.AuroraGreen
import net.afanasev.otonfm.common.ui.style.AuroraMint
import net.afanasev.otonfm.common.ui.style.AuroraSky
import net.afanasev.otonfm.common.ui.style.AuroraViolet
import net.afanasev.otonfm.common.ui.style.BlizzardSky
import net.afanasev.otonfm.common.ui.style.DiamondDustSky
import net.afanasev.otonfm.common.ui.style.FrostyMorningSky
import net.afanasev.otonfm.common.ui.style.LenaTwilightSky
import net.afanasev.otonfm.common.ui.style.PolarNightSky
import net.afanasev.otonfm.common.ui.style.SnowfallSky
import kotlin.random.Random

private const val SCENE_DURATION_MS = 20_000L
private const val CROSSFADE_MS = 3_000

/** Winter backgrounds, each a sky gradient with its own animation. */
internal enum class WinterScene(val sky: List<Color>) {
    /** Снегопад в тайге */
    Snowfall(SnowfallSky),

    /** Метель */
    Blizzard(BlizzardSky),

    /** Полярная ночь */
    PolarNight(PolarNightSky),

    /** Северное сияние */
    Aurora(AuroraSky),

    /** Алмазная пыль */
    DiamondDust(DiamondDustSky),

    /** Сумерки над Леной */
    LenaTwilight(LenaTwilightSky),

    /** Морозное утро */
    FrostyMorning(FrostyMorningSky),
}

/**
 * Shows the winter scenes in place of the gradients. Like the gradients, it starts from a
 * random scene and moves to the next one every 20 seconds.
 */
@Composable
fun WinterPlaceholder(modifier: Modifier = Modifier) {
    val scenes = WinterScene.entries
    var current by remember { mutableIntStateOf(Random.nextInt(scenes.size)) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(SCENE_DURATION_MS)
            current = (current + 1) % scenes.size
        }
    }

    Crossfade(
        targetState = scenes[current],
        modifier = modifier,
        animationSpec = tween(CROSSFADE_MS),
        label = "WinterScene",
    ) { scene ->
        val time = rememberSceneTime()
        WinterSceneContent(scene, time = { time.floatValue }, modifier = Modifier.fillMaxSize())
    }
}

/** Draws [scene] at [time] seconds into its animation. Previews pass a fixed time. */
@Composable
internal fun WinterSceneContent(
    scene: WinterScene,
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.background(Brush.verticalGradient(scene.sky))) {
        when (scene) {
            WinterScene.Snowfall -> Snowfall(TaigaSnow, time)
            WinterScene.Blizzard -> Blizzard(time)
            WinterScene.PolarNight -> {
                Stars(count = 160, seed = 30, maxY = 0.9f, brightness = 1f, time = time)
                ShootingStars(time)
            }
            WinterScene.Aurora -> {
                Stars(count = 70, seed = 40, maxY = 0.8f, brightness = 0.6f, time = time)
                Aurora(AuroraRibbons, time)
            }
            WinterScene.DiamondDust -> DiamondDust(time)
            WinterScene.LenaTwilight -> {
                Stars(count = 40, seed = 60, maxY = 0.35f, brightness = 0.7f, time = time)
                Treeline()
                Snowfall(TwilightSnow, time)
            }
            WinterScene.FrostyMorning -> {
                SunGlow(time)
                Snowfall(MorningSnow, time)
                // The only light scene: darken the bottom, where the white text sits.
                Box(modifier = Modifier.matchParentSize().background(MorningScrim))
            }
        }
    }
}

private val TaigaSnow = listOf(
    SnowLayer(count = 70, minRadius = 0.8.dp, maxRadius = 1.4.dp, fallSpeed = 0.035f, sway = 6.dp, alpha = 0.45f, seed = 1),
    SnowLayer(count = 45, minRadius = 1.6.dp, maxRadius = 2.6.dp, fallSpeed = 0.06f, sway = 10.dp, alpha = 0.65f, seed = 2),
    SnowLayer(count = 16, minRadius = 3.dp, maxRadius = 4.5.dp, fallSpeed = 0.1f, sway = 16.dp, alpha = 0.8f, seed = 3, soft = true),
)

private val TwilightSnow = listOf(
    SnowLayer(count = 30, minRadius = 0.8.dp, maxRadius = 1.6.dp, fallSpeed = 0.03f, sway = 6.dp, alpha = 0.5f, seed = 4),
    SnowLayer(count = 10, minRadius = 2.dp, maxRadius = 3.dp, fallSpeed = 0.06f, sway = 10.dp, alpha = 0.7f, seed = 5),
)

private val MorningSnow = listOf(
    SnowLayer(count = 40, minRadius = 1.dp, maxRadius = 2.dp, fallSpeed = 0.03f, sway = 8.dp, alpha = 0.7f, seed = 6),
    SnowLayer(count = 12, minRadius = 2.5.dp, maxRadius = 3.5.dp, fallSpeed = 0.06f, sway = 14.dp, alpha = 0.85f, seed = 7, soft = true),
)

/** Violet on top, as in a real aurora, then two green curtains below it. */
private val AuroraRibbons = listOf(
    AuroraRibbon(AuroraViolet, baseY = 0.22f, amplitude = 0.03f, height = 0.12f, waves = 0.7f, speed = 0.28f, phase = 4f, alpha = 0.35f),
    AuroraRibbon(AuroraGreen, baseY = 0.3f, amplitude = 0.035f, height = 0.2f, waves = 0.9f, speed = 0.35f, phase = 0f, alpha = 0.55f),
    AuroraRibbon(AuroraMint, baseY = 0.38f, amplitude = 0.025f, height = 0.12f, waves = 1.4f, speed = 0.5f, phase = 2f, alpha = 0.35f),
)

private val MorningScrim = Brush.verticalGradient(
    0.5f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.35f),
)
