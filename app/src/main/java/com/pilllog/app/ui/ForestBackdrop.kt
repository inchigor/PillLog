package com.pilllog.app.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.delay

@Composable
internal fun ForestBackdrop(modifier: Modifier, tall: Boolean, level: Float = .4f) {
    val winter = LocalForest.current.winter
    ForestLandscape(modifier.graphicsLayer { clip = true }, level, tall, winter)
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
        val t = if (enabled) clock.longValue / 1000.0 else 0.0
        val w = size.width
        val h = size.height
        val p = sin(t * PI / 8).toFloat()
        val center = Offset(w * (.5f + .32f * p), h * .51f)
        drawCircle(Brush.radialGradient(listOf(glow.copy(.27f), violet.copy(.12f), Color.Transparent),
            center, w * .53f), w * .53f, center)
    }
}

@Composable
internal fun rememberSnowfall(): Snowfall? {
    val window = LocalWindowInfo.current
    if (!LocalForest.current.winter || !animationsEnabled() || !window.isWindowFocused) return null
    val bounds = window.containerSize
    if (bounds.width < 4 || bounds.height < 4) return null

    val context = LocalContext.current
    val snow = remember { Snowfall() }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context, window, snow) {
        resumed = true
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val vibrator = context.getSystemService(Vibrator::class.java)
        var gravityX = 0f
        var gravityY = 0f
        var gravityZ = 9.8f
        var primed = false
        // One jolt is a phone put down or a bump; three in under a second is a deliberate shake.
        val peaks = ArrayDeque<Long>()
        var lastPeak = -1000L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!resumed || !window.isWindowFocused) return
                val now = SystemClock.elapsedRealtime()
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                if (!primed) {
                    gravityX = x
                    gravityY = y
                    gravityZ = z
                    primed = true
                    return
                }
                // Low-pass gravity, then the linear part left over by a shake.
                gravityX = gravityX * .8f + x * .2f
                gravityY = gravityY * .8f + y * .2f
                gravityZ = gravityZ * .8f + z * .2f
                val lx = x - gravityX
                val ly = y - gravityY
                val lz = z - gravityZ
                val linearSquared = lx * lx + ly * ly + lz * lz
                val linear = sqrt(linearSquared)
                if (linear > 7f && now - lastPeak >= 70L) {
                    lastPeak = now
                    while (peaks.isNotEmpty() && now - peaks.first() > 900L) peaks.removeFirst()
                    peaks.addLast(now)
                    if (peaks.size >= 3 && now - snow.burstMs > 900L) {
                        peaks.clear()
                        snow.burstMs = now
                        snow.stir(lx, ly, (linear / 7f).coerceIn(1f, 3f))
                        vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (manager != null && sensor != null) {
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }
        onPauseOrDispose {
            resumed = false
            manager?.unregisterListener(listener)
        }
    }
    if (!resumed) return null
    LaunchedEffect(snow, bounds) {
        while (true) withFrameNanos { snow.advance(SystemClock.elapsedRealtime(), bounds) }
    }
    return snow
}

/** Compute one field in window coordinates, shared by the landscape and opaque surfaces. */
internal class Snowfall {
    private val globe = SnowGlobe()
    private var lastNow = 0L
    private var frame by mutableIntStateOf(0)
    var burstMs = -10_000L

    fun stir(x: Float, y: Float, strength: Float) = globe.stir(x, y, strength)

    fun advance(now: Long, bounds: IntSize) {
        globe.fit(bounds.width.toFloat(), bounds.height.toFloat())
        val dt = if (lastNow == 0L) 0f else (now - lastNow) / 1000f
        lastNow = now
        globe.step(dt)
        frame++
    }

    fun draw(scope: DrawScope, origin: Offset, landscape: Boolean, dark: Boolean) = with(scope) {
        // Reading the counter subscribes the draw phase to it, so every step repaints.
        frame
        val subtle = if (dark) Color.White.copy(.10f) else Color(0xFF75A9C6).copy(.16f)
        val margin = 6.dp.toPx()
        val handleRadius = 48.dp.toPx() + margin
        globe.forEachVisible { f ->
            globe.draw(f) { x, y, radius, alpha ->
                val pos = Offset(x, y) - origin
                if (pos.x >= -margin && pos.x <= size.width + margin &&
                    pos.y >= -margin && pos.y <= size.height + margin
                ) {
                    val bright = landscape && (pos.y > handleRadius || abs(pos.x - center.x) > handleRadius)
                    val r = radius * if (bright) 1f else .6f
                    drawCircle(if (bright) Color.White.copy(alpha.coerceAtMost(.86f)) else subtle, r, pos)
                    if (bright && radius > 3.4f) {
                        val dx = Offset(r * 2.6f, 0f)
                        val dy = Offset(0f, r * 2.6f)
                        val line = alpha.coerceAtMost(.7f)
                        drawLine(Color.White.copy(line), pos - dx, pos + dx, .7.dp.toPx())
                        drawLine(Color.White.copy(line), pos - dy, pos + dy, .7.dp.toPx())
                    }
                }
            }
        }
    }
}

/** Always draw underneath labels, icons and buttons, even during a burst. */
@Composable
internal fun Modifier.snowfall(snow: Snowfall?, landscape: Boolean = false): Modifier {
    if (snow == null) return this
    val dark = LocalForest.current.dark
    var origin by remember { mutableStateOf(Offset.Zero) }
    val positioned = onGloballyPositioned { origin = it.positionInWindow() }
    // Over the landscape the snow sits under the labels; elsewhere the screens have opaque
    // backgrounds, so the flakes have to be drawn over the content to be seen at all.
    return if (landscape) positioned.drawBehind {
        clipRect { snow.draw(this, origin, landscape, dark) }
    } else positioned.drawWithContent {
        drawContent()
        clipRect { snow.draw(this, origin, landscape, dark) }
    }
}
