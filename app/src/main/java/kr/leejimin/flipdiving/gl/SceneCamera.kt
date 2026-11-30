package kr.leejimin.flipdiving.gl

import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.Phase
import kr.leejimin.flipdiving.core.Vec3
import kotlin.math.tan

/**
 * Frames the platform and the buoys together, then tracks the diver. The distance is derived from
 * the horizontal field of view so a portrait phone still shows the whole dive.
 */
class SceneCamera {
    var eye = Vec3(0f, 12f, 24f)
        private set
    var target = Vec3(0f, 5f, 0f)
        private set
    private var initialised = false

    fun update(session: GameSession, dt: Float, aspect: Float) {
        val h = session.step.height
        val zone = session.zoneCenter
        // Half of the horizontal span we must show: from just behind the diver to past the far buoy.
        val halfSpan = (zone + 6f) * 0.5f
        val tanHalf = tan(Math.toRadians(FOV_Y / 2.0)).toFloat() * aspect
        val framingDistance = (halfSpan / (tanHalf - 0.04f)).coerceIn(12f, 64f) * 1.01f

        val desiredTarget: Vec3
        val desiredDistance: Float
        when (session.phase) {
            Phase.READY, Phase.AIMING -> {
                desiredTarget = Vec3((zone - 1.5f) * 0.5f, h * 0.40f + 2.2f, 0f)
                desiredDistance = framingDistance
            }
            Phase.FLYING -> {
                desiredTarget = session.diverPos
                desiredDistance = 8.0f + h * 0.10f
            }
            Phase.SUBMERGED -> {
                desiredTarget = session.diverPos
                desiredDistance = 7.5f
            }
            else -> {
                desiredTarget = session.diverPos
                desiredDistance = 8f + h * 0.08f
            }
        }
        val desiredEye = desiredTarget + Vec3(-desiredDistance * 0.05f, desiredDistance * 0.13f, desiredDistance * 0.99f)
        if (!initialised) {
            target = desiredTarget
            eye = desiredEye
            initialised = true
        } else {
            val k = 1f - kotlin.math.exp(-3.4f * dt)
            target = target.lerp(desiredTarget, k)
            eye = eye.lerp(desiredEye, k)
        }
    }

    fun reset() {
        initialised = false
    }

    companion object {
        const val FOV_Y = 78f
    }
}
