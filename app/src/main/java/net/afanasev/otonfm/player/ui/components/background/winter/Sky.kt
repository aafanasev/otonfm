package net.afanasev.otonfm.player.ui.components.background.winter

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import net.afanasev.otonfm.common.ui.style.MorningSun
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Twinkling stars in the top [maxY] fraction of the screen, denser towards the top.
 * [brightness] scales them all, so a scene can keep its stars faint.
 */
@Composable
internal fun Stars(
    count: Int,
    seed: Int,
    maxY: Float,
    brightness: Float,
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    val stars = remember(count, seed) { randomParticles(count, seed) }
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val t = time()
                for (star in stars) {
                    val center = Offset(
                        x = star.x * size.width,
                        y = star.y.pow(1.5f) * maxY * size.height,
                    )
                    val radius = (0.5f + 1.1f * star.size).dp.toPx()
                    val twinkle = 0.65f + 0.35f * sin(t * (0.6f + 1.6f * star.speed) + star.phase * TWO_PI)
                    val alpha = brightness * (0.35f + 0.65f * star.size) * twinkle
                    if (star.size > 0.85f) {
                        drawCircle(Color.White.copy(alpha = alpha * 0.18f), radius * 3, center)
                    }
                    drawCircle(Color.White.copy(alpha = alpha), radius, center)
                }
            },
    )
}

/** Seconds between shooting stars. */
private const val SHOOTING_STAR_PERIOD = 9f

/** Seconds a shooting star is visible. */
private const val SHOOTING_STAR_DURATION = 1.1f

/** A shooting star every [SHOOTING_STAR_PERIOD] seconds, each in a new place and direction. */
@Composable
internal fun ShootingStars(
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                // Offset by half a period so the first one doesn't fire during the crossfade.
                val t = time() + SHOOTING_STAR_PERIOD / 2
                val cycle = floor(t / SHOOTING_STAR_PERIOD)
                val progress = (t - cycle * SHOOTING_STAR_PERIOD) / SHOOTING_STAR_DURATION
                if (progress >= 1f) return@drawBehind

                val random = Random(cycle.toInt())
                val start = Offset(
                    x = size.width * (0.15f + 0.7f * random.nextFloat()),
                    y = size.height * (0.05f + 0.3f * random.nextFloat()),
                )
                val angle = (20f + 20f * random.nextFloat()) * PI.toFloat() / 180f
                val side = if (random.nextBoolean()) 1f else -1f
                val direction = Offset(cos(angle) * side, sin(angle))
                val head = start + direction * (260.dp.toPx() * progress)
                val tail = head - direction * (90.dp.toPx() * min(1f, progress * 3))
                val alpha = sin(PI.toFloat() * progress)

                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, Color.White.copy(alpha = alpha)),
                        start = tail,
                        end = head,
                    ),
                    start = tail,
                    end = head,
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(Color.White.copy(alpha = alpha), 1.5.dp.toPx(), head)
            },
    )
}

/**
 * One curtain of the aurora. Positions and sizes are fractions of the screen height.
 * The lower edge is the brightest and the light fades upwards, as in a real aurora.
 */
internal class AuroraRibbon(
    val color: Color,
    val baseY: Float,
    val amplitude: Float,
    val height: Float,
    /** How many waves fit across the screen. */
    val waves: Float,
    val speed: Float,
    val phase: Float,
    val alpha: Float,
)

private const val RIBBON_STEPS = 48

/** Aurora curtains drifting and waving across the sky, with faint vertical rays. */
@Composable
internal fun Aurora(
    ribbons: List<AuroraRibbon>,
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                // The gradients depend only on the ribbons and the height, so they're built once
                // per size; only the clock is read on every frame.
                val brushes = ribbons.map { ribbonBrush(it, size.height) }
                val path = Path()
                onDrawBehind {
                    val t = time()
                    ribbons.forEachIndexed { i, ribbon -> drawRibbon(ribbon, brushes[i], path, t) }
                }
            },
    )
}

