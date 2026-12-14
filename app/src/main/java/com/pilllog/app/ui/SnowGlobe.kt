package com.pilllog.app.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.cos
import kotlin.random.Random

/**
 * A snow globe: flakes drift in "water", a shake stirs the water into a swirl, and the snow
 * settles and melts back down. Pure numbers, no Compose types, so the motion can be tested.
 *
 * Units are pixels and seconds. The screen's y points down.
 */
internal class SnowGlobe(private val random: Random = Random(72)) {

    internal class Flake(
        var x: Float,
        var y: Float,
        val depth: Float,
        val radius: Float,
        val phase: Float,
        val floor: Float,
        var vx: Float = 0f,
        var vy: Float = 0f,
        var lie: Float = 0f,
    )

    var width = 0f
        private set
    var height = 0f
        private set

    /** How much the water is still turning, 0..[SWIRL_MAX]. */
    var swirl = 0f
        private set

    /** Seconds since the last shake. */
    var calm = 0f
        private set

    private var spin = if (random.nextBoolean()) 1f else -1f
    private var time = 0f
    private val flakes = ArrayList<Flake>(FLAKE_COUNT)

    /** Create the snow for a canvas of [w] x [h], or keep every flake on the glass when it resizes. */
    fun fit(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        if (flakes.isEmpty()) {
            width = w
            height = h
            repeat(FLAKE_COUNT) {
                val depth = .3f + random.nextFloat() * .7f
                flakes += Flake(
                    x = random.nextFloat() * w,
                    y = h - random.nextFloat() * 14f,
                    depth = depth,
                    radius = 2f + depth * 4f,
                    phase = random.nextFloat() * 6.283f,
                    floor = random.nextFloat() * 10f,
                )
            }
        } else if (w != width || h != height) {
            val sx = w / width
            val sy = h / height
            flakes.forEach {
                it.x *= sx
                it.y *= sy
            }
            width = w
            height = h
        }
    }

    /**
     * A shake: every flake is flung against the push with a wide, mostly upward spread and the
     * water starts to turn. [pushX]/[pushY] is the jolt in the phone's frame (y up),
     * [strength] is 1 at the trigger threshold and grows with a harder shake.
     */
    fun stir(pushX: Float, pushY: Float, strength: Float) {
        if (flakes.isEmpty()) return
        val s = strength.coerceIn(.6f, 3f)
        val len = hypot(pushX, pushY)
        val dx = if (len > 0f) -pushX / len else 0f
        val dy = if (len > 0f) pushY / len else 0f
        val kick = max(width, height) * 1.9f * s
        flakes.forEach { f ->
            val k = kick * (.45f + random.nextFloat() * .75f) * (1.25f - f.depth * .4f)
            f.vx += (dx * .55f + (random.nextFloat() - .5f) * 1.5f) * k
            f.vy += (dy * .55f + (random.nextFloat() - .5f) * 1.2f - .45f) * k
            f.lie = 0f
        }
        swirl = min(SWIRL_MAX, swirl + 1.3f * s)
        if (random.nextFloat() < .25f) spin = -spin
        calm = 0f
    }

    /**
     * Advance by [dt] seconds. Returns false once every flake has melted and the effect can stop.
     */
    fun step(dt: Float): Boolean {
        if (flakes.isEmpty()) return false
        val d = dt.coerceIn(0f, .05f)
        time += d
        calm += d
        swirl *= exp(-SWIRL_FADE * d)
        val cx = width / 2f
        val cy = height / 2f
        val keep = exp(-DRAG * d)
        var alive = false
        for (f in flakes) {
            val floor = height - f.radius - f.floor
            if (f.lie > 0f) {
                f.lie += d
                // Melted on the floor: a fresh flake starts again from the top.
                if (f.lie >= LIE_S + MELT_S) respawn(f) else alive = true
                continue
            }
            alive = true
            // The turning water goes round the middle like a stirred glass, carrying the snow
            // along, and draws it slightly inwards.
            val rx = f.x - cx
            val ry = f.y - cy
            val omega = swirl * .9f * spin
            val pull = min(1f, swirl) * .5f
            var ux = -ry * omega - rx * pull
            var uy = rx * omega - ry * pull
            val speed = hypot(ux, uy)
            if (speed > CURRENT_MAX) {
                ux *= CURRENT_MAX / speed
                uy *= CURRENT_MAX / speed
            }
            val wobble = min(1f, swirl) * 80f
            ux += sin(time * 2.3f + f.phase) * wobble
            uy += cos(time * 1.9f + f.phase * 1.3f) * wobble
            val sink = GRAVITY * (.7f + f.depth * .6f) / DRAG
            f.vx = ux + (f.vx - ux) * keep
            f.vy = uy + sink + (f.vy - uy - sink) * keep
            // Near the glass the water slides along it, so no flake sticks to the edge.
            val edge = min(f.x, width - f.x)
            if (edge < 28f) f.vx += (if (f.x < width / 2f) 1f else -1f) * (1f - edge / 28f) * 420f * d
            f.x += f.vx * d
            f.y += f.vy * d
            if (f.x < f.radius) {
                f.x = f.radius
                f.vx = abs(f.vx) * BOUNCE
            } else if (f.x > width - f.radius) {
                f.x = width - f.radius
                f.vx = -abs(f.vx) * BOUNCE
            }
            if (f.y < f.radius) {
                f.y = f.radius
                f.vy = abs(f.vy) * BOUNCE
            } else if (f.y >= floor) {
                f.y = floor
                if (abs(f.vy) < SETTLE_SPEED && swirl < .4f) {
                    f.vx = 0f
                    f.vy = 0f
                    f.lie = d
                } else {
                    f.vy = -abs(f.vy) * BOUNCE * .6f
                    f.vx *= .8f
                }
            }
        }
        return alive
    }

    private fun respawn(f: Flake) {
        f.x = random.nextFloat() * width
        f.y = -f.radius - random.nextFloat() * height * .15f
        f.vx = 0f
        f.vy = 0f
        f.lie = 0f
    }

    /** Draw one flake: alpha from its depth, and it fades as it melts on the floor. */
    fun draw(f: Flake, onFlake: (x: Float, y: Float, radius: Float, alpha: Float) -> Unit) {
        val melt = if (f.lie > 0f) (1f - (f.lie - LIE_S) / MELT_S).coerceIn(0f, 1f) else 1f
        val alpha = (.32f + .58f * f.depth) * melt
        onFlake(f.x, f.y, f.radius * (.55f + .45f * melt), alpha)
    }

    fun forEachVisible(action: (Flake) -> Unit) = flakes.forEach(action)

    internal companion object {
        const val FLAKE_COUNT = 120
        const val DRAG = 1.7f
        const val GRAVITY = 170f
        const val CURRENT_MAX = 750f
        const val SWIRL_MAX = 3f
        const val SWIRL_FADE = .8f
        const val BOUNCE = .45f
        const val SETTLE_SPEED = 90f
        const val LIE_S = 1.4f
        const val MELT_S = 1.2f
    }
}
