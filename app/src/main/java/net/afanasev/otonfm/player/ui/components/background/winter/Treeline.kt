package net.afanasev.otonfm.player.ui.components.background.winter

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import net.afanasev.otonfm.common.ui.style.FarTaiga
import net.afanasev.otonfm.common.ui.style.NearTaiga
import kotlin.random.Random

/**
 * Two rows of larch silhouettes on the riverbank, a lighter far row behind a dark near one.
 * It doesn't move, so the paths are built once per size.
 */
@Composable
internal fun Treeline(modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val far = treelinePath(
                    size = size,
                    groundY = size.height * 0.8f,
                    minHeight = 26.dp.toPx(),
                    maxHeight = 60.dp.toPx(),
                    spacing = 9.dp.toPx(),
                    seed = 11,
                )
                val near = treelinePath(
                    size = size,
                    groundY = size.height * 0.86f,
                    minHeight = 48.dp.toPx(),
                    maxHeight = 120.dp.toPx(),
                    spacing = 15.dp.toPx(),
                    seed = 12,
                )
                val farGround = size.height * 0.8f
                val nearGround = size.height * 0.86f
                onDrawBehind {
                    drawRect(FarTaiga, Offset(0f, farGround), Size(size.width, size.height - farGround))
                    drawPath(far, FarTaiga)
                    drawRect(NearTaiga, Offset(0f, nearGround), Size(size.width, size.height - nearGround))
                    drawPath(near, NearTaiga)
                }
            },
    )
}

private fun treelinePath(
    size: Size,
    groundY: Float,
    minHeight: Float,
    maxHeight: Float,
    spacing: Float,
    seed: Int,
): Path {
    val random = Random(seed)
    val path = Path()
    var x = -spacing * random.nextFloat()
    while (x < size.width + spacing) {
        val height = minHeight + (maxHeight - minHeight) * random.nextFloat()
        // Sunk a pixel into the ground so no seam shows between the tree and the ground.
        addLarch(path, x, groundY + 1, height)
        x += spacing * (0.6f + 0.8f * random.nextFloat())
    }
    return path
}

private const val LARCH_TIERS = 5

/**
 * Adds a narrow larch with tiered branches. Every tree is traced in the same direction, so
 * overlapping trees fill as one shape.
 */
private fun addLarch(path: Path, centerX: Float, groundY: Float, height: Float) {
    val halfWidth = height * 0.16f
    val trunk = height * 0.025f
    val top = groundY - height

    // The right side from the tip down, as offsets from the center line.
    val right = buildList {
        for (i in 1..LARCH_TIERS) {
            val f = i / LARCH_TIERS.toFloat()
            val y = top + height * 0.9f * f
            add(Offset(halfWidth * f, y))
            if (i < LARCH_TIERS) add(Offset(halfWidth * f * 0.45f, y + height * 0.035f))
        }
    }
    val branchesEnd = right.last().y

    path.moveTo(centerX, top)
    right.forEach { path.lineTo(centerX + it.x, it.y) }
    path.lineTo(centerX + trunk, branchesEnd)
    path.lineTo(centerX + trunk, groundY)
    path.lineTo(centerX - trunk, groundY)
    path.lineTo(centerX - trunk, branchesEnd)
    right.asReversed().forEach { path.lineTo(centerX - it.x, it.y) }
    path.close()
}
