package kr.leejimin.flipdiving.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LaunchState(val vx: Float, val vy: Float, val speed: Float)

/**
 * Flight physics for the diver's centre of mass. Everything here is plain maths so it can be
 * unit-tested without Android and re-used by the trajectory preview.
 */
object DivePhysics {
    const val GRAVITY = 16f
    const val MIN_SPEED = 6.2f
    const val MAX_SPEED = 12.5f

    /** Horizontal air drag (1/s). Modelled exactly so the aiming preview matches the flight. */
    const val AIR_DRAG = 0.06f

    /** Diver centre above the platform surface when standing. */
    const val BODY_RISE = 0.95f

    /** Horizontal offset of the standing diver from the platform edge. */
    const val STAND_X = -1.35f

    fun launchSpeed(power: Float, spec: DiverSpec, bounce: Float): Float =
        (MIN_SPEED + (MAX_SPEED - MIN_SPEED) * Mathx.clamp(power, 0f, 1f)) * spec.jumpFactor * bounce

    fun launch(power: Float, angleDeg: Float, spec: DiverSpec, bounce: Float): LaunchState {
        val speed = launchSpeed(power, spec, bounce)
        val rad = angleDeg * PI.toFloat() / 180f
        return LaunchState(speed * cos(rad), speed * sin(rad), speed)
    }

    /** Vertical launch velocity after the trampoline gives its extra spring. */
    fun launchFromPlatform(power: Float, step: StageStep, spec: DiverSpec, bounce: Float): LaunchState =
        launch(power, step.angleDeg, spec, bounce)

    fun flightTime(step: StageStep, launch: LaunchState): Float {
        val y0 = step.height + BODY_RISE
        val disc = launch.vy * launch.vy + 2f * GRAVITY * y0
        return (launch.vy + sqrt(disc)) / GRAVITY
    }

    /** Horizontal distance from the platform edge where the body centre meets the water. */
    fun landingDistance(step: StageStep, power: Float, spec: DiverSpec, bounce: Float): Float {
        val launch = launchFromPlatform(power, step, spec, bounce)
        return horizontalAt(launch, flightTime(step, launch))
    }

    /** Power that would land at [distance] (searched numerically, used for coin placement). */
    fun powerForDistance(step: StageStep, distance: Float, spec: DiverSpec, bounce: Float): Float {
        var lo = 0f
        var hi = 1f
        repeat(30) {
            val mid = (lo + hi) * 0.5f
            if (landingDistance(step, mid, spec, bounce) < distance) lo = mid else hi = mid
        }
        return (lo + hi) * 0.5f
    }

    data class FlightSample(val position: Vec2, val time: Float)

    /** Horizontal travel with exponential drag. */
    fun horizontalAt(launch: LaunchState, time: Float): Float =
        STAND_X + launch.vx / AIR_DRAG * (1f - kotlin.math.exp(-AIR_DRAG * time))

    /** Position of the body centre at [time] seconds after take-off (y up, water at 0). */
    fun positionAt(step: StageStep, launch: LaunchState, time: Float): Vec2 {
        val y0 = step.height + BODY_RISE
        return Vec2(horizontalAt(launch, time), y0 + launch.vy * time - 0.5f * GRAVITY * time * time)
    }

    /** Samples the full arc for the aiming preview. */
    fun arc(step: StageStep, launch: LaunchState, samples: Int = 28): List<Vec2> {
        val total = flightTime(step, launch)
        return (1..samples).map { i ->
            positionAt(step, launch, total * i / samples)
        }
    }

    fun apexHeight(step: StageStep, launch: LaunchState): Float =
        step.height + BODY_RISE + launch.vy * launch.vy / (2f * GRAVITY)

    /** Entry angle in degrees away from vertical, 0 meaning a perfectly straight dive. */
    fun entryAngleDegrees(bodyAngle: Float): Float = Mathx.uprightErrorDegrees(bodyAngle)

    /** Angluar acceleration while the diver tucks (holding the screen). */
    fun tuckAcceleration(spec: DiverSpec, direction: Int): Float = spec.spinAccel * direction

    /** Deceleration while the diver lays out (finger released). */
    fun layoutDeceleration(spec: DiverSpec): Float = spec.layoutDrag
}

enum class EntryQuality(val label: String, val multiplier: Float, val coinBonus: Int) {
    PERFECT("PERFECT!", 2.0f, 25),
    GOOD("GOOD!", 1.5f, 14),
    OK("OK", 1.0f, 6),
    FAIL("BELLY FLOP", 0f, 0),
}

object EntryJudge {
    /** Angle tolerances widen with the diver's stability. */
    fun quality(angleErrorDeg: Float, stability: Float): EntryQuality {
        val perfect = 8f * stability
        val good = 18f * stability
        val ok = 32f * stability
        return when {
            angleErrorDeg <= perfect -> EntryQuality.PERFECT
            angleErrorDeg <= good -> EntryQuality.GOOD
            angleErrorDeg <= ok -> EntryQuality.OK
            else -> EntryQuality.FAIL
        }
    }

    fun insideZone(x: Float, center: Float, halfWidth: Float): Boolean =
        x >= center - halfWidth - 0.18f && x <= center + halfWidth + 0.18f

    /** True when the head leads into the water (the classical dive). */
    fun headFirst(bodyAngle: Float): Boolean = cos(bodyAngle) < 0f
}
