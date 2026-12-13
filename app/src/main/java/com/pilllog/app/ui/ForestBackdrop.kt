package com.pilllog.app.ui

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.delay

@Composable
internal fun ForestBackdrop(modifier: Modifier, tall: Boolean, level: Float = .4f) {
    val winter = LocalForest.current.winter
    ForestLandscape(modifier.clipToBounds(), level, tall, winter)
    if (winter) WinterSky(modifier.clipToBounds(), animationsEnabled())
}

/** Static Quiet Forest backdrop: gradient sky, sun that tracks day progress, layered ridges. */
@Composable
private fun ForestLandscape(
    modifier: Modifier, level: Float, tall: Boolean, winter: Boolean,
) {
    val forest = LocalForest.current
    val dark = forest.dark
    fun tone(day: Long, night: Long) = forest.tone(day, night)
    val skyTop = if (winter) tone(0xFFCDE6F7, 0xFF10273E) else tone(0xFFD5EBE4, 0xFF102A31)
    val horizon = if (winter) tone(0xFFDCEFF2, 0xFF324E6E) else tone(0xFFFFE4BA, 0xFF48647A)
    val skyBase = tone(0xFFF2BE8E, 0xFF765F72)
    val sunlight = tone(0xFFFFF9DA, 0xFFFFEBCC)
    val farRidge = if (winter) tone(0xFFF9FFFF, 0xFF859FB8) else tone(0xFFB9CBB7, 0xFF435568)
    val nearRidge = if (winter) tone(0xFF9EC3CE, 0xFF496783) else tone(0xFF85ADA0, 0xFF2F4854)
    val farTrees = tone(0xFF497F71, 0xFF1C3842)
    val nearTrees = tone(0xFF174B40, 0xFF0E292B)
    val shadow = forest.shadow
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(skyTop, horizon, skyBase)))
        val sun = Offset(w * (.58f + .15f * level.coerceIn(0f, 1f)), h * (if (tall) .61f else .44f))
        val span = minOf(w, h * 1.8f)
        drawCircle(Brush.radialGradient(listOf(sunlight.copy(.82f), Color.Transparent), sun, span * .33f),
            span * .33f, sun)
        drawCircle(sunlight, span * .089f, sun)
        for (i in 1..3) drawCircle(sunlight.copy(.38f), span * (.09f + i * .024f), sun, style = Stroke(.7.dp.toPx()))
        val random = Random(81)
        if (dark) repeat(48) {
            drawCircle(sunlight.copy(random.nextFloat() * .65f), (.4f + random.nextFloat() * .7f).dp.toPx(),
                Offset(w * random.nextFloat(), h * .5f * random.nextFloat()))
        }
        fun ridge(y: Float, depth: Float, phase: Double, color: Color, trees: Boolean) {
            fun top(x: Float) = h * (y + depth * (kotlin.math.sin(x * 6.8 + phase) * .61 +
                kotlin.math.cos(x * 13.0 + phase) * .29 + kotlin.math.sin(x * 31.0 + phase) * .1 +
                kotlin.math.sin(x * 87.0) * .028)).toFloat()
            val path = Path().apply {
                moveTo(0f, h)
                for (i in 0..200) lineTo(w * i / 200f, top(i / 200f))
                lineTo(w, h)
                close()
            }
            drawPath(path, color)
            if (trees) repeat(165) {
                val x = random.nextFloat()
                val treeH = h * (.012f + random.nextFloat() * .075f) * (.45f + kotlin.math.abs(x - .5f) * 2)
                val root = top(x) + treeH * .12f
                val left = x * w
                drawPath(Path().apply {
                    repeat(4) { b ->
                        val base = root - treeH * (3 - b) * .19f
                        val r = treeH * (.067f + b * .03f)
                        moveTo(left - r, base)
                        lineTo(left, base - treeH * .44f)
                        lineTo(left + r, base)
                        close()
                    }
                }, color)
            }
        }
        ridge(.59f, .11f, 1.0, farRidge, false)
        ridge(.65f, .12f, 4.0, nearRidge, false)
        ridge(.73f, .15f, 5.4, farTrees, true)
        ridge(.81f, .13f, 3.4, nearTrees, true)
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, shadow.copy(.87f)), h * .55f, h))
    }
}

