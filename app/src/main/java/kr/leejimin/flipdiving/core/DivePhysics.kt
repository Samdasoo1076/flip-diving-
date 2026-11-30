package kr.leejimin.flipdiving.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

data class LaunchState(val vx: Float, val vy: Float, val speed: Float)

/**
 * Flight physics for the diver's centre of mass and, crucially, the spin.
 *
 * The spin is driven by angular momentum rather than a fixed angular velocity: tucking pulls the
 * limbs in (I drops) so the same momentum spins the body much faster, and opening up (I rises)
 * plus aerodynamic braking slows it down. That is the "hold to spin, release to stop" feel of the
 * original game.
 */
object DivePhysics {
    const val GRAVITY = 16f
    const val MIN_SPEED = 6.2f
    const val MAX_SPEED = 12.5f
    const val AIR_DRAG = 0.06f

    const val BODY_RISE = 0.95f
    const val STAND_X = -1.35f

    // Moment of inertia (kg m^2) around the lateral axis for a curled vs stretched body.
    const val INERTIA_TUCK = 1.45f
    const val INERTIA_LAYOUT = 5.2f
    /** Extra angular momentum the diver can pull in while tucked (rad/s^2 on L). */
    const val TUCK_TORQUE = 7.5f
    /** Spin braking when the body is spread out (1/s). */
    const val LAYOUT_BRAKE = 2.6f
    const val AIR_SPIN_DAMPING = 0.12f
    const val MAX_ANGULAR = 28f

    fun launchSpeed(power: Float, spec: DiverSpec, bounce: Float): Float =
        (MIN_SPEED + (MAX_SPEED - MIN_SPEED) * Mathx.clamp(power, 0f, 1f)) * spec.jumpFactor * bounce

    fun launch(power: Float, angleDeg: Float, spec: DiverSpec, bounce: Float): LaunchState {
        val speed = launchSpeed(power, spec, bounce)
        val rad = angleDeg * PI.toFloat() / 180f
        return LaunchState(speed * cos(rad), speed * sin(rad), speed)
    }

    fun launchFromPlatform(power: Float, step: StageStep, spec: DiverSpec, bounce: Float): LaunchState =
        launch(power, step.angleDeg, spec, bounce)

    fun flightTime(step: StageStep, launch: LaunchState): Float {
        val y0 = step.height + BODY_RISE
        val disc = launch.vy * launch.vy + 2f * GRAVITY * y0
        return (launch.vy + sqrt(disc)) / GRAVITY
    }

    fun horizontalAt(launch: LaunchState, time: Float): Float =
        STAND_X + launch.vx / AIR_DRAG * (1f - exp(-AIR_DRAG * time))

    fun landingDistance(step: StageStep, power: Float, spec: DiverSpec, bounce: Float): Float {
        val launch = launchFromPlatform(power, step, spec, bounce)
        return horizontalAt(launch, flightTime(step, launch))
    }

    fun powerForDistance(step: StageStep, distance: Float, spec: DiverSpec, bounce: Float): Float {
        var lo = 0f
        var hi = 1f
        repeat(30) {
            val mid = (lo + hi) * 0.5f
            if (landingDistance(step, mid, spec, bounce) < distance) lo = mid else hi = mid
        }
        return (lo + hi) * 0.5f
    }

    fun positionAt(step: StageStep, launch: LaunchState, time: Float): Vec3 {
        val y0 = step.height + BODY_RISE
        return Vec3(horizontalAt(launch, time), y0 + launch.vy * time - 0.5f * GRAVITY * time * time, 0f)
    }

    fun arc(step: StageStep, launch: LaunchState, samples: Int = 30): List<Vec3> {
        val total = flightTime(step, launch)
        return (1..samples).map { i -> positionAt(step, launch, total * i / samples) }
    }

    fun apexHeight(step: StageStep, launch: LaunchState): Float =
        step.height + BODY_RISE + launch.vy * launch.vy / (2f * GRAVITY)

    fun entryAngleDegrees(bodyAngle: Float): Float = Mathx.uprightErrorDegrees(bodyAngle)

    // ---- spin model --------------------------------------------------------------------

    fun inertia(tuckAmount: Float): Float =
        Mathx.lerp(INERTIA_LAYOUT, INERTIA_TUCK, Mathx.clamp(tuckAmount, 0f, 1f))

    fun angularVelocity(momentum: Float, tuckAmount: Float): Float =
        momentum / inertia(tuckAmount)

    /**
     * Advances angular momentum for one frame. Tucking pulls the limbs in and lets the diver
     * pump a little more rotation; spreading out brakes hard.
     */
    fun stepMomentum(momentum: Float, tuckAmount: Float, direction: Int, dt: Float): Float {
        var spin = momentum
        if (tuckAmount > 0.55f) {
            spin += direction * TUCK_TORQUE * dt * tuckAmount
        } else {
            spin *= exp(-LAYOUT_BRAKE * (1f - tuckAmount) * dt)
        }
        spin *= exp(-AIR_SPIN_DAMPING * dt)
        val limit = MAX_ANGULAR * INERTIA_LAYOUT
        return spin.coerceIn(-limit, limit)
    }

    fun initialMomentum(spec: DiverSpec, trick: TrickKind): Float {
        if (trick.initialSpin <= 0f) return 0f
        val base = 6.6f * (spec.maxSpin / 9.6f) * trick.initialSpin
        return INERTIA_LAYOUT * base * trick.direction
    }
}

enum class EntryQuality(val label: String, val multiplier: Float, val coinBonus: Int) {
    PERFECT("PERFECT!", 2.0f, 25),
    GOOD("GOOD!", 1.5f, 14),
    OK("OK", 1.0f, 6),
    FAIL("BELLY FLOP", 0f, 0),
}

object EntryJudge {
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

    fun headFirst(bodyAngle: Float): Boolean = cos(bodyAngle) < 0f
}

/** Dive types selectable in the HUD; each changes the initial rotation and the pose. */
enum class TrickKind(val id: String, val label: String, val direction: Int, val initialSpin: Float, val unlockTrick: String) {
    FRONT("front", "앞돌기", 1, 1.0f, Tricks.FRONT_FLIP),
    BACK("back", "뒤돌기", -1, 0.95f, Tricks.BACK_FLIP),
    GAINER("gainer", "게이너", -1, 0.82f, Tricks.QUAD),
    BOMB("bomb", "폭탄", 1, 0f, Tricks.BOMB);

    companion object {
        fun of(id: String?): TrickKind = entries.firstOrNull { it.id == id } ?: FRONT
        fun unlockedIn(unlocked: Set<String>): List<TrickKind> = entries.filter { it.unlockTrick in unlocked }
    }
}

enum class EntryJudgeResult { PERFECT, GOOD, OK, FAIL }
