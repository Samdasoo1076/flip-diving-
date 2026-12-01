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
 * limbs in (I drops) so the same momentum turns the body faster, and the tucked body then pulls
 * itself up to a readable, human spin rate. Opening up (I rises) plus the air brake drops it back
 * to a slow drift the player can aim with. That is the "hold to spin, release to stop" feel of the
 * original game — fast enough to be exciting, slow enough to time the entry.
 */
object DivePhysics {
    const val GRAVITY = 15f
    const val MIN_SPEED = 6.4f
    const val MAX_SPEED = 12.8f
    const val AIR_DRAG = 0.06f

    const val BODY_RISE = 0.95f
    const val STAND_X = -1.35f

    /**
     * Centre-of-mass height at which the body touches the water. Judging at this plane (instead of
     * y = 0, when half the diver is already under) is what makes the entry read fairly on screen,
     * and the predicted arc uses the same plane so the aim dot lands where the dive lands.
     */
    const val ENTRY_Y = 0.7f

    // Moment of inertia (kg m^2) around the lateral axis for a curled vs stretched body. The
    // ~2.1x ratio (was 3.6x) keeps the speed change readable instead of a rocket launch.
    const val INERTIA_TUCK = 2.15f
    const val INERTIA_LAYOUT = 4.6f

    /** 1/s: how quickly a tucked body pulls its spin up to its tuck rate. */
    const val TUCK_RESPONSE = 10f
    /** 1/s: how quickly an opened body brakes back down to the slow layout drift. */
    const val LAYOUT_BRAKE = 4f
    const val AIR_SPIN_DAMPING = 0.05f
    /** Tuck spin in rad/s for a diver at the reference [DiverSpec.maxSpin] (~1.5 flips/sec). */
    const val TUCK_SPIN = 9.6f
    const val TUCK_SPIN_GAIN = 0.4f
    /** Slow drift kept in an opened body, rad/s (~0.3 flips/sec) so the entry can be aimed. */
    const val LAYOUT_SPIN = 2f
    const val LAYOUT_SPIN_GAIN = 0.12f
    /** Headroom above the tuck rate before the spin is clipped, so it can never run away. */
    const val SPIN_HEADROOM = 1.15f
    /** A body counts as tucked above this blend value. */
    const val TUCK_THRESHOLD = 0.45f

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
        val y0 = step.height + BODY_RISE - ENTRY_Y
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

    /**
     * Centre-of-mass height where the body actually touches the water for a given attitude: a
     * vertical diver meets the surface with the whole body length under the centroid, a flat one
     * almost at the centroid. Used to call the entry at the right instant for every angle.
     */
    fun entryHeight(bodyAngle: Float): Float {
        val c = abs(cos(bodyAngle))
        val s = abs(sin(bodyAngle))
        return (0.72f * c + 0.14f * s).coerceIn(0.28f, 0.80f)
    }

    // ---- spin model --------------------------------------------------------------------

    fun inertia(tuckAmount: Float): Float =
        Mathx.lerp(INERTIA_LAYOUT, INERTIA_TUCK, Mathx.clamp(tuckAmount, 0f, 1f))

    fun angularVelocity(momentum: Float, tuckAmount: Float): Float =
        momentum / inertia(tuckAmount)

    /** Spin rate in rad/s the diver settles at while curled up (≈1.4–1.85 flips/sec). */
    fun tuckSpinRate(maxSpin: Float): Float = TUCK_SPIN + (maxSpin - TUCK_SPIN) * TUCK_SPIN_GAIN

    /** Slow drift in rad/s left in an opened body (≈0.3–0.5 flips/sec). */
    fun layoutSpinRate(maxSpin: Float): Float =
        (LAYOUT_SPIN + (maxSpin - TUCK_SPIN) * LAYOUT_SPIN_GAIN).coerceAtLeast(1.4f)

    /** How fast a character curls up into the spin; light, agile divers snap in quicker. */
    fun tuckResponse(spec: DiverSpec): Float = TUCK_RESPONSE * (0.75f + spec.spinAccel / 40f)

    /**
     * Advances angular momentum for one frame.
     *
     * Tucked: the body pulls itself up to [tuckSpinRate] — an exponential approach, so it is quick
     * enough to feel responsive but not an instant snap. Open: inertia rises immediately and the
     * air brake drops the spin to the slow [layoutSpinRate] drift instead of a dead stop, which is what
     * lets the player time the entry angle.
     *
     * @param direction +1 front flip, -1 back flip, 0 for a bomb (no rotation at all)
     */
    fun stepMomentum(
        momentum: Float,
        tuckAmount: Float,
        direction: Int,
        dt: Float,
        maxSpin: Float = TUCK_SPIN,
        response: Float = TUCK_RESPONSE,
    ): Float {
        if (direction == 0 || dt <= 0f) return momentum
        val tuck = Mathx.clamp(tuckAmount, 0f, 1f)
        val target: Float
        val rate: Float
        if (tuck > TUCK_THRESHOLD) {
            target = direction * tuckSpinRate(maxSpin) * tuck * inertia(tuck)
            rate = response * tuck
        } else {
            val residual = layoutSpinRate(maxSpin) * INERTIA_LAYOUT
            val sign = if (momentum < 0f) -1f else 1f
            target = if (abs(momentum) <= residual) momentum else sign * residual
            rate = LAYOUT_BRAKE * (1f - tuck) + 1f
        }
        var spin = momentum + (target - momentum) * (1f - exp(-rate * dt))
        spin *= exp(-AIR_SPIN_DAMPING * dt)
        val limit = tuckSpinRate(maxSpin) * SPIN_HEADROOM * INERTIA_TUCK
        return spin.coerceIn(-limit, limit)
    }

    fun initialMomentum(spec: DiverSpec, trick: TrickKind): Float {
        if (trick.initialSpin <= 0f) return 0f
        // A relaxed body drifts at roughly a third of a flip per second before the player tucks.
        val base = 2.6f * (spec.maxSpin / TUCK_SPIN) * trick.initialSpin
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
    /** Entry-angle windows in degrees (0 = perfectly vertical), scaled by diver stability. */
    const val PERFECT_DEG = 12f
    const val GOOD_DEG = 24f
    const val OK_DEG = 40f
    /** Metres of slack either side of a buoy before the landing counts as a miss. */
    const val ZONE_TOLERANCE = 0.3f

    fun quality(angleErrorDeg: Float, stability: Float): EntryQuality {
        val perfect = PERFECT_DEG * stability
        val good = GOOD_DEG * stability
        val ok = OK_DEG * stability
        return when {
            angleErrorDeg <= perfect -> EntryQuality.PERFECT
            angleErrorDeg <= good -> EntryQuality.GOOD
            angleErrorDeg <= ok -> EntryQuality.OK
            else -> EntryQuality.FAIL
        }
    }

    fun insideZone(x: Float, center: Float, halfWidth: Float): Boolean =
        x >= center - halfWidth - ZONE_TOLERANCE && x <= center + halfWidth + ZONE_TOLERANCE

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
