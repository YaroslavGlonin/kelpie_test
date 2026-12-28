package ru.moneyaudit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Иконки рисуются кодом: никаких бинарных ресурсов, один набор токенов на обе цели.
 * Outline-стиль референса: тонкий штрих, скруглённые концы, геометрия в вьюпорте 24x24.
 * Only stable common DrawScope primitives — никаких ImageVector/path-парсеров.
 */
data class AppIcon(
    val name: String,
    val segments: List<List<Offset>>,
    val circles: List<Pair<Offset, Float>>,
)

@Composable
fun AppIconView(icon: AppIcon, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val strokeWidth = 1.6f * scale
        icon.circles.forEach { (center, radius) ->
            drawCircle(
                color = tint,
                radius = radius * scale,
                center = Offset(center.x * scale, center.y * scale),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        icon.segments.forEach { segment ->
            for (index in 0 until segment.lastIndex) {
                drawLine(
                    color = tint,
                    start = Offset(segment[index].x * scale, segment[index].y * scale),
                    end = Offset(segment[index + 1].x * scale, segment[index + 1].y * scale),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private fun path(vararg points: Pair<Float, Float>): List<Offset> =
    points.map { (x, y) -> Offset(x, y) }

private fun ringOf(vararg points: Pair<Float, Float>): List<Offset> {
    val ring = path(*points)
    return ring + ring.first()
}

private fun arc(centerX: Float, centerY: Float, radius: Float, fromDeg: Float, toDeg: Float, steps: Int): List<Offset> =
    (0..steps).map { step ->
        val angle = (PI / 180.0) * (fromDeg + (toDeg - fromDeg) * step / steps)
        Offset(
            (centerX + radius * cos(angle)).toFloat(),
            (centerY + radius * sin(angle)).toFloat(),
        )
    }

object AppIcons {
    val Media: AppIcon = AppIcon(
        name = "media",
        segments = listOf(ringOf(9f to 7f, 17f to 12f, 9f to 17f)),
        circles = emptyList(),
    )

    val Cloud: AppIcon = AppIcon(
        name = "cloud",
        segments = listOf(
            path(7f to 15f, 7f to 13f) +
                arc(centerX = 12f, centerY = 13f, radius = 5f, fromDeg = 180f, toDeg = 360f, steps = 14) +
                path(17f to 13f, 17f to 15f, 7f to 15f),
        ),
        circles = emptyList(),
    )

    val Delivery: AppIcon = AppIcon(
        name = "delivery",
        segments = listOf(ringOf(5f to 8f, 19f to 8f, 17f to 15f, 7f to 15f)),
        circles = emptyList(),
    )

    val Transport: AppIcon = AppIcon(
        name = "transport",
        segments = listOf(
            path(6f to 15f, 18f to 15f),
            path(8f to 15f, 8f to 10f, 16f to 10f, 16f to 15f),
            path(9f to 18f, 11f to 18f),
            path(13f to 18f, 15f to 18f),
        ),
        circles = emptyList(),
    )

    val Apps: AppIcon = AppIcon(
        name = "apps",
        segments = listOf(
            ringOf(7f to 7f, 11f to 7f, 11f to 11f, 7f to 11f),
            ringOf(13f to 7f, 17f to 7f, 17f to 11f, 13f to 11f),
            ringOf(7f to 13f, 11f to 13f, 11f to 17f, 7f to 17f),
            ringOf(13f to 13f, 17f to 13f, 17f to 17f, 13f to 17f),
        ),
        circles = emptyList(),
    )

    val Other: AppIcon = AppIcon(
        name = "other",
        segments = listOf(path(6f to 12f, 18f to 12f)),
        circles = emptyList(),
    )

    val Settings: AppIcon = AppIcon(
        name = "settings",
        segments = listOf(
            path(12f to 4f, 12f to 7f),
            path(12f to 17f, 12f to 20f),
            path(4f to 12f, 7f to 12f),
            path(17f to 12f, 20f to 12f),
        ),
        circles = listOf(Offset(12f, 12f) to 3f),
    )

    val Bank: AppIcon = AppIcon(
        name = "bank",
        segments = listOf(
            ringOf(12f to 4f, 20f to 10f, 4f to 10f),
            path(7f to 10f, 7f to 17f),
            path(11f to 10f, 11f to 17f),
            path(15f to 10f, 15f to 17f),
            path(4f to 19f, 20f to 19f),
        ),
        circles = emptyList(),
    )

    val Check: AppIcon = AppIcon(
        name = "check",
        segments = listOf(path(8f to 12f, 11f to 15f, 16f to 9f)),
        circles = emptyList(),
    )

    val Dismiss: AppIcon = AppIcon(
        name = "dismiss",
        segments = listOf(
            path(8f to 8f, 16f to 16f),
            path(16f to 8f, 8f to 16f),
        ),
        circles = emptyList(),
    )

    val Clock: AppIcon = AppIcon(
        name = "clock",
        segments = listOf(path(12f to 8f, 12f to 12f, 15f to 12f)),
        circles = listOf(Offset(12f, 12f) to 8f),
    )
}
