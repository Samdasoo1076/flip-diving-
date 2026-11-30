package kr.leejimin.flipdiving

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kr.leejimin.flipdiving.core.DiverId
import kr.leejimin.flipdiving.core.DiverSpec
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.MapId
import kr.leejimin.flipdiving.core.MapTheme
import kr.leejimin.flipdiving.core.PlatformKind
import kr.leejimin.flipdiving.core.Pose
import kr.leejimin.flipdiving.core.StageStep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    var maxLife: Float,
    var radius: Float,
    var color: Int,
    var gravity: Float = -9f,
    var drag: Float = 1.4f,
)

class Floater(
    var x: Float,
    var y: Float,
    var text: String,
    var life: Float,
    var maxLife: Float,
    var color: Int,
    var size: Float,
)

/** Screen-space camera: world metres -> pixels. The waterline sits at a fixed screen height. */
class Camera(val width: Float, val height: Float, val zoneCenter: Float, stepHeight: Float) {
    val waterY = height * 0.74f
    val visibleWidth = max(13.5f, 1.3f * (zoneCenter + 4.2f))
    /** The landing zone sits at ~76% of the screen so the buoys and the cliff both stay visible. */
    val centerX = zoneCenter - 0.27f * visibleWidth
    var scale = width / visibleWidth

    init {
        val allowed = waterY - height * 0.06f
        val needed = stepHeight + 2.4f
        if (needed * scale > allowed) scale = allowed / needed
    }

    fun sx(x: Float): Float = width / 2f + (x - centerX) * scale
    fun sy(y: Float): Float = waterY - y * scale
    fun m(value: Float): Float = value * scale
}

/**
 * Draws sky, terrain, water, buoys, coins and the articulated diver. The static parts of each
 * stage are cached in a bitmap; water, coins and the diver animate every frame.
 */
