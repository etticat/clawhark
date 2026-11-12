package ai.etti.clawhark.companion.ui.components

import ai.etti.clawhark.companion.ui.theme.Ink
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddToDrive
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Watch -> your Drive -> your agent. The whole architecture; nothing else exists. */
@Composable
fun FlowDiagram(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "flow")
    val travel by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "travel"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Your watch sends to your Google Drive. Your agent reads from your Drive." },
        verticalAlignment = Alignment.Top
    ) {
        FlowNode(Icons.Outlined.Watch, "Your watch")
        FlowLink(travel)
        FlowNode(Icons.Outlined.AddToDrive, "Your Drive")
        FlowLink((travel + 0.5f) % 1f)
        FlowNode(Icons.Outlined.Terminal, "Your agent")
    }
}

@Composable
private fun FlowNode(icon: ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(56.dp).background(Ink.SurfaceRaised, CircleShape).border(1.dp, Ink.HairlineStrong, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Ink.Text, modifier = Modifier.size(24.dp))
        }
        Eyebrow(label, color = Ink.TextDim)
    }
}

@Composable
private fun RowScope.FlowLink(progress: Float) {
    Canvas(Modifier.weight(1f).height(56.dp)) {
        val y = size.height / 2f
        val inset = 8.dp.toPx()
        drawLine(
            color = Ink.HairlineStrong,
            start = Offset(inset, y),
            end = Offset(size.width - inset, y),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx()))
        )
        val x = inset + (size.width - 2 * inset) * progress
        // Fade in and out at the ends so the packet never pops.
        val alpha = (1f - kotlin.math.abs(progress - 0.5f) * 2f).coerceIn(0f, 1f)
        drawCircle(Ink.Red.copy(alpha = 0.25f * alpha), radius = 7.dp.toPx(), center = Offset(x, y))
        drawCircle(Ink.RedBright.copy(alpha = alpha), radius = 3.dp.toPx(), center = Offset(x, y))
    }
}
