package kr.leejimin.flipdiving.gl

import android.opengl.GLES20
import kr.leejimin.flipdiving.core.DivePhysics
import kr.leejimin.flipdiving.core.DiverId
import kr.leejimin.flipdiving.core.DiverSpec
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.MapId
import kr.leejimin.flipdiving.core.MapTheme
import kr.leejimin.flipdiving.core.Pose3
import kr.leejimin.flipdiving.core.Vec3

/**
 * Renders the whole 3D world with plain OpenGL ES 2.0: sky gradient, lit procedural terrain,
 * animated water, coins, buoys, the articulated diver and point-sprite spray.
 */
class Scene3D {
    private var width = 1
    private var height = 1

    private var solid = 0
    private var water = 0
    private var sky = 0
    private var points = 0

    private var uSolidMvp = 0
    private var uSolidModel = 0
    private var uSolidLight = 0
    private var uSolidEye = 0
    private var uSolidTint = 0
    private var uSolidAmbient = 0
    private var uSolidSpecular = 0
    private var uSolidFogColor = 0
    private var uSolidFogDensity = 0
    private var aSolidPos = 0
    private var aSolidNormal = 0
    private var aSolidColor = 0

    private var uWaterMvp = 0
    private var uWaterModel = 0
    private var uWaterTime = 0
    private var uWaterEye = 0
    private var uWaterDeep = 0
    private var uWaterShallow = 0
    private var uWaterFoam = 0
    private var aWaterPos = 0
    private var aWaterNormal = 0
    private var aWaterColor = 0

    private var uSkyTop = 0
    private var uSkyBottom = 0
    private var uSkySun = 0
    private var uSkyHaze = 0
    private var uSkySunScreen = 0

    private var uPointMvp = 0
    private var uPointScale = 0
    private var aPointPos = 0
    private var aPointColor = 0
    private var aPointSize = 0

    private var capsule: Mesh? = null
    private var sphere: Mesh? = null
    private var coinMesh: Mesh? = null
    private var buoyMesh: Mesh? = null
    private var waterMesh: Mesh? = null
    private var worldMesh: Mesh? = null
    private var worldKey = ""

    private var particleBuffer: java.nio.FloatBuffer? = null
    private var particleData = FloatArray(0)
    private var particleCount = 0

    private val camera = SceneCamera()
    private val identity = Mat4.identity()

