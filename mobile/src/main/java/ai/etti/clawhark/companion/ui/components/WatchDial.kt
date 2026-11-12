package ai.etti.clawhark.companion.ui.components

import ai.etti.clawhark.companion.ui.theme.Ink
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

enum class DialMode {
    /** Microphone is live: a red sweep travels the bezel. */
    Live,
    /** Connected but not capturing. */
    Idle,
    /** No watch, or out of range: dashed, quiet bezel. */
    Absent
}

/**
 * The watch, drawn as a dial: minute ticks, a bezel, and a slow red sweep while the
 * microphone is live. The phone's one signature element, echoing the device it sets up.
 */
@Composable
fun WatchDial(
    mode: DialMode,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "dial")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "sweep"
    )
    val glow by transition.animateFloat(
        initialValue = 0.10f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "glow"
    )

    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f
            val bezel = radius - 2.dp.toPx()
            val tickOuter = radius - 16.dp.toPx()

            if (mode == DialMode.Live) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to Ink.Red.copy(alpha = glow),
                        0.7f to Ink.Red.copy(alpha = glow * 0.25f),
                        1f to Color.Transparent,
                        center = center,
                        radius = tickOuter
                    ),
                    radius = tickOuter,
                    center = center
                )
            }

            // Bezel
            drawCircle(
                color = if (mode == DialMode.Absent) Ink.Hairline else Ink.HairlineStrong,
                radius = bezel,
                center = center,
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = if (mode == DialMode.Absent) {
                        PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 7.dp.toPx()))
                    } else {
                        null
                    }
                )
            )

            // Minute ticks
            for (i in 0 until 60) {
                val major = i % 5 == 0
                val angle = Math.toRadians(i * 6.0 - 90.0)
                val length = if (major) 9.dp.toPx() else 4.dp.toPx()
                val dir = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                drawLine(
                    color = when {
                        mode == DialMode.Absent -> Ink.Hairline
                        major -> Ink.TextMuted
                        else -> Ink.HairlineStrong
                    },
                    start = center + dir * (tickOuter - length),
                    end = center + dir * tickOuter,
                    strokeWidth = (if (major) 1.5f else 1f).dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            if (mode == DialMode.Live) {
                val stroke = 3.dp.toPx()
                rotate(sweep - 90f, center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.30f to Ink.Red,
                            0.3001f to Color.Transparent,
                            1f to Color.Transparent,
                            center = center
                        ),
                        startAngle = 0f,
                        sweepAngle = 108f,
                        useCenter = false,
                        topLeft = Offset(center.x - bezel, center.y - bezel),
                        size = Size(bezel * 2, bezel * 2),
                        style = Stroke(width = stroke)
                    )
                    val head = Math.toRadians(108.0)
                    val headAt = center + Offset(cos(head).toFloat(), sin(head).toFloat()) * bezel
                    drawCircle(Ink.Red.copy(alpha = 0.3f), radius = 8.dp.toPx(), center = headAt)
                    drawCircle(Ink.RedBright, radius = 3.5.dp.toPx(), center = headAt)
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = content
        )
    }
}
