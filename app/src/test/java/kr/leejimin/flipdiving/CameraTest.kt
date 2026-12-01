package kr.leejimin.flipdiving

import kr.leejimin.flipdiving.core.DivePhysics
import kr.leejimin.flipdiving.core.DiverSpec
import kr.leejimin.flipdiving.core.Divers
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.MapSpec
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Phase
import kr.leejimin.flipdiving.core.Progress
import kr.leejimin.flipdiving.core.TrickKind
import kr.leejimin.flipdiving.core.Tricks
import kr.leejimin.flipdiving.core.Vec3
import kr.leejimin.flipdiving.gl.Mat4
import kr.leejimin.flipdiving.gl.SceneCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Camera framing checks. The renderer feeds the same [SceneCamera] and [Mat4] pipeline, so the
 * projected coordinates here are what the player actually sees on a portrait phone.
 */
class CameraTest {
    private val aspect = 1080f / 2340f

    private fun newSession(map: MapSpec = Maps.CLIFF, spec: DiverSpec = Divers.ROOKIE): GameSession {
        val progress = Progress()
        progress.unlockedMaps += map.id
        progress.unlockedTricks += Tricks.BOMB
        return GameSession(progress, map, spec, seed = 7L)
    }

    private class Ndc(val x: Float, val y: Float)

    private fun project(camera: SceneCamera, point: Vec3): Ndc? {
        val projection = Mat4.perspective(SceneCamera.FOV_Y, aspect, 0.1f, 320f)
        val view = Mat4.lookAt(camera.eye, camera.viewTarget, Vec3.UP)
        val m = Mat4.multiply(projection, view)
        val cx = m[0] * point.x + m[4] * point.y + m[8] * point.z + m[12]
        val cy = m[1] * point.x + m[5] * point.y + m[9] * point.z + m[13]
        val cw = m[3] * point.x + m[7] * point.y + m[11] * point.z + m[15]
        if (cw <= 0.01f) return null
        return Ndc(cx / cw, cy / cw)
    }

    private fun assertInFrame(label: String, camera: SceneCamera, point: Vec3, margin: Float = 0.95f) {
        val p = project(camera, point)
        assertTrue("$label is behind the camera", p != null)
        assertTrue(
            "$label off frame at x=${p!!.x} y=${p.y}",
            kotlin.math.abs(p.x) <= margin && kotlin.math.abs(p.y) <= margin,
        )
    }

    private fun settle(session: GameSession, camera: SceneCamera, frames: Int = 90) {
        repeat(frames) { camera.update(session, 1f / 60f, aspect) }
    }

    /** Dives cleanly until the session sits at [target] step, so every height gets tested. */
    private fun diveToStep(session: GameSession, camera: SceneCamera, target: Int) {
        var guard = 0
        while (session.stepIndex != target && guard++ < 6) {
            session.selectTrick(TrickKind.BOMB)
            val power = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
            session.press(0.5f)
            var spin = 0
            while (session.power < power && spin++ < 4000) {
                session.update(1f / 120f)
                camera.update(session, 1f / 120f, aspect)
            }
            session.release()
            var frames = 0
            while (session.stepIndex == target && session.phase != Phase.READY && frames++ < 2000) {
                session.update(1f / 60f)
                camera.update(session, 1f / 60f, aspect)
            }
            var wait = 0
            while (session.phase != Phase.READY && wait++ < 2000) {
                session.update(1f / 60f)
                camera.update(session, 1f / 60f, aspect)
            }
        }
        assertEquals(target, session.stepIndex)
    }

    @Test
    fun aimingShotFramesTheDiverAndTheBuoyGateOnEveryStage() {
        for (map in Maps.all) {
            val session = newSession(map)
            val camera = SceneCamera()
            for (stepIndex in map.steps.indices) {
                diveToStep(session, camera, stepIndex)
                settle(session, camera)
                val h = session.step.height
                assertInFrame("${map.id} ${h}m diver", camera, Vec3(DivePhysics.STAND_X, h + 1.6f, 0f))
                assertInFrame("${map.id} ${h}m feet", camera, Vec3(DivePhysics.STAND_X + 0.1f, h + 0.2f, 0f))
                assertInFrame("${map.id} ${h}m left buoy", camera, Vec3(session.zoneCenter - session.zoneHalf, 0.1f, 0f))
                assertInFrame("${map.id} ${h}m right buoy", camera, Vec3(session.zoneCenter + session.zoneHalf, 0.1f, 0f))
            }
        }
    }