    fun onSurfaceChanged(w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, width, height)
    }

    fun onSurfaceCreated() {
        GLES20.glClearColor(0.02f, 0.06f, 0.12f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        solid = Gl.program(SOLID_VERTEX, SOLID_FRAGMENT)
        uSolidMvp = GLES20.glGetUniformLocation(solid, "uMvp")
        uSolidModel = GLES20.glGetUniformLocation(solid, "uModel")
        uSolidLight = GLES20.glGetUniformLocation(solid, "uLightDir")
        uSolidEye = GLES20.glGetUniformLocation(solid, "uEye")
        uSolidTint = GLES20.glGetUniformLocation(solid, "uTint")
        uSolidAmbient = GLES20.glGetUniformLocation(solid, "uAmbient")
        uSolidSpecular = GLES20.glGetUniformLocation(solid, "uSpecular")
        uSolidFogColor = GLES20.glGetUniformLocation(solid, "uFogColor")
        uSolidFogDensity = GLES20.glGetUniformLocation(solid, "uFogDensity")
        aSolidPos = GLES20.glGetAttribLocation(solid, "aPos")
        aSolidNormal = GLES20.glGetAttribLocation(solid, "aNormal")
        aSolidColor = GLES20.glGetAttribLocation(solid, "aColor")

        water = Gl.program(WATER_VERTEX, WATER_FRAGMENT)
        uWaterMvp = GLES20.glGetUniformLocation(water, "uMvp")
        uWaterModel = GLES20.glGetUniformLocation(water, "uModel")
        uWaterTime = GLES20.glGetUniformLocation(water, "uTime")
        uWaterEye = GLES20.glGetUniformLocation(water, "uEye")
        uWaterDeep = GLES20.glGetUniformLocation(water, "uDeep")
        uWaterShallow = GLES20.glGetUniformLocation(water, "uShallow")
        uWaterFoam = GLES20.glGetUniformLocation(water, "uFoam")
        aWaterPos = GLES20.glGetAttribLocation(water, "aPos")
        aWaterNormal = GLES20.glGetAttribLocation(water, "aNormal")
        aWaterColor = GLES20.glGetAttribLocation(water, "aColor")

        sky = Gl.program(SKY_VERTEX, SKY_FRAGMENT)
        uSkyTop = GLES20.glGetUniformLocation(sky, "uTop")
        uSkyBottom = GLES20.glGetUniformLocation(sky, "uBottom")
        uSkySun = GLES20.glGetUniformLocation(sky, "uSun")
        uSkyHaze = GLES20.glGetUniformLocation(sky, "uHaze")
        uSkySunScreen = GLES20.glGetUniformLocation(sky, "uSunScreen")

        points = Gl.program(POINT_VERTEX, POINT_FRAGMENT)
        uPointMvp = GLES20.glGetUniformLocation(points, "uMvp")
        uPointScale = GLES20.glGetUniformLocation(points, "uScale")
        aPointPos = GLES20.glGetAttribLocation(points, "aPos")
        aPointColor = GLES20.glGetAttribLocation(points, "aColor")
        aPointSize = GLES20.glGetAttribLocation(points, "aSize")

        capsule = buildCapsule()
        sphere = buildSphere()
        coinMesh = buildCoin()
        buoyMesh = buildBuoy()
        waterMesh = buildWater()
        worldMesh = null
        worldKey = ""
    }

    fun resetWorld() {
        worldMesh = null
        worldKey = ""
        camera.reset()
    }

    // ---- meshes ------------------------------------------------------------------------

    private fun buildCapsule(): Mesh {
        val b = MeshBuilder()
        val r = 1f
        b.cylinder(Vec3(0f, 0f, 0f), Vec3(0f, 1f, 0f), r, r, 0xFFFFFF, 12, caps = false)
        b.sphere(0f, 0f, 0f, r, 0xFFFFFF, 12, 6)
        b.sphere(0f, 1f, 0f, r, 0xFFFFFF, 12, 6)
        return b.build()
    }

    private fun buildSphere(): Mesh {
        val b = MeshBuilder()
        b.sphere(0f, 0f, 0f, 1f, 0xFFFFFF, 18, 12)
        return b.build()
    }

    private fun buildCoin(): Mesh {
        val b = MeshBuilder()
        val r = 0.3f
        b.cylinder(Vec3(0f, -0.045f, 0f), Vec3(0f, 0.045f, 0f), r, r, 0xFFFFFF, 20, caps = true)
        return b.build()
    }

    private fun buildBuoy(): Mesh {
        val b = MeshBuilder()
        // White body with a red cap, built as bands so the stripes survive without textures.
        for (ring in 0 until 10) {
            val y0 = -0.42f + ring * 0.084f
            val y1 = y0 + 0.084f
            val color = if (ring < 5) 0xFFFFFF else 0xE63B3B
            b.cylinder(Vec3(0f, y0, 0f), Vec3(0f, y1, 0f), radiusAt(y0), radiusAt(y1), color, 16, caps = false)
        }
        b.sphere(0f, 0.42f, 0f, 0.02f, 0xE63B3B, 8, 4)
        return b.build()
    }

    private fun radiusAt(y: Float): Float {
        val t = (y / 0.42f).coerceIn(-1f, 1f)
        return 0.42f * kotlin.math.sqrt(1f - t * t).coerceIn(0.05f, 1f)
    }

    private fun buildWater(): Mesh {
        val b = MeshBuilder()
        b.grid(-45f, 65f, -35f, 35f, 55, 42, 0xFFFFFF)
        return b.build()
    }

    // ---- draw --------------------------------------------------------------------------

    fun draw(session: GameSession, time: Float, particles: FloatArray, dt: Float) {
        val aspect = width.toFloat() / height
        camera.update(session, dt, aspect)
        val projection = Mat4.perspective(SceneCamera.FOV_Y, aspect, 0.1f, 320f)
        val view = Mat4.lookAt(camera.eye, camera.viewTarget, Vec3.UP)
        val viewProjection = Mat4.multiply(projection, view)
        val theme = session.map.theme

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        drawSky(theme)

        // Static terrain and clouds
        if (worldMesh == null || worldKey != session.map.id.key + session.stepIndex) {
            worldKey = session.map.id.key + session.stepIndex
            worldMesh = WorldGeometry.build(session)
        }
        drawSolid(worldMesh!!, identity, viewProjection, camera.eye, theme)

        // Water
        drawWater(theme, viewProjection, camera.eye, time)

        // Coins
        for (coin in session.coins) {
            if (coin.taken) continue
            val bob = kotlin.math.sin(time * 2.2f + coin.pos.x) * 0.06f
            val model = Mat4.multiply(
                Mat4.translation(coin.pos.x, coin.pos.y + bob, coin.pos.z),
                Mat4.multiply(Mat4.rotationY(time * 3f + coin.pos.x), Mat4.rotationX(1.35f)),
            )
            drawSolid(coinMesh!!, model, viewProjection, camera.eye, theme, tint = 0xFFD75E, specular = 0.9f)
        }

        // Buoys
        for (side in listOf(-1, 1)) {
            val x = session.zoneCenter + side * session.zoneHalf
            val bob = kotlin.math.sin(time * 2.1f + side) * 0.07f
            val model = Mat4.translation(x, 0.05f + bob, 0f)
            drawSolid(buoyMesh!!, model, viewProjection, camera.eye, theme, tint = 0xFFFFFF, specular = 0.35f)
            // flag pole
            val pole = Mat4.translation(x, 0.5f + bob, 0f)
            drawSolid(capsule!!, Mat4.multiply(pole, Mat4.multiply(Mat4.scale(0.02f, 1.1f, 0.02f), identity)), viewProjection, camera.eye, theme, tint = 0x333333)
        }

        // Rope between the two buoys marks the landing gate.
        val left = Vec3(session.zoneCenter - session.zoneHalf, 0.18f, 0f)
        val right = Vec3(session.zoneCenter + session.zoneHalf, 0.18f, 0f)
        drawSolid(capsule!!, Mat4.segment(left, right, 0.018f), viewProjection, camera.eye, theme, tint = 0xF3E9C8, ambient = 0.8f)

        // Diver
        drawDiver(session, viewProjection, theme, time)

        // Splash spray
        drawParticles(particles, viewProjection)

        // Aiming preview dots
        if (session.phase == kr.leejimin.flipdiving.core.Phase.AIMING) {
            drawAimPreview(session, viewProjection, theme)
        }
    }

    private fun drawSky(theme: MapTheme) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(sky)
        uploadColor(uSkyTop, theme.skyTop)
        uploadColor(uSkyBottom, theme.skyBottom)
        uploadColor(uSkySun, theme.sun)
        uploadColor(uSkyHaze, theme.haze)
        GLES20.glUniform2f(uSkySunScreen, 0.72f, 0.78f)
        quadFullscreen()
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private var skyQuad = 0

    private fun quadFullscreen() {
        if (skyQuad == 0) {
            val buffer = java.nio.ByteBuffer.allocateDirect(8 * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
            buffer.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            skyQuad = ids[0]
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyQuad)
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 32, buffer, GLES20.GL_STATIC_DRAW)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyQuad)
        val loc = GLES20.glGetAttribLocation(sky, "aPos")
        GLES20.glEnableVertexAttribArray(loc)
        GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 8, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(loc)
        // Client-side vertex arrays are used everywhere else, so unbind the VBO.
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun uploadColor(location: Int, color: Int) {
        GLES20.glUniform3f(
            location,
            ((color shr 16) and 0xFF) / 255f,
            ((color shr 8) and 0xFF) / 255f,
            (color and 0xFF) / 255f,
        )
    }

    private fun drawSolid(
        mesh: Mesh,
        model: FloatArray,
        viewProjection: FloatArray,
        eye: Vec3,
        theme: MapTheme,
        tint: Int = 0xFFFFFF,
        specular: Float = 0.25f,
        ambient: Float = 0.45f,
    ) {
        GLES20.glUseProgram(solid)
        GLES20.glUniformMatrix4fv(uSolidMvp, 1, false, Mat4.multiply(viewProjection, model), 0)
        GLES20.glUniformMatrix4fv(uSolidModel, 1, false, model, 0)
        GLES20.glUniform3f(uSolidLight, LIGHT.x, LIGHT.y, LIGHT.z)
        GLES20.glUniform3f(uSolidEye, eye.x, eye.y, eye.z)
        uploadColor(uSolidTint, tint)
        GLES20.glUniform1f(uSolidAmbient, ambient)
        GLES20.glUniform1f(uSolidSpecular, specular)
        uploadColor(uSolidFogColor, theme.waterDeep)
        GLES20.glUniform1f(uSolidFogDensity, 0.006f)
        mesh.bind(aSolidPos, aSolidNormal, aSolidColor)
        mesh.draw()
    }

    private fun drawWater(theme: MapTheme, viewProjection: FloatArray, eye: Vec3, time: Float) {
        GLES20.glUseProgram(water)
        GLES20.glUniformMatrix4fv(uWaterMvp, 1, false, Mat4.multiply(viewProjection, identity), 0)
        GLES20.glUniformMatrix4fv(uWaterModel, 1, false, identity, 0)
        GLES20.glUniform1f(uWaterTime, time)
        GLES20.glUniform3f(uWaterEye, eye.x, eye.y, eye.z)
        uploadColor(uWaterDeep, theme.waterDeep)
        uploadColor(uWaterShallow, theme.waterTop)
        uploadColor(uWaterFoam, theme.foam)
        waterMesh!!.bind(aWaterPos, aWaterNormal, aWaterColor)
        waterMesh!!.draw()
    }

    private fun drawAimPreview(session: GameSession, viewProjection: FloatArray, theme: MapTheme) {
        val arc = session.previewArc(18)
        for (p in arc) {
            drawSolid(
                sphere!!,
                Mat4.multiply(Mat4.translation(p.x, p.y, p.z), Mat4.scale(0.08f, 0.08f, 0.08f)),
                viewProjection, camera.eye, theme, tint = 0xFFFFFF, ambient = 0.9f,
            )
        }
    }

    // ---- diver -------------------------------------------------------------------------

    private data class Look(
        val skin: Int, val suit: Int, val shorts: Int, val hair: Int, val accent: Int,
        val limbRadius: Float, val torsoRadius: Float,
    )

    private fun look(spec: DiverSpec): Look = when (spec.id) {
        DiverId.ROOKIE -> Look(0xFFCF9E, 0xFF6B57, 0x243447, 0x3A2418, 0x58E0F0, 0.058f, 0.16f)
        DiverId.BODYBUILDER -> Look(0xE0A574, 0xB33A3A, 0x2C3444, 0x1A1410, 0xFFD7A8, 0.075f, 0.20f)
        DiverId.NINJA -> Look(0xE8B98C, 0x232C40, 0x182031, 0x111722, 0xE63B3B, 0.052f, 0.15f)
        DiverId.PENGUIN -> Look(0x2A2F36, 0x23262C, 0x23262C, 0x0E1013, 0xFF9E2C, 0.070f, 0.19f)
    }

    private fun drawDiver(session: GameSession, viewProjection: FloatArray, theme: MapTheme, time: Float) {
        val raw = session.currentPose()
        val centre = raw.centre
        val pose = kr.leejimin.flipdiving.core.Pose3(
            centre + (raw.head - centre) * VISUAL_SCALE, centre + (raw.neck - centre) * VISUAL_SCALE, centre + (raw.pelvis - centre) * VISUAL_SCALE,
            centre + (raw.shoulderL - centre) * VISUAL_SCALE, centre + (raw.elbowL - centre) * VISUAL_SCALE, centre + (raw.handL - centre) * VISUAL_SCALE,
            centre + (raw.shoulderR - centre) * VISUAL_SCALE, centre + (raw.elbowR - centre) * VISUAL_SCALE, centre + (raw.handR - centre) * VISUAL_SCALE,
            centre + (raw.kneeL - centre) * VISUAL_SCALE, centre + (raw.footL - centre) * VISUAL_SCALE,
            centre + (raw.kneeR - centre) * VISUAL_SCALE, centre + (raw.footR - centre) * VISUAL_SCALE,
            raw.scale * VISUAL_SCALE,
        )
        val spec = session.spec
        val l = look(spec)
        val eye = camera.eye
        val scale = pose.scale

        fun part(a: Vec3, b: Vec3, radius: Float, tint: Int) {
            drawSolid(capsule!!, Mat4.segment(a, b, radius * scale), viewProjection, eye, theme, tint = tint, specular = 0.3f)
        }
        fun ball(pos: Vec3, radius: Float, tint: Int) {
            drawSolid(
                sphere!!,
                Mat4.multiply(Mat4.translation(pos.x, pos.y, pos.z), Mat4.scale(radius * scale, radius * scale, radius * scale)),
                viewProjection, eye, theme, tint = tint, specular = 0.3f,
            )
        }

        // suit torso and hips
        part(pose.neck, pose.pelvis, l.torsoRadius, l.suit)
        ball(pose.pelvis, l.torsoRadius * 0.9f, l.shorts)
        // arms
        part(pose.shoulderL, pose.elbowL, l.limbRadius, l.skin)
        part(pose.elbowL, pose.handL, l.limbRadius * 0.85f, l.skin)
        part(pose.shoulderR, pose.elbowR, l.limbRadius, l.skin)
        part(pose.elbowR, pose.handR, l.limbRadius * 0.85f, l.skin)
        ball(pose.handL, l.limbRadius * 1.05f, l.skin)
        ball(pose.handR, l.limbRadius * 1.05f, l.skin)
        // legs
        part(pose.pelvis, pose.kneeL, l.limbRadius * 1.3f, l.shorts)
        part(pose.kneeL, pose.footL, l.limbRadius * 1.1f, l.skin)
        part(pose.pelvis, pose.kneeR, l.limbRadius * 1.3f, l.shorts)
        part(pose.kneeR, pose.footR, l.limbRadius * 1.1f, l.skin)
        ball(pose.footL, l.limbRadius * 1.1f, l.accent)
        ball(pose.footR, l.limbRadius * 1.1f, l.accent)
        // neck + head
        part(pose.neck, pose.head, l.limbRadius * 0.9f, l.skin)
        ball(pose.head, 0.16f, l.skin)

        when (spec.id) {
            DiverId.PENGUIN -> {
                // white belly and beak
                val belly = pose.centre + (pose.head - pose.pelvis).normalized() * 0.05f + Vec3(0f, 0f, 0.12f)
                ball(belly, 0.14f, 0xFFFFFF)
                ball(pose.head + Vec3(0.14f, -0.02f, 0f), 0.05f, 0xFF9E2C)
            }
            DiverId.NINJA -> {
                ball(pose.head + Vec3(-0.02f, 0.06f, 0f), 0.155f, l.suit)
                // headband tails
                val tail = pose.head + Vec3(-0.2f, 0.03f, 0.16f)
                part(pose.head + Vec3(-0.05f, 0.05f, 0.1f), tail, 0.02f, l.accent)
            }
            else -> {
                // hair cap + goggles
                ball(pose.head + Vec3(-0.02f, 0.07f, 0f), 0.13f, l.hair)
                ball(pose.head + Vec3(0.1f, 0.02f, 0f), 0.05f, l.accent)
            }
        }
        // goggles band for the swimsuit divers
        if (spec.id != DiverId.PENGUIN) {
            part(pose.head + Vec3(0.02f, 0.02f, -0.15f), pose.head + Vec3(0.02f, 0.02f, 0.15f), 0.018f, 0x16394D)
        }
    }

    // ---- particles ---------------------------------------------------------------------

    private fun drawParticles(particles: FloatArray, viewProjection: FloatArray) {
        val count = particles.size / 8
        if (count <= 0) return
        if (particleBuffer == null || particleBuffer!!.capacity() < particles.size) {
            particleBuffer = java.nio.ByteBuffer.allocateDirect(particles.size * 4)
                .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
        }
        val buffer = particleBuffer!!
        buffer.position(0)
        buffer.put(particles, 0, particles.size)
        buffer.position(0)

        GLES20.glUseProgram(points)
        GLES20.glUniformMatrix4fv(uPointMvp, 1, false, viewProjection, 0)
        GLES20.glUniform1f(uPointScale, height / (2f * kotlin.math.tan(Math.toRadians(29.0)).toFloat()))
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glDepthMask(false)
        val stride = 8 * 4
        buffer.position(0)
        GLES20.glVertexAttribPointer(aPointPos, 3, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(aPointPos)
        buffer.position(3)
        GLES20.glVertexAttribPointer(aPointColor, 3, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(aPointColor)
        buffer.position(6)
        GLES20.glVertexAttribPointer(aPointSize, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(aPointSize)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)
        GLES20.glDepthMask(true)
        GLES20.glDisableVertexAttribArray(aPointPos)
        GLES20.glDisableVertexAttribArray(aPointColor)
        GLES20.glDisableVertexAttribArray(aPointSize)
    }

    companion object {
        const val VISUAL_SCALE = 1.25f
        val LIGHT = Vec3(-0.35f, 0.85f, 0.4f).normalized()

        private const val SOLID_VERTEX = """
            uniform mat4 uMvp;
            uniform mat4 uModel;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying vec3 vWorld;
            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vWorld = world.xyz;
                vNormal = mat3(uModel) * aNormal;
                vColor = aColor;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val SOLID_FRAGMENT = """
            precision mediump float;
            uniform vec3 uLightDir;
            uniform vec3 uEye;
            uniform vec3 uTint;
            uniform float uAmbient;
            uniform float uSpecular;
            uniform vec3 uFogColor;
            uniform float uFogDensity;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying vec3 vWorld;
            void main() {
                vec3 n = normalize(vNormal);
                float diff = max(dot(n, uLightDir), 0.0);
                vec3 viewDir = normalize(uEye - vWorld);
                vec3 halfV = normalize(uLightDir + viewDir);
                float spec = pow(max(dot(n, halfV), 0.0), 42.0) * uSpecular;
                vec3 color = vColor * uTint * (uAmbient + 0.9 * diff) + vec3(spec);
                float dist = length(uEye - vWorld);
                float fog = clamp(1.0 - exp(-uFogDensity * dist), 0.0, 0.75);
                gl_FragColor = vec4(mix(color, uFogColor, fog), 1.0);
            }
        """

        private const val WATER_VERTEX = """
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform float uTime;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            varying vec3 vWorld;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying float vCrest;
            void main() {
                vec3 p = aPos;
                float w1 = sin(p.x * 0.55 + uTime * 1.15) * 0.17;
                float w2 = sin(p.z * 0.72 - uTime * 0.9) * 0.11;
                float w3 = sin((p.x + p.z) * 0.31 + uTime * 0.65) * 0.13;
                p.y += w1 + w2 + w3;
                vCrest = w1 + w2 + w3;
                vNormal = normalize(vec3(-cos(p.x * 0.55 + uTime * 1.15) * 0.10, 1.0, -cos(p.z * 0.72 - uTime * 0.9) * 0.08));
                vec4 world = uModel * vec4(p, 1.0);
                vWorld = world.xyz;
                vColor = aColor;
                gl_Position = uMvp * vec4(p, 1.0);
            }
        """

        private const val WATER_FRAGMENT = """
            precision mediump float;
            uniform vec3 uEye;
            uniform vec3 uDeep;
            uniform vec3 uShallow;
            uniform vec3 uFoam;
            varying vec3 vWorld;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying float vCrest;
            void main() {
                vec3 n = normalize(vNormal);
                vec3 viewDir = normalize(uEye - vWorld);
                float fres = pow(1.0 - max(dot(n, viewDir), 0.0), 3.0);
                float dist = length(uEye - vWorld);
                vec3 base = mix(uShallow, uDeep, clamp(dist / 70.0, 0.0, 1.0)) * vColor;
                vec3 lightDir = normalize(vec3(-0.35, 0.85, 0.4));
                vec3 halfV = normalize(lightDir + viewDir);
                float spec = pow(max(dot(n, halfV), 0.0), 120.0);
                float foam = smoothstep(0.24, 0.34, vCrest) * 0.5;
                vec3 color = mix(base, vec3(1.0), fres * 0.25);
                color = mix(color, uFoam, foam);
                color += vec3(spec) * 0.9;
                gl_FragColor = vec4(color, 1.0);
            }
        """

        private const val SKY_VERTEX = """
            attribute vec2 aPos;
            varying vec2 vPos;
            void main() {
                vPos = aPos;
                gl_Position = vec4(aPos, 0.999, 1.0);
            }
        """

        private const val SKY_FRAGMENT = """
            precision mediump float;
            uniform vec3 uTop;
            uniform vec3 uBottom;
            uniform vec3 uSun;
            uniform vec3 uHaze;
            uniform vec2 uSunScreen;
            varying vec2 vPos;
            void main() {
                float t = clamp(vPos.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 color = mix(uHaze, uTop, pow(t, 0.85));
                float horizon = smoothstep(0.35, 0.55, t);
                color = mix(uBottom, color, horizon);
                vec2 d = (vPos * 0.5 + 0.5) - uSunScreen;
                d.x *= 1.6;
                float r = length(d);
                float glow = smoothstep(0.30, 0.0, r);
                color += uSun * glow * 0.55;
                color = mix(color, uSun, smoothstep(0.055, 0.0, r));
                gl_FragColor = vec4(color, 1.0);
            }
        """

        private const val POINT_VERTEX = """
            uniform mat4 uMvp;
            uniform float uScale;
            attribute vec3 aPos;
            attribute vec3 aColor;
            attribute vec2 aSize;
            varying vec3 vColor;
            varying float vAlpha;
            void main() {
                vColor = aColor;
                vAlpha = aSize.y;
                vec4 pos = uMvp * vec4(aPos, 1.0);
                gl_Position = pos;
                gl_PointSize = clamp(aSize.x * uScale / max(pos.w, 0.1), 1.0, 64.0);
            }
        """

        private const val POINT_FRAGMENT = """
            precision mediump float;
            varying vec3 vColor;
            varying float vAlpha;
            void main() {
                vec2 d = gl_PointCoord - vec2(0.5);
                float r = length(d);
                if (r > 0.5) discard;
                float edge = smoothstep(0.5, 0.35, r);
                gl_FragColor = vec4(vColor, edge * vAlpha);
            }
        """
    }
}
