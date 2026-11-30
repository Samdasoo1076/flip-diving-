package kr.leejimin.flipdiving

import android.content.Context
import android.opengl.GLSurfaceView
import kr.leejimin.flipdiving.gl.Scene3D

/** GLSurfaceView that renders the 3D scene and forwards frames to the game view. */
class GameGLView(context: Context, private val host: GameView) : GLSurfaceView(context) {
    private val scene = Scene3D()
    @Volatile private var reportedFailure = false

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(Renderer())
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    private inner class Renderer : GLSurfaceView.Renderer {
        private var lastFrame = 0L

        override fun onSurfaceCreated(gl: javax.microedition.khronos.opengles.GL10?, config: javax.microedition.khronos.egl.EGLConfig?) {
            try {
                scene.onSurfaceCreated()
            } catch (error: Throwable) {
                if (!reportedFailure) {
                    reportedFailure = true
                    CrashLog.record(context, error)
                }
                host.onGlFailure(error)
            }
            lastFrame = System.nanoTime()
        }

        override fun onSurfaceChanged(gl: javax.microedition.khronos.opengles.GL10?, width: Int, height: Int) {
            scene.onSurfaceChanged(width, height)
        }

        override fun onDrawFrame(gl: javax.microedition.khronos.opengles.GL10?) {
            val now = System.nanoTime()
            var dt = (now - lastFrame) / 1_000_000_000f
            lastFrame = now
            if (dt > 0.05f) dt = 0.05f
            try {
                scene.draw(host.renderSession(), host.time, host.particleData(), dt)
            } catch (error: Throwable) {
                CrashLog.record(context, error)
            }
        }
    }

    fun resetWorld() {
        queueEvent { scene.resetWorld() }
    }
}