    @Test
    fun theDiverIsBigEnoughToReadWhileAiming() {
        val session = newSession()
        val camera = SceneCamera()
        settle(session, camera)
        val h = session.step.height
        val head = project(camera, Vec3(DivePhysics.STAND_X, h + 1.6f, 0f))!!
        val feet = project(camera, Vec3(DivePhysics.STAND_X, h + 0.2f, 0f))!!
        val onScreen = kotlin.math.abs(head.y - feet.y) / 2f
        assertTrue("diver only covers $onScreen of the screen", onScreen > 0.04f)
    }

    @Test
    fun flightKeepsTheDiverAndTheBuoysInShot() {
        for (map in Maps.all) {
            val session = newSession(map)
            val camera = SceneCamera()
            settle(session, camera)
            session.selectTrick(TrickKind.BOMB)
            val power = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, map.bounce)
            session.press(0.5f)
            var spin = 0
            while (session.power < power && spin++ < 4000) session.update(1f / 120f)
            session.release()
            var frame = 0
            while (session.phase == Phase.FLYING && frame++ < 1200) {
                session.update(1f / 60f)
                camera.update(session, 1f / 60f, aspect)
                assertInFrame("${map.id} ${session.step.height}m flight diver", camera, session.diverPos)
            }
            // As the diver arrives, the landing gate has to stay visible too.
            assertInFrame("${map.id} left buoy", camera, Vec3(session.zoneCenter - session.zoneHalf, 0.1f, 0f))
            assertInFrame("${map.id} right buoy", camera, Vec3(session.zoneCenter + session.zoneHalf, 0.1f, 0f))
        }
    }

    @Test
    fun cameraNeverJumpsBetweenPhases() {
        val session = newSession()
        val camera = SceneCamera()
        camera.update(session, 1f / 60f, aspect)
        var previous = camera.eye
        var worst = 0f
        fun advance(frames: Int) {
            repeat(frames) {
                session.update(1f / 60f)
                camera.update(session, 1f / 60f, aspect)
                worst = Math.max(worst, (camera.eye - previous).length)
                previous = camera.eye
            }
        }
        session.press(0.5f)
        advance(45)
        session.release()
        advance(180)
        assertTrue("camera moved ${worst}m in a single frame", worst < 1.6f)
        assertTrue(
            "expected a finished dive, phase ${session.phase}",
            session.phase == Phase.SUBMERGED || session.phase == Phase.LANDED || session.phase == Phase.CRASHED,
        )
    }

    @Test
    fun crashCameraStaysOnTheSplashingBody() {
        val session = newSession()
        val camera = SceneCamera()
        settle(session, camera)
        // Barely any power: the diver misses the buoy gate and belly-flops.
        session.press(0.5f)
        session.release()
        var guard = 0
        while (session.phase == Phase.FLYING && guard++ < 2000) {
            session.update(1f / 60f)
            camera.update(session, 1f / 60f, aspect)
        }
        assertTrue("expected a crash, was ${session.phase}", session.phase == Phase.CRASHED)
        repeat(6) {
            session.update(1f / 60f)
            camera.update(session, 1f / 60f, aspect)
        }
        assertInFrame("crashed body", camera, session.focusPoint)
        // The impact kicks the frame: the view target is offset from the rig while the splash is
        // fresh, then the shake decays back to zero.
        assertTrue(
            "impact should shake the camera",
            (camera.viewTarget - camera.target).length > 0.02f,
        )
        repeat(120) {
            session.update(1f / 60f)
            camera.update(session, 1f / 60f, aspect)
        }
        assertTrue("shake should settle", (camera.viewTarget - camera.target).length < 0.02f)
    }
}
