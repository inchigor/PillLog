package com.pilllog.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun ConfirmationMark(elapsed: Animatable<Float, AnimationVector1D>?, modifier: Modifier) {
    val fill = Color(0xFF287456)
    val outline = successInk()
    val rays = listOf(outline, MaterialTheme.colorScheme.tertiary, warningInk(), MaterialTheme.colorScheme.primary)
    Canvas(modifier) {
        val time = elapsed?.value ?: Float.POSITIVE_INFINITY
        val ripple = phase(time, 0, 340)
        val filling = FastOutSlowInEasing.transform(phase(time, 65, 250))
        val check = LinearOutSlowInEasing.transform(phase(time, 145, 250))
        val spring = phase(time, 295, 425)
        val radius = 11.dp.toPx() * (1f + .17f * sin(spring * 2f * PI).toFloat() * (1f - spring))
        if (ripple < 1f) {
            val wave = LinearOutSlowInEasing.transform(ripple)
            drawCircle(outline.copy(alpha = .19f * (1f - wave)), radius * (.88f + wave * 1.08f))
        }
        if (filling < 1f) drawCircle(outline.copy(alpha = (1f - filling) * .78f),
            radius, style = Stroke(1.4.dp.toPx()))
        if (filling > 0f) drawCircle(fill, radius * filling)
        if (check > 0f) {
            val start = center + Offset(-radius * .43f, -radius * .02f)
            val corner = center + Offset(-radius * .13f, radius * .29f)
            val end = center + Offset(radius * .46f, -radius * .31f)
            val thickness = 1.8.dp.toPx()
            val turn = .34f
            drawLine(Color.White, start, lerp(start, corner, (check / turn).coerceAtMost(1f)), thickness, StrokeCap.Round)
            if (check > turn) drawLine(Color.White, corner, lerp(corner, end, (check - turn) / (1f - turn)),
                thickness, StrokeCap.Round)
        }
        val burst = phase(time, 330, 760)
        if (burst > 0f && burst < 1f) {
            val travel = LinearOutSlowInEasing.transform(burst)
            val opacity = (burst * 8f).coerceAtMost(1f) * (1f - phase(time, 570, 520))
            repeat(10) { index ->
                val angle = 2.0 * PI * index / 10 - PI / 2
                val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                val reach = (12f + travel * (6f + index % 3)).dp.toPx()
                val length = ((2.6f + index % 2) * (1f - burst * .55f)).dp.toPx()
                drawLine(rays[index % rays.size].copy(alpha = opacity), center + direction * reach,
                    center + direction * (reach + length), 1.65.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

private fun phase(time: Float, start: Int, duration: Int): Float =
    ((time - start) / duration).coerceIn(0f, 1f)
