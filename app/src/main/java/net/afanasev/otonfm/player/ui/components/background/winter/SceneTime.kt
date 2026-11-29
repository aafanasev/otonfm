package net.afanasev.otonfm.player.ui.components.background.winter

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlin.math.PI
import kotlin.math.floor
import kotlin.random.Random

internal const val TWO_PI = (2 * PI).toFloat()

private const val NANOS_PER_SECOND = 1_000_000_000f

/**
 * Seconds since the scene drew its first frame, updated on every frame.
 *
 * Read it only while drawing, never during composition: a read in a draw block redraws the
 * frame without recomposing. Frames stop while the screen isn't visible.
 */
@Composable
internal fun rememberSceneTime(): FloatState {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { now -> time.floatValue = (now - start) / NANOS_PER_SECOND }
        }
    }
    return time
}

/**
 * A point of a particle field. Every value is random in `0..1`; each layer maps them to its
 * own positions, sizes, speeds and phases.
 */
internal class Particle(
    val x: Float,
    val y: Float,
    val size: Float,
    val speed: Float,
    val phase: Float,
)

/** The same [seed] always gives the same field, so a scene looks the same each time. */
internal fun randomParticles(count: Int, seed: Int): List<Particle> {
    val random = Random(seed)
    return List(count) {
        Particle(
            x = random.nextFloat(),
            y = random.nextFloat(),
            size = random.nextFloat(),
            speed = random.nextFloat(),
            phase = random.nextFloat(),
        )
    }
}

/**
 * The fractional part of [value]. A position that grows with time and goes through this wraps
 * around the screen, so particle positions are a function of time alone, with no state to update.
 */
internal fun wrap(value: Float): Float = value - floor(value)