private data class Flake(val x: Float, val y: Float, val speed: Float, val radius: Float)

@Composable
private fun WinterSky(modifier: Modifier, enabled: Boolean) {
    val forest = LocalForest.current
    val glow = forest.tone(0xFF65DABF, 0xFF58E6C6)
    val violet = forest.tone(0xFF9096E0, 0xFFB7A1F3)
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(enabled) {
        if (enabled) while (true) {
            clock.longValue = SystemClock.elapsedRealtime()
            delay(50)
        }
    }
    Canvas(modifier) {
        val t = if (enabled) (clock.longValue % 120_000L) / 1000f else 0f
        val w = size.width
        val h = size.height
        val p = sin(t * PI / 8).toFloat()
        val center = Offset(w * (.5f + .32f * p), h * .51f)
        drawCircle(Brush.radialGradient(listOf(glow.copy(.27f), violet.copy(.12f), Color.Transparent),
            center, w * .53f), w * .53f, center)
    }
}

/** Full-screen falling snow. A shake burst lifts every flake across the whole area. */
@Composable
internal fun Modifier.snowfall(burstMs: Long = -1L): Modifier {
    val transition = rememberInfiniteTransition(label = "snowfall")
    val snowfall by transition.animateFloat(
        0f, 120f, infiniteRepeatable(tween(120_000, easing = LinearEasing)), label = "snow time",
    )
    val flakes = remember {
        val seed = Random(72)
        List(88) {
            Flake(seed.nextFloat(), seed.nextFloat(), .035f + seed.nextFloat() * .058f, .65f + seed.nextFloat() * 1.5f)
        }
    }
    return drawWithContent {
        drawContent()
        val seconds = snowfall % 120f
        // The infinite transition redraws every frame, so the wall clock is exact here.
        // burstMs comes from the sensor thread and uses the same clock.
        val age = if (burstMs > 0L) (System.currentTimeMillis() - burstMs).coerceAtLeast(0L) / 1000f else 99f
        // Quick whirl, then a long settle so the snow drifts down instead of snapping back.
        val lift = when {
            age !in 0f..7f -> 0f
            age < .6f -> sin(PI / 2 * age / .6f).toFloat()
            else -> cos(PI / 2 * (age - .6f) / 6.4f).toFloat()
        }
        val w = size.width
        val h = size.height
        val swirl = lift * 1.2f
        val cosSwirl = cos(swirl)
        val sinSwirl = sin(swirl)
        flakes.forEach { f ->
            val fall = (f.y + seconds * f.speed) % 1f
            val drift = w * f.x + sin(seconds * .9f + f.y * 40) * w * .017f
            val normalY = h * (.02f + .98f * fall)
            var x = drift
            var y = normalY
            if (lift > 0f) {
                // Blizzard: whirl the field around the centre, press it into the walls of the
                // "jar", then let it settle back slowly.
                val cx = w * .5f
                val cy = h * .45f
                val dx = (drift - cx) * (1f + lift * .22f)
                val dy = (normalY - cy) * (1f + lift * .22f)
                val whirlX = cx + dx * cosSwirl - dy * sinSwirl
                val whirlY = cy + dx * sinSwirl + dy * cosSwirl
                val k = lift.coerceIn(0f, 1f)
                val pinnedX = whirlX.coerceIn(2f, w - 2f)
                val pinnedY = whirlY.coerceIn(2f, h - 2f)
                x = drift + (pinnedX - drift) * k
                y = normalY + (pinnedY - normalY) * k
            }
            val pos = Offset(x, y)
            val r = f.radius.dp.toPx()
            drawCircle(Color.White.copy(.86f), r, pos)
            if (f.radius > 1.93f) {
                val dx = Offset(r * 2.6f, 0f)
                val dy = Offset(0f, r * 2.6f)
                drawLine(Color.White.copy(.7f), pos - dx, pos + dx, .7.dp.toPx())
                drawLine(Color.White.copy(.7f), pos - dy, pos + dy, .7.dp.toPx())
            }
        }
    }
}