class WorldRenderer(private val density: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private var cache: Bitmap? = null
    private var cacheKey = ""
    private var cacheWidth = 0
    private var cacheHeight = 0

    fun clearCache() {
        cache?.recycle()
        cache = null
        cacheKey = ""
    }

    fun draw(
        canvas: Canvas,
        session: GameSession,
        time: Float,
        particles: List<Particle>,
        floaters: List<Floater>,
        showTrajectory: Boolean,
    ) {
        val cam = Camera(canvas.width.toFloat(), canvas.height.toFloat(), session.zoneCenter, session.step.height)
        drawBackground(canvas, session, cam)
        drawBirds(canvas, cam, time)
        drawWater(canvas, session.map.theme, cam, time)
        drawBuoys(canvas, session, cam, time)
        drawCoins(canvas, session, cam, time)
        if (showTrajectory) drawTrajectory(canvas, session, cam)
        drawDiverShadow(canvas, session, cam)
        drawSplash(canvas, session, cam)
        drawDiver(canvas, session.currentPose(), session.spec, cam, time)
        drawParticles(canvas, particles, cam)
        drawFloaters(canvas, floaters, cam)
    }

    // ---- static background ------------------------------------------------------------

    private fun drawBackground(canvas: Canvas, session: GameSession, cam: Camera) {
        val key = "${session.map.id.key}:${session.stepIndex}:${canvas.width}x${canvas.height}"
        if (cache == null || cacheKey != key || cacheWidth != canvas.width || cacheHeight != canvas.height) {
            cache?.recycle()
            cache = Bitmap.createBitmap(canvas.width, canvas.height, Bitmap.Config.ARGB_8888)
            cacheKey = key
            cacheWidth = canvas.width
            cacheHeight = canvas.height
            val c = Canvas(cache!!)
            paintStatic(c, session, cam)
        }
        canvas.drawBitmap(cache!!, 0f, 0f, null)
    }

    private fun paintStatic(canvas: Canvas, session: GameSession, cam: Camera) {
        val theme = session.map.theme
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()

        fill.shader = LinearGradient(0f, 0f, 0f, h * 0.8f, theme.skyTop, theme.skyBottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h * 0.82f, fill)
        fill.shader = null

        // Sun and its glow
        val sunX = w * 0.76f
        val sunY = h * 0.13f
        fill.shader = RadialGradient(
            sunX, sunY, w * 0.34f,
            intArrayOf(withAlpha(theme.sun, 120), withAlpha(theme.sun, 0)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(sunX, sunY, w * 0.34f, fill)
        fill.shader = null
        fill.color = theme.sun
        canvas.drawCircle(sunX, sunY, w * 0.075f, fill)

        // Clouds
        val random = java.util.Random(session.map.id.ordinal * 31L + 5)
        fill.color = withAlpha(0xFFFFFFFF.toInt(), 130)
        for (i in 0 until 7) {
            val cx = random.nextFloat() * w
            val cy = h * (0.08f + random.nextFloat() * 0.3f)
            val cw = w * (0.1f + random.nextFloat() * 0.16f)
            val chh = cw * 0.30f
            canvas.drawOval(RectF(cx - cw / 2, cy - chh / 2, cx + cw / 2, cy + chh / 2), fill)
            canvas.drawOval(RectF(cx - cw * 0.3f, cy - chh * 0.9f, cx + cw * 0.35f, cy + chh * 0.4f), fill)
        }

        drawHorizon(canvas, session, cam, theme)
        if (session.map.id != MapId.TRAMPOLINE) drawSailboat(canvas, cam, theme)

        when (session.map.id) {
            MapId.CLIFF -> drawCliff(canvas, cam, session.step, theme)
            MapId.TREE -> drawTree(canvas, cam, session.step, theme)
            MapId.CASTLE -> drawCastle(canvas, cam, session.step, theme)
            MapId.TRAMPOLINE -> drawTrampoline(canvas, cam, session.step, theme)
        }
        drawHeightSign(canvas, cam, session.step, theme)
    }

    private fun drawHorizon(canvas: Canvas, session: GameSession, cam: Camera, theme: MapTheme) {
        val w = canvas.width.toFloat()
        val baseY = cam.sy(0f)
        val farColor = withAlpha(mix(theme.rockMid, theme.haze, 0.45f), 180)
        val nearColor = withAlpha(mix(theme.rockMid, theme.skyBottom, 0.25f), 220)

        val far = Path()
        far.moveTo(0f, baseY)
        var x = 0f
        val points = 9
        for (i in 0..points) {
            x = w * i / points
            val yy = baseY - cam.m(1.4f) - cam.m(1.1f) * (0.4f + 0.6f * abs(sin(i * 1.7f + session.map.id.ordinal)))
            far.lineTo(x, yy)
        }
        far.lineTo(w, baseY)
        far.close()
        fill.color = farColor
        canvas.drawPath(far, fill)

        val near = Path()
        near.moveTo(0f, baseY)
        for (i in 0..points) {
            x = w * i / points
            val yy = baseY - cam.m(0.7f) - cam.m(0.7f) * (0.3f + 0.7f * abs(cos(i * 2.3f + 1f)))
            near.lineTo(x, yy)
        }
        near.lineTo(w, baseY)
        near.close()
        fill.color = nearColor
        canvas.drawPath(near, fill)
    }

    private fun drawCliff(canvas: Canvas, cam: Camera, step: StageStep, theme: MapTheme) {
        val edge = cam.sx(0f)
        val top = cam.sy(step.height)
        val left = cam.sx(-46f)
        val bottom = canvas.height.toFloat() + 10f
        val rock = Path()
        rock.moveTo(left, bottom)
        rock.lineTo(left, top + cam.m(1.6f))
        var px = left
        while (px < edge - cam.m(0.4f)) {
            px += cam.m(2.2f)
            rock.lineTo(px, top + cam.m(0.15f) * sin(px * 0.01f))
        }
        rock.lineTo(edge - cam.m(0.5f), top)
        rock.lineTo(edge, top + cam.m(0.55f))
        rock.lineTo(edge - cam.m(0.7f), top + cam.m(3.2f))
        rock.lineTo(edge - cam.m(0.2f), bottom)
        rock.close()
        fill.color = theme.rockMid
        canvas.drawPath(rock, fill)

        // lit top face
        fill.color = theme.rockLight
        val lit = Path()
        lit.moveTo(left, top + cam.m(1.6f))
        lit.lineTo(edge - cam.m(0.6f), top)
        lit.lineTo(edge - cam.m(0.1f), top + cam.m(0.5f))
        lit.lineTo(edge - cam.m(1.0f), top + cam.m(2.2f))
        lit.close()
        canvas.drawPath(lit, fill)

        // strata
        line.color = withAlpha(theme.rockDark, 150)
        line.strokeWidth = cam.m(0.09f).coerceAtLeast(2f)
        for (i in 1..6) {
            val y = top + cam.m(1.2f + i * 2.1f)
            val path = Path()
            path.moveTo(left, y)
            var sx = left
            while (sx < edge - cam.m(0.8f)) {
                sx += cam.m(3.4f)
                path.lineTo(sx, y + cam.m(0.25f) * sin(sx * 0.012f + i))
            }
            canvas.drawPath(path, line)
        }

        // grass lip
        fill.color = theme.foliage
        val grass = Path()
        grass.moveTo(left, top + cam.m(1.65f))
        grass.lineTo(edge - cam.m(0.6f), top)
        grass.lineTo(edge, top + cam.m(0.6f))
        grass.lineTo(edge - cam.m(0.8f), top + cam.m(1.7f))
        grass.close()
        canvas.drawPath(grass, fill)
        fill.color = mix(theme.foliage, Color.WHITE, 0.22f)
        canvas.drawRect(RectF(left, top + cam.m(1.45f), edge - cam.m(0.55f), top + cam.m(1.75f)), fill)

        // tufts
        line.color = withAlpha(theme.foliage, 220)
        line.strokeWidth = cam.m(0.05f).coerceAtLeast(2f)
        var gx = left + cam.m(2f)
        while (gx < edge - cam.m(1.2f)) {
            val gy = top + cam.m(0.9f + 0.5f * sin(gx * 0.02f))
            canvas.drawLine(gx, gy, gx + cam.m(0.18f), gy - cam.m(0.4f), line)
            canvas.drawLine(gx + cam.m(0.35f), gy, gx + cam.m(0.5f), gy - cam.m(0.3f), line)
            gx += cam.m(1.5f)
        }
    }

    private fun drawTree(canvas: Canvas, cam: Camera, step: StageStep, theme: MapTheme) {
        val edge = cam.sx(0f)
        val top = cam.sy(step.height)
        val left = cam.sx(-14f)
        val bottom = canvas.height.toFloat() + 10f
        val trunkLeft = cam.sx(-4.4f)

        // canopy behind
        fill.color = withAlpha(theme.foliage, 230)
        val random = java.util.Random(7)
        for (i in 0 until 16) {
            val cx = trunkLeft - cam.m(1.5f) + random.nextFloat() * cam.m(7f)
            val cy = top - cam.m(3.5f) - random.nextFloat() * cam.m(4.5f)
            canvas.drawCircle(cx, cy, cam.m(1.3f + random.nextFloat() * 1.4f), fill)
        }

        // roots
        fill.color = theme.rockDark
        val rootL = Path()
        rootL.moveTo(trunkLeft, bottom - cam.m(6f))
        rootL.lineTo(trunkLeft - cam.m(4.5f), bottom)
        rootL.lineTo(trunkLeft + cam.m(1.5f), bottom)
        rootL.close()
        canvas.drawPath(rootL, fill)
        val rootR = Path()
        rootR.moveTo(edge, bottom - cam.m(5f))
        rootR.lineTo(edge + cam.m(4f), bottom)
        rootR.lineTo(edge - cam.m(1.2f), bottom)
        rootR.close()
        canvas.drawPath(rootR, fill)

        // tapered trunk
        fill.color = theme.rockMid
        val trunk = Path()
        trunk.moveTo(trunkLeft, top)
        trunk.lineTo(edge, top)
        trunk.lineTo(edge + cam.m(0.7f), bottom)
        trunk.lineTo(trunkLeft - cam.m(1.8f), bottom)
        trunk.close()
        canvas.drawPath(trunk, fill)
        fill.color = theme.rockLight
        val highlight = Path()
        highlight.moveTo(trunkLeft, top)
        highlight.lineTo(trunkLeft + cam.m(1.3f), top)
        highlight.lineTo(trunkLeft - cam.m(0.2f), bottom)
        highlight.lineTo(trunkLeft - cam.m(1.5f), bottom)
        highlight.close()
        canvas.drawPath(highlight, fill)
        line.color = withAlpha(theme.rockDark, 170)
        line.strokeWidth = cam.m(0.08f).coerceAtLeast(2f)
        var by = top + cam.m(2f)
        while (by < bottom) {
            canvas.drawArc(RectF(trunkLeft + cam.m(0.4f), by, trunkLeft + cam.m(2.6f), by + cam.m(1.1f)), 200f, 140f, false, line)
            canvas.drawArc(RectF(trunkLeft + cam.m(1.8f), by + cam.m(0.8f), trunkLeft + cam.m(4.2f), by + cam.m(1.9f)), 210f, 130f, false, line)
            by += cam.m(3.4f)
        }

        // branch platform + moss
        fill.color = theme.foliage
        val branch = Path()
        branch.moveTo(trunkLeft - cam.m(0.4f), top + cam.m(1.4f))
        branch.lineTo(edge, top)
        branch.lineTo(edge, top + cam.m(1.1f))
        branch.lineTo(trunkLeft - cam.m(0.4f), top + cam.m(2.3f))
        branch.close()
        canvas.drawPath(branch, fill)
        fill.color = mix(theme.foliage, Color.WHITE, 0.2f)
        canvas.drawRect(RectF(trunkLeft - cam.m(0.3f), top + cam.m(0.55f), edge, top + cam.m(1.15f)), fill)

        // hanging vines
        line.color = withAlpha(theme.foliage, 200)
        line.strokeWidth = cam.m(0.06f).coerceAtLeast(2f)
        for (i in 0 until 5) {
            val vx = left + cam.m(2f + i * 2.2f)
            val vy = top - cam.m(0.4f + (i % 3) * 0.5f)
            canvas.drawLine(vx, vy, vx + cam.m(0.4f) * sin(i * 1.7f), vy - cam.m(2.4f), line)
        }
    }

    private fun drawCastle(canvas: Canvas, cam: Camera, step: StageStep, theme: MapTheme) {
        val edge = cam.sx(0f)
        val top = cam.sy(step.height)
        val left = cam.sx(-7.5f)
        val bottom = canvas.height.toFloat() + 10f

        fill.color = theme.rockMid
        canvas.drawRect(RectF(left, top, edge, bottom), fill)
        // stone blocks
        line.color = withAlpha(theme.rockDark, 140)
        line.strokeWidth = cam.m(0.05f).coerceAtLeast(1.5f)
        var row = 0
        var y = top + cam.m(1f)
        while (y < bottom) {
            canvas.drawLine(left, y, edge, y, line)
            var bx = left + if (row % 2 == 0) 0f else cam.m(1.3f)
            while (bx < edge) {
                canvas.drawLine(bx, y, bx, (y + cam.m(1.6f)).coerceAtMost(bottom), line)
                bx += cam.m(2.6f)
            }
            y += cam.m(1.6f)
            row++
        }
        // battlements
        fill.color = theme.rockLight
        canvas.drawRect(RectF(left, top, edge, top + cam.m(0.7f)), fill)
        var mx = left
        while (mx < edge - cam.m(0.4f)) {
            canvas.drawRect(RectF(mx, top - cam.m(0.8f), mx + cam.m(0.9f), top + cam.m(0.2f)), fill)
            mx += cam.m(1.7f)
        }
        // arched window
        fill.color = withAlpha(theme.rockDark, 220)
        val winW = cam.m(1.2f)
        val winH = cam.m(2.2f)
        canvas.drawRect(RectF(left + cam.m(1.6f), top + cam.m(3f), left + cam.m(1.6f) + winW, top + cam.m(3f) + winH), fill)
        canvas.drawCircle(left + cam.m(1.6f) + winW / 2, top + cam.m(3f), winW / 2, fill)
        // second window on the visible right side
        fill.color = withAlpha(theme.rockDark, 190)
        val win2L = edge - cam.m(2.6f)
        val win2T = top + cam.m(2.4f)
        canvas.drawRect(RectF(win2L, win2T, win2L + cam.m(1.1f), win2T + cam.m(2.0f)), fill)
        canvas.drawCircle(win2L + cam.m(0.55f), win2T, cam.m(0.55f), fill)

        // flag on the visible corner
        val poleX = edge - cam.m(1.7f)
        line.color = 0xFF3B2C22.toInt()
        line.strokeWidth = cam.m(0.07f).coerceAtLeast(2f)
        canvas.drawLine(poleX, top - cam.m(0.8f), poleX, top - cam.m(4.6f), line)
        val flag = Path()
        flag.moveTo(poleX, top - cam.m(4.6f))
        flag.lineTo(poleX + cam.m(1.8f), top - cam.m(4.1f))
        flag.lineTo(poleX, top - cam.m(3.5f))
        flag.close()
        fill.color = theme.accent
        canvas.drawPath(flag, fill)
    }

    private fun drawTrampoline(canvas: Canvas, cam: Camera, step: StageStep, theme: MapTheme) {
        val edge = cam.sx(0f)
        val top = cam.sy(step.height)
        val left = cam.sx(-9f)
        val bottom = canvas.height.toFloat() + 10f

        // pool deck
        fill.color = theme.rockLight
        canvas.drawRect(RectF(left, top, edge, bottom), fill)
        fill.color = theme.rockMid
        canvas.drawRect(RectF(left, top, edge, top + cam.m(0.9f)), fill)

        // deck tiles
        line.color = withAlpha(theme.rockDark, 90)
        line.strokeWidth = cam.m(0.04f).coerceAtLeast(1f)
        var tx = left
        while (tx < edge) {
            canvas.drawLine(tx, top + cam.m(0.9f), tx, bottom, line)
            tx += cam.m(1.6f)
        }

        // trampoline frame and bed
        val frameL = cam.sx(-2.8f)
        val frameR = edge + cam.m(0.15f)
        fill.color = 0xFF22303C.toInt()
        canvas.drawRoundRect(RectF(frameL, top - cam.m(1.35f), frameR, top + cam.m(0.1f)), cam.m(0.2f), cam.m(0.2f), fill)
        fill.color = 0xFF1B5E8C.toInt()
        canvas.drawRoundRect(RectF(frameL + cam.m(0.2f), top - cam.m(1.15f), frameR - cam.m(0.2f), top - cam.m(0.25f)), cam.m(0.15f), cam.m(0.15f), fill)
        line.color = 0xFF8FD7F2.toInt()
        line.strokeWidth = cam.m(0.05f).coerceAtLeast(1.5f)
        var sx = frameL + cam.m(0.4f)
        while (sx < frameR - cam.m(0.3f)) {
            canvas.drawLine(sx, top - cam.m(1.15f), sx + cam.m(0.5f), top - cam.m(0.25f), line)
            canvas.drawLine(sx + cam.m(0.5f), top - cam.m(1.15f), sx, top - cam.m(0.25f), line)
            sx += cam.m(0.85f)
        }
        // springs
        line.color = theme.accent
        line.strokeWidth = cam.m(0.08f).coerceAtLeast(2f)
        var springX = frameL
        while (springX < frameR - cam.m(0.2f)) {
            canvas.drawLine(springX, top, springX, top + cam.m(0.6f), line)
            springX += cam.m(0.5f)
        }
        // ladder
        line.color = theme.rockDark
        line.strokeWidth = cam.m(0.07f).coerceAtLeast(2f)
        val ladX = cam.sx(-4.2f)
        canvas.drawLine(ladX, top + cam.m(0.9f), ladX, top + cam.m(5.5f), line)
        canvas.drawLine(ladX + cam.m(0.8f), top + cam.m(0.9f), ladX + cam.m(0.8f), top + cam.m(5.5f), line)
        for (i in 0 until 5) {
            val ly = top + cam.m(1.4f + i * 0.9f)
            canvas.drawLine(ladX, ly, ladX + cam.m(0.8f), ly, line)
        }
    }

    private fun drawHeightSign(canvas: Canvas, cam: Camera, step: StageStep, theme: MapTheme) {
        val x = cam.sx(-2.4f)
        val base = cam.sy(step.height)
        line.color = withAlpha(0xFF2B2B2B.toInt(), 220)
        line.strokeWidth = cam.m(0.08f).coerceAtLeast(2f)
        canvas.drawLine(x, base, x, base - cam.m(2.2f), line)
        val board = RectF(x - cam.m(0.9f), base - cam.m(3.1f), x + cam.m(1.6f), base - cam.m(2.1f))
        fill.color = withAlpha(0xFFFFFFFF.toInt(), 235)
        canvas.drawRoundRect(board, cam.m(0.15f), cam.m(0.15f), fill)
        text.color = 0xFF23303C.toInt()
        text.textSize = cam.m(0.55f)
        canvas.drawText("${step.height.toInt()}m", board.centerX(), board.centerY() + cam.m(0.2f), text)
    }

    // ---- animated water ---------------------------------------------------------------

    private fun drawWater(canvas: Canvas, theme: MapTheme, cam: Camera, time: Float) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val surface = cam.sy(0f)

        fill.shader = LinearGradient(0f, surface, 0f, h, theme.waterTop, theme.waterDeep, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, surface, w, h, fill)
        fill.shader = null

        // rolling bands
        for (band in 0 until 3) {
            val path = Path()
            val amp = cam.m(0.16f + band * 0.05f)
            val yBase = surface + cam.m(0.15f) + band * cam.m(0.5f)
            path.moveTo(0f, yBase)
            var x = 0f
            while (x <= w) {
                val wave = sin((x / w) * 9.5f + time * (1.1f + band * 0.4f) + band * 2f) * amp
                path.lineTo(x, yBase + wave)
                x += w / 48f
            }
            line.color = when (band) {
                0 -> withAlpha(theme.foam, 200)
                1 -> withAlpha(theme.foam, 90)
                else -> withAlpha(theme.waterDeep, 110)
            }
            line.strokeWidth = if (band == 0) cam.m(0.10f).coerceAtLeast(2f) else cam.m(0.07f).coerceAtLeast(1.5f)
            canvas.drawPath(path, line)
        }

        // horizon foam
        fill.color = withAlpha(theme.foam, 70)
        canvas.drawRect(0f, surface, w, surface + cam.m(0.22f), fill)

        // sparkles
        fill.color = withAlpha(0xFFFFFFFF.toInt(), 90)
        for (i in 0 until 26) {
            val sx = (w * ((i * 0.137f + time * 0.02f) % 1f))
            val sy = surface + cam.m(0.6f) + (h - surface) * ((i * 0.31f) % 0.9f)
            val r = cam.m(0.05f + 0.03f * ((i % 3)))
            if ((i + (time * 2).toInt()) % 3 == 0) canvas.drawCircle(sx, sy, r, fill)
        }
    }

    private fun drawBuoys(canvas: Canvas, session: GameSession, cam: Camera, time: Float) {
        val surface = cam.sy(0f)
        val left = session.zoneCenter - session.zoneHalf
        val right = session.zoneCenter + session.zoneHalf

        // glowing landing gate
        fill.color = withAlpha(0xFF8CF3FF.toInt(), 34)
        canvas.drawRect(
            RectF(cam.sx(left), surface - cam.m(0.05f), cam.sx(right), surface + cam.m(0.5f)), fill,
        )
        line.color = withAlpha(0xFFFFE082.toInt(), 110)
        line.strokeWidth = cam.m(0.06f).coerceAtLeast(2f)
        val rope = Path()
        rope.moveTo(cam.sx(left), surface - cam.m(0.35f))
        rope.quadTo(cam.sx(session.zoneCenter), surface + cam.m(0.22f), cam.sx(right), surface - cam.m(0.35f))
        canvas.drawPath(rope, line)

        drawBuoy(canvas, cam.sx(left), surface, cam, time, session.map.id.ordinal)
        drawBuoy(canvas, cam.sx(right), surface, cam, time, session.map.id.ordinal + 3)
    }

    private fun drawBuoy(canvas: Canvas, x: Float, surface: Float, cam: Camera, time: Float, seed: Int) {
        val bob = sin(time * 2.2f + seed) * cam.m(0.07f)
        val r = cam.m(0.42f)
        val cy = surface - r * 0.5f + bob
        fill.color = 0xFFE63B3B.toInt()
        canvas.drawCircle(x, cy, r, fill)
        fill.color = 0xFFFFFFFF.toInt()
        canvas.save()
        canvas.clipRect(x - r, cy - r, x + r, cy + r * 0.1f)
        canvas.drawRect(x - r, cy - r, x + r, cy + r, fill)
        canvas.restore()
        fill.color = 0xFF9E2222.toInt()
        canvas.drawRect(x - r * 0.08f, cy - r, x + r * 0.08f, cy + r, fill)
        fill.color = withAlpha(0xFFFFFFFF.toInt(), 120)
        canvas.drawCircle(x - r * 0.35f, cy - r * 0.4f, r * 0.22f, fill)
        // little flag pole
        line.color = 0xFF3A3A3A.toInt()
        line.strokeWidth = cam.m(0.05f).coerceAtLeast(1.5f)
        canvas.drawLine(x, cy - r, x, cy - r * 1.9f, line)
        val flag = Path()
        flag.moveTo(x, cy - r * 1.9f)
        flag.lineTo(x + r * 0.85f, cy - r * 1.65f)
        flag.lineTo(x, cy - r * 1.4f)
        flag.close()
        fill.color = 0xFFFFC94D.toInt()
        canvas.drawPath(flag, fill)
    }

    private fun drawBirds(canvas: Canvas, cam: Camera, time: Float) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        line.color = withAlpha(0xFF1E3A4B.toInt(), 150)
        line.strokeWidth = cam.m(0.06f).coerceAtLeast(2f)
        for (i in 0 until 5) {
            val x = w * ((0.08f + 0.19f * i + time * 0.004f) % 1f)
            val y = h * (0.09f + 0.045f * (i % 3)) + sin(time * 0.6f + i) * cam.m(0.25f)
            val size = cam.m(0.28f + 0.06f * (i % 3))
            canvas.drawLine(x - size, y, x, y - size * 0.5f, line)
            canvas.drawLine(x, y - size * 0.5f, x + size, y, line)
            canvas.drawLine(x - size * 0.55f, y + size * 0.15f, x + size * 0.55f, y + size * 0.15f, line)
        }
    }

    private fun drawSailboat(canvas: Canvas, cam: Camera, theme: MapTheme) {
        val w = canvas.width.toFloat()
        val x = w * 0.63f
        val y = cam.sy(0f) - cam.m(0.15f)
        val hull = Path()
        hull.moveTo(x - cam.m(0.9f), y)
        hull.lineTo(x + cam.m(0.9f), y)
        hull.lineTo(x + cam.m(0.55f), y + cam.m(0.32f))
        hull.lineTo(x - cam.m(0.55f), y + cam.m(0.32f))
        hull.close()
        fill.color = withAlpha(0xFFFFFFFF.toInt(), 225)
        canvas.drawPath(hull, fill)
        fill.color = withAlpha(0xFFFFFFFF.toInt(), 235)
        val sail = Path()
        sail.moveTo(x, y - cam.m(2.2f))
        sail.lineTo(x + cam.m(1.15f), y - cam.m(0.2f))
        sail.lineTo(x, y - cam.m(0.2f))
        sail.close()
        canvas.drawPath(sail, fill)
        val sail2 = Path()
        sail2.moveTo(x - cam.m(0.15f), y - cam.m(1.9f))
        sail2.lineTo(x - cam.m(0.15f), y - cam.m(0.2f))
        sail2.lineTo(x - cam.m(1.0f), y - cam.m(0.2f))
        sail2.close()
        canvas.drawPath(sail2, fill)
        line.color = withAlpha(theme.rockDark, 160)
        line.strokeWidth = cam.m(0.05f).coerceAtLeast(1.5f)
        canvas.drawLine(x, y - cam.m(2.2f), x, y, line)
    }

    private fun drawCoins(canvas: Canvas, session: GameSession, cam: Camera, time: Float) {
        for (coin in session.coins) {
            if (coin.taken) continue
            val x = cam.sx(coin.pos.x)
            val y = cam.sy(coin.pos.y) + sin(time * 3f + coin.pos.x) * cam.m(0.08f)
            val r = cam.m(0.28f)
            val squeeze = 0.55f + 0.45f * abs(cos(time * 2.4f + coin.pos.x * 0.8f))
            canvas.save()
            canvas.scale(squeeze, 1f, x, y)
            fill.color = 0xFFB57A0F.toInt()
            canvas.drawCircle(x, y, r, fill)
            fill.color = 0xFFFFD75E.toInt()
            canvas.drawCircle(x, y, r * 0.82f, fill)
            fill.color = withAlpha(0xFFFFFFFF.toInt(), 170)
            canvas.drawCircle(x - r * 0.28f, y - r * 0.3f, r * 0.24f, fill)
            text.color = 0xFF8A5A00.toInt()
            text.textSize = r * 1.05f
            canvas.drawText("C", x, y + r * 0.36f, text)
            canvas.restore()
        }
    }

    private fun drawTrajectory(canvas: Canvas, session: GameSession, cam: Camera) {
        val points = session.previewArc(26)
        fill.color = withAlpha(0xFFFFFFFF.toInt(), 210)
        for (i in points.indices) {
            val p = points[i]
            val radius = cam.m(0.055f) * (1f - i * 0.02f)
            if (radius > 0.5f) canvas.drawCircle(cam.sx(p.x), cam.sy(p.y), radius, fill)
        }
        val last = points.lastOrNull() ?: return
        val target = cam.sx(last.x)
        val good = abs(last.x - session.zoneCenter) <= session.zoneHalf
        line.color = if (good) 0xFF6BFFA0.toInt() else 0xFFFF7A8A.toInt()
        line.strokeWidth = cam.m(0.07f).coerceAtLeast(2f)
        canvas.drawCircle(target, cam.sy(0f) - cam.m(0.1f), cam.m(0.45f), line)
    }

    private fun drawDiverShadow(canvas: Canvas, session: GameSession, cam: Camera) {
        val x = cam.sx(session.diverPos.x)
        val height = session.diverPos.y
        val alpha = (140 - height * 3f).toInt().coerceIn(20, 140)
        val rx = cam.m(0.55f)
        fill.color = withAlpha(0xFF04202E.toInt(), alpha)
        canvas.drawOval(RectF(x - rx, cam.sy(0f) - rx * 0.25f, x + rx, cam.sy(0f) + rx * 0.25f), fill)
    }

    private fun drawSplash(canvas: Canvas, session: GameSession, cam: Camera) {
        if (session.splashAge > 1.4f) return
        val t = session.splashAge
        val x = cam.sx(session.splashX)
        val strength = session.splashStrength
        for (i in 0 until 3) {
            val ringT = (t - i * 0.12f)
            if (ringT < 0f) continue
            val r = cam.m((0.4f + ringT * 2.6f) * strength)
            line.color = withAlpha(0xFFFFFFFF.toInt(), (150 * (1f - ringT / 1.2f)).toInt().coerceIn(0, 255))
            line.strokeWidth = cam.m(0.12f).coerceAtLeast(2f) * (1f - ringT / 1.4f).coerceAtLeast(0.3f)
            canvas.drawOval(RectF(x - r, cam.sy(0f) - r * 0.32f, x + r, cam.sy(0f) + r * 0.32f), line)
        }
    }

    // ---- diver -------------------------------------------------------------------------

    private fun drawDiver(canvas: Canvas, pose: Pose, spec: DiverSpec, cam: Camera, time: Float) {
        val look = lookFor(spec.id)
        val k = cam.scale * pose.scale * 1.75f
        fun p(v: kr.leejimin.flipdiving.core.Vec2) = Pair(cam.sx(v.x), cam.sy(v.y))
        fun len(a: Float) = a * k

        val head = p(pose.head)
        val neck = p(pose.neck)
        val pelvis = p(pose.pelvis)
        val elbowL = p(pose.elbowL); val handL = p(pose.handL)
        val elbowR = p(pose.elbowR); val handR = p(pose.handR)
        val kneeL = p(pose.kneeL); val footL = p(pose.footL)
        val kneeR = p(pose.kneeR); val footR = p(pose.footR)

        val limbWidth = when (spec.id) {
            DiverId.BODYBUILDER -> len(0.15f)
            DiverId.NINJA -> len(0.10f)
            else -> len(0.125f)
        }
        val legWidth = limbWidth * 1.35f
        val torsoWidth = limbWidth * 2.5f

        fun stroke(a: Pair<Float, Float>, b: Pair<Float, Float>, width: Float, color: Int, outline: Boolean = true) {
            if (outline) {
                line.color = look.outline
                line.strokeWidth = width + len(0.055f)
                canvas.drawLine(a.first, a.second, b.first, b.second, line)
            }
            line.color = color
            line.strokeWidth = width
            canvas.drawLine(a.first, a.second, b.first, b.second, line)
        }

        // Back arm
        stroke(elbowR, handR, limbWidth * 0.85f, look.skin)
        stroke(neck, elbowR, limbWidth, look.skin)
        // Legs
        stroke(kneeL, footL, legWidth * 0.8f, look.legs)
        stroke(pelvis, kneeL, legWidth, look.legs)
        stroke(kneeR, footR, legWidth * 0.8f, look.legs)
        stroke(pelvis, kneeR, legWidth, look.legs)
        // Torso
        stroke(neck, pelvis, torsoWidth, look.suit)
        stroke(Pair(neck.first, neck.second + len(0.02f)), pelvis, torsoWidth * 0.55f, look.suitLight)
        // Front arm
        stroke(neck, elbowL, limbWidth, look.skin)
        stroke(elbowL, handL, limbWidth * 0.85f, look.skin)

        // Feet / flippers
        fill.color = look.accent
        canvas.drawCircle(footL.first, footL.second, len(0.085f), fill)
        canvas.drawCircle(footR.first, footR.second, len(0.085f), fill)
        canvas.drawCircle(handL.first, handL.second, len(0.07f), fill)
        canvas.drawCircle(handR.first, handR.second, len(0.07f), fill)

        // Head
        val headR = len(0.175f)
        fill.color = look.outline
        canvas.drawCircle(head.first, head.second, headR + len(0.022f), fill)
        fill.color = look.skin
        canvas.drawCircle(head.first, head.second, headR, fill)

        when (spec.id) {
            DiverId.PENGUIN -> {
                fill.color = 0xFFFFFFFF.toInt()
                canvas.drawOval(
                    RectF(head.first - headR * 0.7f, head.second - headR * 0.6f, head.first + headR * 0.9f, head.second + headR * 1.0f),
                    fill,
                )
                fill.color = 0xFFFF9E2C.toInt()
                val beak = Path()
                beak.moveTo(head.first + headR * 0.85f, head.second - headR * 0.1f)
                beak.lineTo(head.first + headR * 1.7f, head.second + headR * 0.12f)
                beak.lineTo(head.first + headR * 0.85f, head.second + headR * 0.35f)
                beak.close()
                canvas.drawPath(beak, fill)
                fill.color = 0xFF1B1B1B.toInt()
                canvas.drawCircle(head.first + headR * 0.35f, head.second - headR * 0.15f, headR * 0.16f, fill)
            }
            DiverId.NINJA -> {
                fill.color = 0xFF1B2436.toInt()
                canvas.drawArc(
                    RectF(head.first - headR, head.second - headR * 1.1f, head.first + headR, head.second + headR * 0.4f),
                    180f, 180f, true, fill,
                )
                fill.color = 0xFF2E3B56.toInt()
                canvas.drawRect(
                    RectF(head.first - headR, head.second + headR * 0.05f, head.first + headR, head.second + headR * 1.0f),
                    fill,
                )
                line.color = 0xFFE63B3B.toInt()
                line.strokeWidth = len(0.06f)
                canvas.drawLine(head.first - headR * 1.1f, head.second - headR * 0.3f, head.first + headR * 1.1f, head.second - headR * 0.3f, line)
                val tail = Path()
                tail.moveTo(head.first - headR, head.second - headR * 0.35f)
                tail.lineTo(head.first - headR * (1.9f + 0.2f * sin(time * 8f)), head.second - headR * (0.6f + 0.3f * sin(time * 9f)))
                tail.lineTo(head.first - headR, head.second + headR * 0.1f)
                tail.close()
                fill.color = 0xFFE63B3B.toInt()
                canvas.drawPath(tail, fill)
                fill.color = 0xFFFFFFFF.toInt()
                fill.color = 0xFFFFFFFF.toInt()
                canvas.drawCircle(head.first + headR * 0.4f, head.second - headR * 0.12f, headR * 0.18f, fill)
                fill.color = 0xFF202020.toInt()
                canvas.drawCircle(head.first + headR * 0.4f, head.second - headR * 0.12f, headR * 0.09f, fill)
            }
            else -> {
                // hair cap
                fill.color = look.hair
                canvas.drawArc(
                    RectF(head.first - headR, head.second - headR * 1.05f, head.first + headR, head.second + headR * 0.55f),
                    180f, 180f, true, fill,
                )
                // goggles
                line.color = 0xFF16394D.toInt()
                line.strokeWidth = len(0.075f)
                canvas.drawLine(head.first - headR * 0.95f, head.second - headR * 0.22f, head.first + headR * 0.95f, head.second - headR * 0.22f, line)
                line.color = 0xFF58E0F0.toInt()
                line.strokeWidth = len(0.05f)
                canvas.drawLine(head.first - headR * 0.9f, head.second - headR * 0.22f, head.first + headR * 0.9f, head.second - headR * 0.22f, line)
                fill.color = 0xFF10222E.toInt()
                canvas.drawCircle(head.first + headR * 0.38f, head.second - headR * 0.05f, headR * 0.11f, fill)
            }
        }
    }

    private data class Look(
        val skin: Int,
        val suit: Int,
        val suitLight: Int,
        val legs: Int,
        val hair: Int,
        val accent: Int,
        val outline: Int,
    )

    private fun lookFor(id: DiverId): Look = when (id) {
        DiverId.ROOKIE -> Look(0xFFFFCF9E.toInt(), 0xFFFF6B57.toInt(), 0xFFFF8C79.toInt(), 0xFF243447.toInt(), 0xFF3A2418.toInt(), 0xFFFFE0B2.toInt(), 0xFF16283A.toInt())
        DiverId.BODYBUILDER -> Look(0xFFE0A574.toInt(), 0xFFB33A3A.toInt(), 0xFFD14E4E.toInt(), 0xFF2C3444.toInt(), 0xFF1A1410.toInt(), 0xFFFFD7A8.toInt(), 0xFF16283A.toInt())
        DiverId.NINJA -> Look(0xFFE8B98C.toInt(), 0xFF232C40.toInt(), 0xFF33405C.toInt(), 0xFF182031.toInt(), 0xFF111722.toInt(), 0xFFE8B98C.toInt(), 0xFF0C1420.toInt())
        DiverId.PENGUIN -> Look(0xFF2A2F36.toInt(), 0xFF23262C.toInt(), 0xFF33383F.toInt(), 0xFF23262C.toInt(), 0xFF0E1013.toInt(), 0xFFFF9E2C.toInt(), 0xFF101317.toInt())
    }

    // ---- particles --------------------------------------------------------------------

    private fun drawParticles(canvas: Canvas, particles: List<Particle>, cam: Camera) {
        for (particle in particles) {
            val alpha = (255 * (particle.life / particle.maxLife)).toInt().coerceIn(0, 255)
            fill.color = withAlpha(particle.color, alpha)
            canvas.drawCircle(cam.sx(particle.x), cam.sy(particle.y), cam.m(particle.radius), fill)
        }
    }

    private fun drawFloaters(canvas: Canvas, floaters: List<Floater>, cam: Camera) {
        for (floater in floaters) {
            val t = 1f - floater.life / floater.maxLife
            val alpha = (255 * (1f - t * t)).toInt().coerceIn(0, 255)
            text.color = withAlpha(floater.color, alpha)
            text.textSize = cam.m(floater.size) * (1f + 0.25f * (1f - t).coerceAtLeast(0f))
            canvas.drawText(floater.text, cam.sx(floater.x), cam.sy(floater.y) - cam.m(t * 2.2f), text)
        }
    }

    companion object {
        fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

        fun mix(a: Int, b: Int, t: Float): Int {
            val ar = (a shr 16) and 0xFF
            val ag = (a shr 8) and 0xFF
            val ab = a and 0xFF
            val br = (b shr 16) and 0xFF
            val bg = (b shr 8) and 0xFF
            val bb = b and 0xFF
            val r = (ar + (br - ar) * t).toInt()
            val g = (ag + (bg - ag) * t).toInt()
            val bl = (ab + (bb - ab) * t).toInt()
            return (a and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or bl
        }

        fun shade(color: Int, factor: Float): Int {
            val r = (((color shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
            val g = (((color shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
            val b = ((color and 0xFF) * factor).toInt().coerceIn(0, 255)
            return (color and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }

        fun angleOf(v: kr.leejimin.flipdiving.core.Vec2): Float = Math.atan2(v.y.toDouble(), v.x.toDouble()).toFloat()
    }
}
