package com.hypermusic.core.designsystem.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.theme.RadiusSm

@Composable
internal fun Modifier.chipLoadingBorder(color: Color): Modifier {
    val transition = rememberInfiniteTransition(label = "Chip loading")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1400, easing = LinearEasing)),
        label = "Chip outline sweep"
    )
    return drawWithCache {
        val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
        val inset = stroke.width
        val radius = (RadiusSm.toPx() - inset).coerceAtLeast(0f)
        val outline = Path().apply {
            addRoundRect(RoundRect(Rect(inset, inset, size.width - inset, size.height - inset), CornerRadius(radius)))
        }
        val measure = PathMeasure().apply { setPath(outline, forceClosed = true) }
        val segment = Path()
        onDrawWithContent {
            drawContent()
            segment.reset()
            val end = phase.value
            val from = (end - 0.35f).coerceIn(0f, 1f) * measure.length
            val to = end.coerceAtMost(1f) * measure.length
            if (measure.getSegment(from, to, segment, startWithMoveTo = true)) {
                drawPath(segment, color, style = stroke)
            }
        }
    }
}
