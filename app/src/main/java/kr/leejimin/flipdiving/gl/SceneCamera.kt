package kr.leejimin.flipdiving.gl

import kr.leejimin.flipdiving.core.DivePhysics
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.Phase
import kr.leejimin.flipdiving.core.Vec3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tan

/**
 * Dynamic camera rig.
 *
 * It keeps a single smoothed position around the action instead of snapping between presets:
 * while aiming it frames the platform and the buoy gate together, in flight it backs off with the
 * diver's altitude so the water and the buoys stay in shot, and it follows the splash down under
 * the surface (with a short impact shake) when the dive ends. Every phase change only changes the
 * *target* of the rig, so transitions never jump.
 */
class SceneCamera {
    var eye = Vec3(0f, 10f, 26f)
        private set

    /** Smoothed rig target (world point the camera looks at). */
    var target = Vec3(0f, 5f, 0f)
        private set

    /** Where the renderer should point: [target] plus a fraction of the impact shake. */
    var viewTarget = Vec3(0f, 5f, 0f)
        private set

    var distance = 26f
        private set

    private var dir = Vec3(-0.05f, 0.14f, 0.99f)
    private var shake = 0f
    private var time = 0f
    private var initialised = false

    private data class Rig(val target: Vec3, val direction: Vec3, val distance: Float)

    fun update(session: GameSession, dt: Float, aspect: Float) {
        val step = dt.coerceIn(0f, 0.05f)
        time += step
        val rig = desired(session, aspect)
        if (!initialised) {
            target = rig.target
            dir = rig.direction.normalized()
            distance = rig.distance
            initialised = true
        } else {
            target = target.lerp(rig.target, 1f - exp(-TARGET_RATE * step))
            distance += (rig.distance - distance) * (1f - exp(-DISTANCE_RATE * step))
            dir = dir.lerp(rig.direction.normalized(), 1f - exp(-DIRECTION_RATE * step)).normalized()
        }
        shake = Math.max(shake * exp(-SHAKE_DECAY * step), session.impactShake * SHAKE_SCALE)
        val offset = if (shake > 0.001f) {
            Vec3(
                sin(time * 41.3f) * shake * 0.5f,
                sin(time * 57.7f + 1.3f) * shake * 0.32f,
                cos(time * 47.1f) * shake * 0.18f,
            )
        } else {
            Vec3.ZERO
        }
        eye = target + dir * distance + offset
        viewTarget = target + offset * 0.55f
    }

    fun reset() {
        initialised = false
        shake = 0f
    }

    private fun desired(session: GameSession, aspect: Float): Rig {
        val height = session.step.height
        val zone = session.zoneCenter
        val half = session.zoneHalf
        return when (session.phase) {
            Phase.READY, Phase.AIMING -> {
                // Fit the diver on the board and the whole buoy gate across the narrow portrait
                // screen, with the water line low in frame.
                val halfSpan = (zone + half + 3f - DivePhysics.STAND_X) * 0.5f
                val tanHalf = tan(Math.toRadians(FOV_Y / 2.0)).toFloat() * aspect
                val d = (halfSpan / (tanHalf - 0.02f).coerceAtLeast(0.12f)).coerceIn(13f, 46f)
                val centreX = (DivePhysics.STAND_X + zone + half) * 0.5f
                Rig(
                    target = Vec3(centreX, height * 0.42f + 2.4f, 0f),
                    direction = Vec3(-0.05f, 0.14f, 0.99f),
                    distance = d,
                )
            }
            Phase.FLYING -> {
                // Back off with altitude and lead towards the landing gate, so the diver never
                // leaves the top of the frame and the buoys stay visible below it.
                val p = session.diverPos
                val gap = (zone - p.x).coerceAtLeast(0f)
                val altitude = p.y.coerceAtLeast(0f)
                val lead = (gap / (gap + 6f)).coerceAtMost(0.55f)
                val d = (8f + 0.6f * altitude + 1f * gap).coerceIn(8f, 40f)
                Rig(
                    target = Vec3(
                        p.x + (zone - p.x) * lead,
                        p.y + (DivePhysics.ENTRY_Y - p.y) * lead * 0.6f,
                        0f,
                    ),
                    direction = Vec3(-0.10f, 0.30f, 0.95f),
                    distance = d,
                )
            }
            Phase.SUBMERGED -> {
                // Track down to the splash and dip under the surface with the diver.
                val p = session.diverPos
                Rig(
                    target = Vec3(p.x, (p.y * 0.55f).coerceAtLeast(-1.1f), 0f),
                    direction = Vec3(-0.08f, 0.24f, 0.97f),
                    distance = 9f,
                )
            }
            Phase.CRASHED -> {
                // Hold on the tumbling body and the splash, not on the empty launch point.
                val p = session.focusPoint
                Rig(
                    target = Vec3(p.x, p.y * 0.6f + 0.15f, 0f),
                    direction = Vec3(-0.08f, 0.26f, 0.97f),
                    distance = 9.5f,
                )
            }
            else -> {
                val p = session.focusPoint
                Rig(
                    target = Vec3(p.x, p.y * 0.5f + 0.6f, 0f),
                    direction = Vec3(-0.06f, 0.20f, 0.97f),
                    distance = 10.5f,
                )
            }
        }
    }

    companion object {
        const val FOV_Y = 78f
        private const val TARGET_RATE = 6f
        private const val DISTANCE_RATE = 4.5f
        private const val DIRECTION_RATE = 8f
        private const val SHAKE_DECAY = 6.5f
        private const val SHAKE_SCALE = 0.9f
    }
}
