package net.afanasev.otonfm.player.ui.components.background.winter

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.afanasev.otonfm.common.ui.style.IceGlint
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** One depth of snowfall. Far layers have small, slow, dim flakes; near ones big and bright. */
internal class SnowLayer(
    val count: Int,
    val minRadius: Dp,
    val maxRadius: Dp,
    /** Screen heights per second. */
    val fallSpeed: Float,
    /** How far a flake swings from side to side. */
    val sway: Dp,
    val alpha: Float,
    val seed: Int,
    /** Draws a faint halo around each flake, for near layers. */
    val soft: Boolean = false,
)

/** Gentle snowfall made of [layers], drawn back to front. */
@Composable
internal fun Snowfall(
    layers: List<SnowLayer>,
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    val fields = remember(layers) { layers.map { randomParticles(it.count, it.seed) } }
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val t = time()
                layers.forEachIndexed { index, layer -> drawSnowLayer(layer, fields[index], t) }
            },
    )
}

private fun DrawScope.drawSnowLayer(layer: SnowLayer, flakes: List<Particle>, t: Float) {
    val sway = layer.sway.toPx()
    val margin = layer.maxRadius.toPx() * 2 + sway
    for (flake in flakes) {
        val radius = (layer.minRadius + (layer.maxRadius - layer.minRadius) * flake.size).toPx()
        val fall = layer.fallSpeed * (0.75f + 0.5f * flake.speed)
        val y = wrap(flake.y + fall * t) * (size.height + 2 * margin) - margin
        val swing = sin(t * (0.4f + 0.6f * flake.speed) + flake.phase * TWO_PI) * sway
        val center = Offset(flake.x * size.width + swing, y)
        if (layer.soft) {
            drawCircle(Color.White.copy(alpha = layer.alpha * 0.2f), radius * 2.2f, center)
        }
        drawCircle(Color.White.copy(alpha = layer.alpha), radius, center)
    }
}

private const val BLIZZARD_FLAKES = 170

/** Screen heights per second, before each flake's own speed. */
private const val BLIZZARD_FALL = 0.35f

/** Wind in screen widths per second: a steady base plus two gusts of different periods. */
private const val WIND_BASE = 0.3f
private const val GUST_A = 0.18f
private const val GUST_A_RATE = 0.45f
private const val GUST_B = 0.07f
private const val GUST_B_RATE = 1.3f

/** Wind speed at [t], in screen widths per second. */
private fun blizzardWind(t: Float): Float =
    WIND_BASE + GUST_A * sin(GUST_A_RATE * t) + GUST_B * sin(GUST_B_RATE * t)

/** How far the wind has carried a flake by [t]: the integral of [blizzardWind]. */
private fun blizzardDrift(t: Float): Float =
    WIND_BASE * t -
        GUST_A / GUST_A_RATE * cos(GUST_A_RATE * t) -
        GUST_B / GUST_B_RATE * cos(GUST_B_RATE * t)

/** Dense, slanted snow as short streaks, with gusts that bend it and lighten the air. */
@Composable
internal fun Blizzard(
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    val flakes = remember { randomParticles(BLIZZARD_FLAKES, seed = 20) }
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val t = time()
                val wind = blizzardWind(t)
                val drift = blizzardDrift(t)
                val gust = (wind - (WIND_BASE - GUST_A - GUST_B)) / (2 * (GUST_A + GUST_B))
                drawRect(Color.White.copy(alpha = 0.03f + 0.06f * gust))

                val margin = 24.dp.toPx()
                val width = size.width + 2 * margin
                val height = size.height + 2 * margin
                for (flake in flakes) {
                    val speed = 0.6f + 0.8f * flake.speed
                    val fall = BLIZZARD_FALL * speed
                    val head = Offset(
                        x = wrap(flake.x + drift * speed) * width - margin,
                        y = wrap(flake.y + fall * t) * height - margin,
                    )
                    val velocityX = wind * speed * width
                    val velocityY = fall * height
                    val length = (3 + 10 * flake.size * speed).dp.toPx()
                    val norm = hypot(velocityX, velocityY)
                    val tail = head - Offset(velocityX / norm * length, velocityY / norm * length)
                    drawLine(
                        color = Color.White.copy(alpha = 0.35f + 0.45f * flake.size),
                        start = tail,
                        end = head,
                        strokeWidth = (0.8f + 1.6f * flake.size).dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            },
    )
}

private const val DIAMOND_DUST_CRYSTALS = 110

/**
 * Ice crystals hanging in frozen air, each glinting in turn, as at −40 °C. A soft light from
 * above stands in for the low sun the crystals catch.
 */
@Composable
internal fun DiamondDust(
    time: () -> Float,
    modifier: Modifier = Modifier,
) {
    val crystals = remember { randomParticles(DIAMOND_DUST_CRYSTALS, seed = 50) }
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val lightCenter = Offset(size.width * 0.5f, size.height * 0.1f)
                val lightRadius = size.width * 0.9f
                val light = Brush.radialGradient(
                    colors = listOf(IceGlint.copy(alpha = 0.22f), Color.Transparent),
                    center = lightCenter,
                    radius = lightRadius,
                )
                val sway = 8.dp.toPx()
                val stroke = 0.7.dp.toPx()

                onDrawBehind {
                    val t = time()
                    drawCircle(light, lightRadius, lightCenter)
                    for (crystal in crystals) {
                        val fall = 0.004f + 0.01f * crystal.speed
                        val center = Offset(
                            x = crystal.x * size.width +
                                sin(t * 0.3f + crystal.phase * TWO_PI) * sway,
                            y = wrap(crystal.y + fall * t) * size.height,
                        )
                        val wave = sin(t * (0.35f + 0.8f * crystal.speed) + crystal.phase * TWO_PI)
                        val glint = wave.coerceAtLeast(0f).pow(14)
                        val base = 0.18f + 0.3f * crystal.size
                        val radius = (0.5f + crystal.size).dp.toPx()
                        drawCircle(
                            color = IceGlint.copy(alpha = base + (1 - base) * glint),
                            radius = radius,
                            center = center,
                        )
                        if (glint > 0.05f) {
                            val arm = (2 + 7 * crystal.size).dp.toPx() * glint
                            val diagonal = arm * 0.45f
                            val color = IceGlint.copy(alpha = glint)
                            drawLine(color, center - Offset(arm, 0f), center + Offset(arm, 0f), stroke)
                            drawLine(color, center - Offset(0f, arm), center + Offset(0f, arm), stroke)
                            drawLine(
                                color,
                                center - Offset(diagonal, diagonal),
                                center + Offset(diagonal, diagonal),
                                stroke,
                            )
                            drawLine(
                                color,
                                center - Offset(diagonal, -diagonal),
                                center + Offset(diagonal, -diagonal),
                                stroke,
                            )
                        }
                    }
                }
            },
    )
}