/** Transparent at the top of the curtain's reach, brightest at its lowest point. */
private fun ribbonBrush(ribbon: AuroraRibbon, height: Float): Brush = Brush.verticalGradient(
    0f to Color.Transparent,
    0.7f to ribbon.color.copy(alpha = ribbon.alpha * 0.45f),
    1f to ribbon.color.copy(alpha = ribbon.alpha),
    startY = (ribbon.baseY - ribbon.amplitude - ribbon.height) * height,
    endY = (ribbon.baseY + ribbon.amplitude) * height,
)

private fun DrawScope.drawRibbon(ribbon: AuroraRibbon, brush: Brush, path: Path, t: Float) {
    val width = size.width
    val height = size.height
    val pulse = 0.7f + 0.3f * sin(t * 0.5f + ribbon.phase)

    path.reset()
    for (i in 0..RIBBON_STEPS) {
        val f = i / RIBBON_STEPS.toFloat()
        val y = ribbonBottom(ribbon, f, t) * height
        if (i == 0) path.moveTo(0f, y) else path.lineTo(f * width, y)
    }
    for (i in RIBBON_STEPS downTo 0) {
        val f = i / RIBBON_STEPS.toFloat()
        path.lineTo(f * width, (ribbonBottom(ribbon, f, t) - ribbonHeight(ribbon, f, t)) * height)
    }
    path.close()

    drawPath(path, brush, alpha = pulse, blendMode = BlendMode.Plus)

    val spacing = 5.dp.toPx()
    val rayWidth = 2.dp.toPx()
    var x = 0f
    while (x <= width) {
        val f = x / width
        val bottom = ribbonBottom(ribbon, f, t) * height
        val top = bottom - ribbonHeight(ribbon, f, t) * height * 1.15f
        val ray = (0.5f + 0.5f * sin(f * 53f + t * 0.9f + ribbon.phase * 3)).pow(3)
        drawLine(
            brush = brush,
            start = Offset(x, top),
            end = Offset(x, bottom),
            strokeWidth = rayWidth,
            alpha = ray * pulse * 0.6f,
            blendMode = BlendMode.Plus,
        )
        x += spacing
    }
}

/** The lower edge of [ribbon] at [f] across the screen, as a fraction of the height. */
private fun ribbonBottom(ribbon: AuroraRibbon, f: Float, t: Float): Float {
    val wave = f * ribbon.waves * TWO_PI
    return ribbon.baseY + ribbon.amplitude * (
        0.7f * sin(wave + t * ribbon.speed + ribbon.phase) +
            0.3f * sin(wave * 2.3f - t * ribbon.speed * 0.6f + ribbon.phase * 2)
        )
}

/** The height of [ribbon] above its lower edge at [f], as a fraction of the screen height. */
private fun ribbonHeight(ribbon: AuroraRibbon, f: Float, t: Float): Float =
    ribbon.height * (0.55f + 0.45f * sin(f * ribbon.waves * 1.7f * TWO_PI + t * ribbon.speed * 0.8f + ribbon.phase * 3))

/** A low winter sun in the upper right, with a wide, slowly breathing glow. */
@Composable
internal fun SunGlow(
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val center = Offset(size.width * 0.76f, size.height * 0.2f)
                val radius = size.width * 0.75f
                val glow = Brush.radialGradient(
                    0f to MorningSun.copy(alpha = 0.85f),
                    0.15f to MorningSun.copy(alpha = 0.45f),
                    1f to Color.Transparent,
                    center = center,
                    radius = radius,
                )
                val core = 22.dp.toPx()
                onDrawBehind {
                    val pulse = 0.9f + 0.1f * sin(time() * 0.6f)
                    drawCircle(glow, radius, center, alpha = pulse)
                    drawCircle(MorningSun, core, center, alpha = 0.95f)
                    drawCircle(Color.White, core * 0.7f, center)
                }
            },
    )
}
