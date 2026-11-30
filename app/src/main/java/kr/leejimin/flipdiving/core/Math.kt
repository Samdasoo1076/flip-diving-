package kr.leejimin.flipdiving.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 2D vector in world metres. World y points up; the water surface is y = 0. */
data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    operator fun unaryMinus() = Vec2(-x, -y)

    val length: Float get() = sqrt(x * x + y * y)

    fun normalized(): Vec2 {
        val len = length
        return if (len < 1e-6f) Vec2(0f, 0f) else Vec2(x / len, y / len)
    }

    /** Rotates counter-clockwise in a y-up world: +x goes to +y. */
    fun rotated(radians: Float): Vec2 {
        val c = cos(radians)
        val s = sin(radians)
        return Vec2(x * c - y * s, x * s + y * c)
    }

    companion object {
        val ZERO = Vec2(0f, 0f)
    }
}

object Mathx {
    fun clamp(value: Float, min: Float, max: Float): Float = when {
        value < min -> min
        value > max -> max
        else -> value
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * clamp(t, 0f, 1f)

    /** Moves [current] toward [target] by at most [maxDelta]. */
    fun approach(current: Float, target: Float, maxDelta: Float): Float = when {
        current < target -> minOf(current + maxDelta, target)
        current > target -> maxOf(current - maxDelta, target)
        else -> target
    }

    /** Wraps an angle into [-PI, PI). */
    fun wrapAngle(a: Float): Float {
        var angle = a
        while (angle >= PI.toFloat()) angle -= (2 * PI).toFloat()
        while (angle < -PI.toFloat()) angle += (2 * PI).toFloat()
        return angle
    }

    /** Smallest angle between a body's long axis and the vertical, in degrees (0 = perfectly upright/inverted). */
    fun uprightErrorDegrees(angle: Float): Float {
        val wrapped = wrapAngle(angle)
        val inverted = wrapAngle(wrapped - PI.toFloat())
        return Math.min(abs(wrapped), abs(inverted)) * 180f / PI.toFloat()
    }

    fun smoothStep(t: Float): Float {
        val c = clamp(t, 0f, 1f)
        return c * c * (3f - 2f * c)
    }

    fun easeOutCubic(t: Float): Float {
        val c = 1f - clamp(t, 0f, 1f)
        return 1f - c * c * c
    }

    fun easeInOutCubic(t: Float): Float {
        val c = clamp(t, 0f, 1f)
        return if (c < 0.5f) 4f * c * c * c else 1f - (-2f * c + 2f) * (-2f * c + 2f) * (-2f * c + 2f) / 2f
    }
}
