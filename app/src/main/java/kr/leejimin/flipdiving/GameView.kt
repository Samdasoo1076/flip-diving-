package kr.leejimin.flipdiving

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kr.leejimin.flipdiving.core.DiverId
import kr.leejimin.flipdiving.core.Divers
import kr.leejimin.flipdiving.core.GameEvent
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.MapId
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Phase
import kr.leejimin.flipdiving.core.Prize
import kr.leejimin.flipdiving.core.Progress
import kr.leejimin.flipdiving.core.Rng
import kr.leejimin.flipdiving.core.SpinMachine
import kr.leejimin.flipdiving.core.TrickKind
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class Hot(val id: String, val rect: RectF)

class Particle3(
    var x: Float, var y: Float, var z: Float,
    var vx: Float, var vy: Float, var vz: Float,
    var life: Float, var maxLife: Float,
    var size: Float, var color: Int,
    var gravity: Float = -13f, var drag: Float = 0.9f,
)

/**
 * Hosts the 3D scene (GLSurfaceView) and the 2D HUD (a transparent Canvas view) and owns all the
 * game state, input and persistence.
 */
class GameView(context: Context) : FrameLayout(context) {

    enum class Screen { MENU, PLAY, DIVERS, MAPS, SPIN, SETTINGS, HOWTO }

    private val store = ProgressStore(context)
    internal var progress: Progress = store.load()
    internal var screen: Screen = Screen.MENU
    internal var session: GameSession? = null
    private var backdrop: GameSession = GameSession(progress, Maps.of(progress.selectedMap), Divers.of(progress.selectedDiver), 11L)
    internal var ui: Ui? = null
    internal val sfx = Sfx()
    internal val particles = ArrayList<Particle3>()
    internal val rng = Rng(System.currentTimeMillis())

    internal var time = 0f
    internal var paused = false
    internal var toast: String? = null
    internal var toastTimer = 0f
    internal var resetArmed = false
    internal var resetTimer = 0f

    internal var wheelAngle = 0f
    internal var wheelSpinning = false
    private var wheelStart = 0f
    private var wheelTarget = 0f
    private var wheelElapsed = 0f
    private val wheelDuration = 3.4f
    private var lastTickSector = -1
    internal var wheelPrize: Prize? = null
    internal var glFailure: String? = null

    private val lock = Any()
    private val gl: GameGLView
    private val hud: HudView
    private var lastTick = 0L
    private var lastPhase = Phase.READY
    private var finishingHandled = false

    private var touchDown = false
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    private var tickFailureReported = false
    private var particleBuffer = FloatArray(0)
    private var particleCount = 0

    private val ticker = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            var dt = (now - lastTick) / 1_000_000_000f
            lastTick = now
            if (dt > 0.05f) dt = 0.05f
            if (dt < 0f) dt = 0f
            try {
                synchronized(lock) { tick(dt) }
            } catch (error: Throwable) {
                if (!tickFailureReported) {
                    tickFailureReported = true
                    CrashLog.record(context, error)
                }
            }
            hud.invalidate()
            postOnAnimation(this)
        }
    }

    init {
        setWillNotDraw(true)
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = true
        sfx.enabled = progress.soundOn
        sfx.prepare()

        gl = GameGLView(context, this)
        hud = HudView(context)
        addView(gl, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(hud, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    // ---- lifecycle ---------------------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastTick = System.nanoTime()
        postOnAnimation(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun onPause() {
        if (screen == Screen.PLAY && session?.phase != Phase.FINISHED) paused = true
        gl.onPause()
        save()
    }

    fun onResume() {
        gl.onResume()
        lastTick = System.nanoTime()
    }

    fun onDestroy() {
        sfx.release()
    }

    fun handleBack(): Boolean {
        if (screen == Screen.PLAY) {
            val s = session
            if (s != null && s.phase != Phase.FINISHED && !paused) {
                paused = true
                s.release()
            } else if (paused) {
                paused = false
                screen = Screen.MENU
                save()
            } else {
                screen = Screen.MENU
                save()
            }
            return true
        }
        if (screen != Screen.MENU) {
            screen = Screen.MENU
            save()
            return true
        }
        return false
    }

    // ---- render data -------------------------------------------------------------------

    internal fun onGlFailure(error: Throwable) {
        glFailure = (error.message ?: error.toString()).take(180)
    }

    internal fun renderSession(): GameSession {
        val s = session
        return if (screen == Screen.PLAY && s != null) s else backdrop
    }

    internal fun particleData(): FloatArray {
        val size = particles.size * 8
        if (particleBuffer.size < size) particleBuffer = FloatArray(size)
        var i = 0
        for (p in particles) {
            val alpha = (p.life / p.maxLife).coerceIn(0f, 1f)
            particleBuffer[i++] = p.x
            particleBuffer[i++] = p.y
            particleBuffer[i++] = p.z
            particleBuffer[i++] = ((p.color shr 16) and 0xFF) / 255f
            particleBuffer[i++] = ((p.color shr 8) and 0xFF) / 255f
            particleBuffer[i++] = (p.color and 0xFF) / 255f
            particleBuffer[i++] = p.size
            particleBuffer[i++] = alpha
        }
        particleCount = particles.size
        return particleBuffer
    }

    // ---- update ------------------------------------------------------------------------

    private fun tick(dt: Float) {
        time += dt
        if (toastTimer > 0f) {
            toastTimer -= dt
            if (toastTimer <= 0f) toast = null
        }
        if (resetArmed) {
            resetTimer -= dt
            if (resetTimer <= 0f) resetArmed = false
        }
        val s = session
        if (screen == Screen.PLAY && s != null && !paused && s.phase != Phase.FINISHED) {
            s.update(dt)
            for (event in s.drainEvents()) handleEvent(event, s)
            if (s.phase == Phase.LANDED && lastPhase != Phase.LANDED) showLandingText(s)
            if (s.phase == Phase.FINISHED && lastPhase != Phase.FINISHED) {
                save()
                sfx.play(Sfx.FANFARE)
            }
            lastPhase = s.phase
        } else if (screen != Screen.PLAY) {
            backdrop.update(dt)
        }
        updateParticles(dt)
        updateWheel(dt)
    }

    private fun handleEvent(event: GameEvent, s: GameSession) {
        when (event) {
            GameEvent.Whoosh -> {
                sfx.play(Sfx.WHOOSH)
                val y = s.step.height
                repeat(12) {
                    particles += Particle3(
                        s.diverPos.x + rng.nextFloat() * 0.5f - 0.25f, y + rng.nextFloat() * 0.2f, rng.nextFloat() * 0.4f - 0.2f,
                        -rng.nextFloat() * 1.4f, 0.4f + rng.nextFloat(), 0f,
                        0.45f + rng.nextFloat() * 0.3f, 0.75f, 0.05f, 0xE8F6FF.toInt(), -2f, 2f,
                    )
                }
            }
            GameEvent.Splash -> {
                sfx.play(Sfx.SPLASH)
                spawnSplash(s.splashX, s.splashStrength)
            }
            GameEvent.Underwater -> {
                repeat(26) {
                    particles += Particle3(
                        s.splashX + rng.nextFloat() * 1.6f - 0.8f, -0.2f - rng.nextFloat() * 1.2f, rng.nextFloat() * 1.2f - 0.6f,
                        0f, 1.2f + rng.nextFloat() * 1.4f, 0f,
                        0.8f + rng.nextFloat() * 0.6f, 1.4f, 0.06f, 0xEAFBFF.toInt(), 1.2f, 1.2f,
                    )
                }
            }
            GameEvent.BellyFlop -> sfx.play(Sfx.FLOP)
            GameEvent.Perfect -> sfx.play(Sfx.FANFARE)
            GameEvent.Bounce -> sfx.play(Sfx.BOUNCE)
            GameEvent.CoinPickup -> {
                sfx.play(Sfx.COIN)
                repeat(7) {
                    particles += Particle3(
                        s.diverPos.x, s.diverPos.y, s.diverPos.z,
                        rng.nextFloat() * 2f - 1f, rng.nextFloat() * 2f, rng.nextFloat() * 2f - 1f,
                        0.4f, 0.4f, 0.08f, Palette.GOLD, -2f, 1f,
                    )
                }
            }
            GameEvent.Surface -> sfx.play(Sfx.SPLASH)
            GameEvent.Cheer, GameEvent.Land -> Unit
        }
    }

    private fun spawnSplash(x: Float, strength: Float) {
        val count = (52 * strength).toInt().coerceIn(20, 90)
        for (i in 0 until count) {
            val angle = (Math.PI * (0.1f + 0.8f * rng.nextFloat())).toFloat()
            val speed = (3.4f + rng.nextFloat() * 6.5f) * strength
            particles += Particle3(
                x + (rng.nextFloat() - 0.5f) * 1.6f, 0.1f + rng.nextFloat() * 0.3f, (rng.nextFloat() - 0.5f) * 1.8f,
                cos(angle) * speed * (if (rng.nextBoolean()) 1f else -1f) * 0.5f,
                sin(angle) * speed,
                (rng.nextFloat() - 0.5f) * 2f,
                0.9f + rng.nextFloat() * 0.7f, 1.6f,
                0.05f + rng.nextFloat() * 0.10f,
                if (rng.nextFloat() < 0.6f) 0xFFFFFF else 0xCFF6FF,
                -13f, 0.8f,
            )
        }
    }

    private fun showLandingText(s: GameSession) {
        val score = s.lastScore ?: return
        toast = "${score.quality.label}  +${score.total}"
        toastTimer = 1.8f
    }

    private fun updateParticles(dt: Float) {
        var i = 0
        while (i < particles.size) {
            val p = particles[i]
            p.life -= dt
            if (p.life <= 0f) {
                particles.removeAt(i)
                continue
            }
            p.vy += p.gravity * dt
            val drag = exp(-p.drag * dt)
            p.vx *= drag
            p.vz *= drag
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.z += p.vz * dt
            if (p.gravity < 0 && p.y < 0f && p.vy < 0f) {
                p.y = 0f
                p.vy *= -0.25f
                p.vx *= 0.6f
            }
            i++
        }
    }

    private fun updateWheel(dt: Float) {
        if (!wheelSpinning) return
        wheelElapsed += dt
        val t = (wheelElapsed / wheelDuration).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t) * (1f - t)
        wheelAngle = wheelStart + (wheelTarget - wheelStart) * eased
        val sector = (((-wheelAngle) % 360f + 360f) % 360f / 45f).toInt()
        if (sector != lastTickSector) {
            lastTickSector = sector
            sfx.play(Sfx.TICK)
        }
        if (t >= 1f) {
            wheelSpinning = false
            wheelPrize?.let { prize ->
                toast = when (prize) {
                    is Prize.Coins -> "${prize.amount} 코인 획득!"
                    Prize.Jackpot -> "잭팟! 1200 코인!"
                    else -> "${prize.label} 해금!"
                }
                toastTimer = 3f
                sfx.play(if (prize is Prize.Coins) Sfx.COIN else Sfx.UNLOCK)
            }
            save()
        }
    }

    // ---- input -------------------------------------------------------------------------

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDown = true
                moved = false
                downX = ev.x
                downY = ev.y
                synchronized(lock) { onDown(ev.x, ev.y) }
            }
            MotionEvent.ACTION_MOVE -> {
                val u = ui
                val threshold = (u?.px(30f) ?: 30f)
                if (abs(ev.x - downX) > threshold || abs(ev.y - downY) > threshold) moved = true
            }
            MotionEvent.ACTION_UP -> {
                if (touchDown) synchronized(lock) { onUp() }
                touchDown = false
            }
            MotionEvent.ACTION_CANCEL -> {
                touchDown = false
                synchronized(lock) { session?.release() }
            }
        }
        return true
    }

    private fun hots(): List<Hot> = when (screen) {
        Screen.MENU -> menuHots()
        Screen.DIVERS -> diverHots()
        Screen.MAPS -> mapHots()
        Screen.SPIN -> spinHots()
        Screen.SETTINGS -> settingsHots()
        Screen.HOWTO -> howtoHots()
        Screen.PLAY -> playHots()
    }

    private fun onDown(x: Float, y: Float) {
        if (screen == Screen.PLAY) {
            handlePlayDown(x, y)
            return
        }
        val hit = hots().lastOrNull { it.rect.contains(x, y) } ?: return
        when {
            hit.id == "back" -> {
                sfx.play(Sfx.CLICK)
                screen = Screen.MENU
                resetArmed = false
                refreshBackdrop()
                save()
            }
            hit.id == "play" -> startPlay()
            hit.id == "divers" -> { sfx.play(Sfx.CLICK); screen = Screen.DIVERS }
            hit.id == "maps" -> { sfx.play(Sfx.CLICK); screen = Screen.MAPS }
            hit.id == "spin" -> { sfx.play(Sfx.CLICK); screen = Screen.SPIN }
            hit.id == "settings" -> { sfx.play(Sfx.CLICK); screen = Screen.SETTINGS }
            hit.id == "howto" -> { sfx.play(Sfx.CLICK); screen = Screen.HOWTO }
            hit.id.startsWith("buyDiver:") -> {
                val id = DiverId.entries.firstOrNull { it.key == hit.id.substringAfter(':') } ?: return
                when (progress.buyDiver(id)) {
                    kr.leejimin.flipdiving.core.BuyResult.OK -> {
                        sfx.play(Sfx.UNLOCK)
                        toast = "${Divers.of(id).name} 해금!"
                        toastTimer = 2.2f
                        refreshBackdrop()
                    }
                    kr.leejimin.flipdiving.core.BuyResult.NOT_ENOUGH_COINS -> {
                        sfx.play(Sfx.CLICK)
                        toast = "코인이 부족해요"
                        toastTimer = 2f
                    }
                    else -> Unit
                }
                save()
            }
            hit.id.startsWith("pickDiver:") -> {
                val id = DiverId.entries.firstOrNull { it.key == hit.id.substringAfter(':') } ?: return
                if (progress.selectDiver(id)) {
                    sfx.play(Sfx.CLICK)
                    refreshBackdrop()
                }
                save()
            }
            hit.id.startsWith("buyMap:") -> {
                val id = MapId.entries.firstOrNull { it.key == hit.id.substringAfter(':') } ?: return
                when (progress.buyMap(id)) {
                    kr.leejimin.flipdiving.core.BuyResult.OK -> {
                        sfx.play(Sfx.UNLOCK)
                        toast = "${Maps.of(id).name} 해금!"
                        toastTimer = 2.2f
                        refreshBackdrop()
                    }
                    kr.leejimin.flipdiving.core.BuyResult.NOT_ENOUGH_COINS -> {
                        sfx.play(Sfx.CLICK)
                        toast = "코인이 부족해요"
                        toastTimer = 2f
                    }
                    else -> Unit
                }
                save()
            }
            hit.id.startsWith("pickMap:") -> {
                val id = MapId.entries.firstOrNull { it.key == hit.id.substringAfter(':') } ?: return
                if (progress.selectMap(id)) {
                    sfx.play(Sfx.CLICK)
                    refreshBackdrop()
                    gl.resetWorld()
                }
                save()
            }
            hit.id == "spinGo" -> spinWheel()
            hit.id == "sound" -> {
                progress.soundOn = !progress.soundOn
                sfx.enabled = progress.soundOn
                if (progress.soundOn) sfx.play(Sfx.CLICK)
                save()
            }
            hit.id == "reset" -> {
                if (resetArmed) {
                    progress.reset()
                    sfx.enabled = progress.soundOn
                    resetArmed = false
                    store.clear()
                    refreshBackdrop()
                    gl.resetWorld()
                    save()
                    toast = "진행을 초기화했어요"
                    toastTimer = 2.4f
                } else {
                    resetArmed = true
                    resetTimer = 3.5f
                    sfx.play(Sfx.CLICK)
                }
            }
        }
    }

    private fun handlePlayDown(x: Float, y: Float) {
        val s = session ?: return
        val u = ui ?: return
        if (s.phase == Phase.FINISHED) {
            val hit = playHots().lastOrNull { it.rect.contains(x, y) } ?: return
            when (hit.id) {
                "retry" -> { sfx.play(Sfx.CLICK); startPlay() }
                "menu" -> { sfx.play(Sfx.CLICK); screen = Screen.MENU; refreshBackdrop(); save() }
                "divers" -> { sfx.play(Sfx.CLICK); screen = Screen.DIVERS }
            }
            return
        }
        if (paused) {
            val hit = playHots().lastOrNull { it.rect.contains(x, y) } ?: return
            when (hit.id) {
                "resume" -> { paused = false; sfx.play(Sfx.CLICK) }
                "quit" -> {
                    paused = false
                    session?.abandonRun()
                    save()
                    sfx.play(Sfx.CLICK)
                }
            }
            return
        }
        if (!progress.tutorialSeen) {
            progress.tutorialSeen = true
            save()
            sfx.play(Sfx.CLICK)
            return
        }
        val trickHot = playHots().firstOrNull { it.id == "trick" }
        if (trickHot != null && trickHot.rect.contains(x, y)) {
            cycleTrick()
            return
        }
        if (x > width - u.px(120f) && y < u.px(200f)) {
            paused = true
            s.release()
            sfx.play(Sfx.CLICK)
            return
        }
        if (s.phase == Phase.READY || s.phase == Phase.FLYING) {
            s.press(x / width.toFloat())
        } else if (s.phase == Phase.LANDED) {
            s.skip()
        }
    }

    private fun onUp() {
        if (screen != Screen.PLAY || paused) return
        val s = session ?: return
        if (s.phase == Phase.AIMING || s.phase == Phase.FLYING) s.release()
    }

    // ---- actions ------------------------------------------------------------------------

    private fun startPlay() {
        val p = progress
        session = GameSession(p, p.mapSpec, p.diverSpec, System.nanoTime())
        lastPhase = Phase.READY
        finishingHandled = false
        paused = false
        screen = Screen.PLAY
        particles.clear()
        gl.resetWorld()
        sfx.play(Sfx.CLICK)
    }

    private fun refreshBackdrop() {
        backdrop = GameSession(progress, Maps.of(progress.selectedMap), Divers.of(progress.selectedDiver), 11L)
    }

    private fun cycleTrick() {
        val s = session ?: return
        val available = TrickKind.unlockedIn(progress.unlockedTricks)
        if (available.size <= 1) {
            toast = "스핀 머신에서 트릭을 해금하세요"
            toastTimer = 1.8f
            return
        }
        val index = available.indexOfFirst { it == s.trick }
        val next = available[(index + 1).mod(available.size)]
        if (s.selectTrick(next)) {
            sfx.play(Sfx.CLICK)
            toast = "트릭: ${next.label}"
            toastTimer = 1.4f
            save()
        }
    }

    private fun spinWheel() {
        if (wheelSpinning) return
        val result = SpinMachine.spin(progress, rng)
        if (result == null) {
            toast = "코인이 부족해요 (150 필요)"
            toastTimer = 2f
            sfx.play(Sfx.CLICK)
            return
        }
        wheelPrize = result.prize
        wheelStart = wheelAngle
        wheelElapsed = 0f
        lastTickSector = -1
        val targetMod = ((-result.slot * 45f) % 360f + 360f) % 360f
        val currentMod = ((wheelAngle % 360f) + 360f) % 360f
        var delta = targetMod - currentMod
        if (delta < 0) delta += 360f
        wheelTarget = wheelAngle + 360f * 5f + delta
        wheelSpinning = true
        save()
    }

    private fun save() {
        store.save(progress)
    }

    // ---- HUD ---------------------------------------------------------------------------

    private inner class HudView(context: Context) : View(context) {
        init {
            setWillNotDraw(false)
            isClickable = false
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            ui = Ui(w.toFloat(), h.toFloat(), resources.displayMetrics.density)
        }

        override fun onDraw(canvas: Canvas) {
            val u = ui ?: return
            synchronized(lock) {
                when (screen) {
                    Screen.MENU -> drawMenu(canvas, u)
                    Screen.DIVERS -> drawDivers(canvas, u)
                    Screen.MAPS -> drawMaps(canvas, u)
                    Screen.SPIN -> drawSpin(canvas, u)
                    Screen.SETTINGS -> drawSettings(canvas, u)
                    Screen.HOWTO -> drawHowto(canvas, u)
                    Screen.PLAY -> drawPlay(canvas, u)
                }
                glFailure?.let { message ->
                    val bar = RectF(0f, u.height * 0.5f - u.px(60f), u.width, u.height * 0.5f + u.px(60f))
                    u.rect(canvas, bar.left, bar.top, bar.right, bar.bottom, 0xCC5A1020.toInt())
                    u.text(canvas, "3D 렌더링 오류: $message", u.width / 2f, u.height * 0.5f, 22f, Palette.WHITE, Paint.Align.CENTER, u.bodyFace)
                }
            }
        }
    }

    private fun drawPlay(canvas: Canvas, u: Ui) {
        val s = session
        if (s == null) {
            screen = Screen.MENU
            return
        }
        if (s.phase == Phase.SUBMERGED) {
            u.rect(canvas, 0f, 0f, u.width, u.height, 0x55206FB0)
        }
        if (!progress.tutorialSeen) drawTutorial(canvas, u)
        drawHud(canvas, u, s)
        if (paused) drawPause(canvas, u)
        if (s.phase == Phase.FINISHED && !paused) drawResult(canvas, u, s)
    }

    private fun drawHud(canvas: Canvas, u: Ui, s: GameSession) {
        val w = u.width
        val h = u.height
        val scrim = android.graphics.LinearGradient(
            0f, 0f, 0f, u.px(280f),
            intArrayOf(0x99000000.toInt(), 0x00000000), floatArrayOf(0f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, u.px(280f), Paint().apply { shader = scrim })

        u.text(canvas, "SCORE", u.pad, u.px(66f), 26f, Palette.MUTED, Paint.Align.LEFT, u.titleFace, letterSpacing = 0.15f)
        u.text(canvas, String.format("%,d", s.runScore), u.pad, u.px(118f), 54f, Palette.WHITE, Paint.Align.LEFT, u.titleFace, shadow = true)
        u.chip(canvas, w - u.pad, u.px(76f), formatCoins(progress.coins), "coin")

        u.text(canvas, "${s.step.height.toInt()}m  ·  ${s.stepIndex + 1}/4", u.pad, u.px(162f), 30f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
        val cycleLabel = if (s.cycle > 0) "사이클 ${s.cycle + 1}  x${String.format("%.1f", 1f + 0.5f * s.cycle)}" else "사이클 1"
        u.text(canvas, cycleLabel, u.pad, u.px(198f), 26f, Palette.TEAL, Paint.Align.LEFT, u.bodyFace)

        if (s.flips > 0) {
            val pop = 1f + 0.15f * (1f - (s.phaseTimer * 6f).coerceAtMost(1f))
            canvas.save()
            canvas.scale(pop, pop, w / 2f, u.px(210f))
            u.text(canvas, "${s.flips}x FLIP", w / 2f, u.px(230f), 62f, Palette.GOLD, Paint.Align.CENTER, u.titleFace, shadow = true)
            canvas.restore()
        }

        // height meter
        val meterX = u.px(34f)
        val top = u.px(300f)
        val bottom = h * 0.66f
        u.line(canvas, meterX, top, meterX, bottom, 0x66FFFFFF, 4f)
        val maxHeight = Maps.of(s.map.id).steps.last().height + 4f
        val markerY = bottom - (bottom - top) * (s.heightAboveWater / maxHeight).coerceIn(0f, 1f)
        u.circle(canvas, meterX, markerY, u.px(7f), Palette.CORAL)
        u.text(canvas, "${s.heightAboveWater.toInt()}m", meterX + u.px(16f), markerY + u.px(7f), 22f, Palette.WHITE, Paint.Align.LEFT, u.bodyFace)

        // trick chip
        val trickRect = trickRect(u)
        u.round(canvas, trickRect, u.px(22f), 0xB3081A2B.toInt())
        u.roundStroke(canvas, trickRect, u.px(22f), 0x44FFFFFF, 2f)
        u.text(canvas, "트릭", trickRect.left + u.px(22f), trickRect.centerY() + u.px(9f), 24f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
        u.text(canvas, s.trick.label, trickRect.right - u.px(22f), trickRect.centerY() + u.px(10f), 28f, Palette.GOLD, Paint.Align.RIGHT, u.titleFace)

        // power gauge / hints
        if (s.phase == Phase.AIMING || s.phase == Phase.READY) {
            val barW = w * 0.56f
            val barH = u.px(16f)
            val left = (w - barW) / 2f
            val topBar = h * 0.855f
            val bg = RectF(left, topBar, left + barW, topBar + barH)
            u.round(canvas, bg, barH / 2, 0x66000000)
            val powerColor = WorldRendererMix.mix(Palette.TEAL, Palette.CORAL, s.power)
            val fillRect = RectF(left, topBar, left + barW * s.power, topBar + barH)
            if (fillRect.width() > 2f) u.round(canvas, fillRect, barH / 2, powerColor)
            u.roundStroke(canvas, bg, barH / 2, 0x88FFFFFF.toInt(), 2f)
            val label = if (s.phase == Phase.AIMING) "눌러서 파워 · 떼면 도약" else "화면을 꾹 눌러 시작"
            u.text(canvas, label, w / 2f, topBar - u.px(20f), 28f, Palette.WHITE, Paint.Align.CENTER, u.bodyFace, shadow = true)
        } else if (s.phase == Phase.FLYING) {
            val hint = if (s.tuck) "떼면 펴져요 · 회전 브레이크" else "꾹 누르면 몸을 말아 고속 회전!"
            u.text(canvas, hint, w / 2f, h * 0.87f, 30f, 0xCCFFFFFF.toInt(), Paint.Align.CENTER, u.bodyFace, shadow = true)
        } else if (s.phase == Phase.SUBMERGED) {
            u.text(canvas, "입수!", w / 2f, h * 0.87f, 34f, Palette.WHITE, Paint.Align.CENTER, u.titleFace, shadow = true)
        } else if (s.phase == Phase.LANDED) {
            u.text(canvas, "성공!  탭하면 다음 높이로", w / 2f, h * 0.87f, 30f, Palette.WHITE, Paint.Align.CENTER, u.bodyFace, shadow = true)
        }

        // pause
        val cx = w - u.px(62f)
        val cy = u.px(182f)
        u.circle(canvas, cx, cy, u.px(30f), 0x66000000)
        u.rect(canvas, cx - u.px(10f), cy - u.px(12f), cx - u.px(4f), cy + u.px(12f), Palette.WHITE)
        u.rect(canvas, cx + u.px(4f), cy - u.px(12f), cx + u.px(10f), cy + u.px(12f), Palette.WHITE)

        toast?.let { drawToast(canvas, u, it) }
    }

    private fun trickRect(u: Ui): RectF =
        RectF(u.pad, u.height - u.px(210f), u.pad + u.px(310f), u.height - u.px(140f))

    internal fun drawToast(canvas: Canvas, u: Ui, message: String) {
        val textW = u.textWidth(message, 32f, u.boldFace)
        val r = RectF(u.width / 2f - textW / 2f - u.px(34f), u.height * 0.72f - u.px(28f), u.width / 2f + textW / 2f + u.px(34f), u.height * 0.72f + u.px(28f))
        u.round(canvas, r, u.px(28f), 0xE6102030.toInt())
        u.roundStroke(canvas, r, u.px(28f), 0x44FFFFFF, 2f)
        u.text(canvas, message, u.width / 2f, r.centerY() + u.px(11f), 32f, Palette.WHITE, Paint.Align.CENTER, u.boldFace)
    }

    private fun drawTutorial(canvas: Canvas, u: Ui) {
        val w = u.width
        val h = u.height
        u.rect(canvas, 0f, 0f, w, h, 0xD9000A14.toInt())
        val panel = RectF(u.pad, h * 0.20f, w - u.pad, h * 0.80f)
        u.panel(canvas, panel, 40f, 0xF21A3149.toInt())
        u.text(canvas, "조작법", panel.centerX(), panel.top + u.px(76f), 44f, Palette.GOLD, Paint.Align.CENTER, u.titleFace)
        val lines = listOf(
            "1. 다이빙대에서 꾹 누르면 파워가 차요" to "점선 궤적을 보고 부표 사이로 떼면 도약!",
            "2. 공중에서 다시 꾹 누르면 몸을 말아 회전" to "관성이 줄어 초당 1.5바퀴 정도로 안정되게 돕니다",
            "3. 떼면 몸이 펴지며 회전이 천천히 감속" to "남은 회전을 보며 수직 입수 각도를 노려보세요",
            "4. 트릭 칩을 눌러 앞돌기·뒤돌기·게이너·폭탄" to "4개 높이를 모두 성공하면 부표가 좁아져요",
        )
        var y = panel.top + u.px(150f)
        for ((head, body) in lines) {
            u.text(canvas, head, panel.left + u.px(44f), y, 32f, Palette.WHITE, Paint.Align.LEFT, u.boldFace)
            y += u.px(38f)
            u.text(canvas, body, panel.left + u.px(44f), y, 27f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
            y += u.px(78f)
        }
        u.button(canvas, RectF(panel.left + u.px(60f), panel.bottom - u.px(110f), panel.right - u.px(60f), panel.bottom - u.px(30f)), "확인", Palette.CORAL, Palette.WHITE, 34f)
    }

    private fun drawPause(canvas: Canvas, u: Ui) {
        u.rect(canvas, 0f, 0f, u.width, u.height, 0xB3000A14.toInt())
        val panel = RectF(u.pad * 1.4f, u.height * 0.3f, u.width - u.pad * 1.4f, u.height * 0.66f)
        u.panel(canvas, panel)
        u.text(canvas, "일시정지", panel.centerX(), panel.top + u.px(84f), 46f, Palette.WHITE, Paint.Align.CENTER, u.titleFace)
        u.button(canvas, RectF(panel.left + u.px(50f), panel.top + u.px(140f), panel.right - u.px(50f), panel.top + u.px(240f)), "계속하기", Palette.TEAL, Palette.INK, 36f)
        u.button(canvas, RectF(panel.left + u.px(50f), panel.top + u.px(270f), panel.right - u.px(50f), panel.top + u.px(370f)), "그만하기", Palette.PANEL_LIGHT, Palette.WHITE, 34f)
    }

    private fun drawResult(canvas: Canvas, u: Ui, s: GameSession) {
        u.rect(canvas, 0f, 0f, u.width, u.height, 0xC0000A14.toInt())
        val panel = RectF(u.pad * 0.8f, u.height * 0.13f, u.width - u.pad * 0.8f, u.height * 0.9f)
        u.panel(canvas, panel, 40f, 0xF2172E47.toInt())
        u.text(canvas, if (s.newBest) "새 최고 기록!" else "라운드 종료", panel.centerX(), panel.top + u.px(66f), 42f, if (s.newBest) Palette.GOLD else Palette.WHITE, Paint.Align.CENTER, u.titleFace)
        u.text(canvas, String.format("%,d", s.runScore), panel.centerX(), panel.top + u.px(170f), 92f, Palette.WHITE, Paint.Align.CENTER, u.titleFace, shadow = true)
        u.text(canvas, "최고 ${String.format("%,d", progress.bestScore)} · ${s.cycle + 1}사이클 ${s.stepIndex + 1}단계", panel.centerX(), panel.top + u.px(216f), 27f, Palette.MUTED, Paint.Align.CENTER, u.bodyFace)

        val chips = listOf(
            "코인 +${s.runCoins}" to Palette.GOLD,
            "성공 ${s.entries.count { it.success }}회" to Palette.GREEN,
            "최다 ${s.maxFlips}회전" to Palette.TEAL,
        )
        var cx = panel.left + u.px(40f)
        for ((label, color) in chips) {
            val tw = u.textWidth(label, 27f, u.boldFace)
            val r = RectF(cx, panel.top + u.px(250f), cx + tw + u.px(40f), panel.top + u.px(302f))
            u.round(canvas, r, u.px(26f), 0x3322FFFFFF.toInt())
            u.text(canvas, label, r.centerX(), r.centerY() + u.px(9f), 27f, color, Paint.Align.CENTER, u.boldFace)
            cx = r.right + u.px(12f)
        }

        var y = panel.top + u.px(370f)
        u.text(canvas, "다이브 기록", panel.left + u.px(44f), y, 28f, Palette.MUTED, Paint.Align.LEFT, u.titleFace, letterSpacing = 0.08f)
        y += u.px(52f)
        val entries = s.entries.takeLast(4)
        for (entry in entries) {
            val color = if (entry.success) Palette.WHITE else Palette.RED
            u.text(canvas, "${entry.height.toInt()}m", panel.left + u.px(44f), y, 32f, Palette.WHITE, Paint.Align.LEFT, u.boldFace)
            u.text(canvas, entry.reason, panel.left + u.px(170f), y, 30f, color, Paint.Align.LEFT, u.bodyFace)
            u.text(canvas, if (entry.success) "+${entry.score.total}" else "실패", panel.right - u.px(44f), y, 32f, color, Paint.Align.RIGHT, u.boldFace)
            y += u.px(56f)
        }
        if (entries.isEmpty()) {
            u.text(canvas, "기록이 없어요", panel.left + u.px(44f), y, 28f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
        }

        val buttonY = panel.bottom - u.px(200f)
        u.button(canvas, RectF(panel.left + u.px(44f), buttonY, panel.right - u.px(44f), buttonY + u.px(92f)), "다시 하기", Palette.CORAL, Palette.WHITE, 40f)
        u.button(canvas, RectF(panel.left + u.px(44f), buttonY + u.px(112f), panel.centerX() - u.px(10f), buttonY + u.px(188f)), "메뉴", Palette.PANEL_LIGHT, Palette.WHITE, 30f)
        u.button(canvas, RectF(panel.centerX() + u.px(10f), buttonY + u.px(112f), panel.right - u.px(44f), buttonY + u.px(188f)), "다이버 교체", Palette.PANEL_LIGHT, Palette.WHITE, 30f)
    }

    // ---- hit areas ---------------------------------------------------------------------

    internal fun playHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        val s = session
        val list = ArrayList<Hot>()
        if (s != null && s.phase == Phase.FINISHED) {
            val panel = RectF(u.pad * 0.8f, h * 0.13f, w - u.pad * 0.8f, h * 0.9f)
            val buttonY = panel.bottom - u.px(200f)
            list += Hot("retry", RectF(panel.left + u.px(44f), buttonY, panel.right - u.px(44f), buttonY + u.px(92f)))
            list += Hot("menu", RectF(panel.left + u.px(44f), buttonY + u.px(112f), panel.centerX() - u.px(10f), buttonY + u.px(188f)))
            list += Hot("divers", RectF(panel.centerX() + u.px(10f), buttonY + u.px(112f), panel.right - u.px(44f), buttonY + u.px(188f)))
        } else if (paused) {
            val panel = RectF(u.pad * 1.4f, h * 0.3f, w - u.pad * 1.4f, h * 0.66f)
            list += Hot("resume", RectF(panel.left + u.px(50f), panel.top + u.px(140f), panel.right - u.px(50f), panel.top + u.px(240f)))
            list += Hot("quit", RectF(panel.left + u.px(50f), panel.top + u.px(270f), panel.right - u.px(50f), panel.top + u.px(370f)))
        } else {
            list += Hot("trick", trickRect(u))
        }
        return list
    }

    internal fun menuHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        val list = ArrayList<Hot>()
        list += Hot("play", RectF(w * 0.17f, h * 0.50f, w * 0.83f, h * 0.585f))
        val rowTop = h * 0.615f
        val rowBottom = rowTop + h * 0.085f
        val gap = w * 0.022f
        val cellW = (w * 0.9f - gap * 3f) / 4f
        for (i in 0 until 4) {
            val left = w * 0.05f + i * (cellW + gap)
            list += Hot(listOf("divers", "maps", "spin", "settings")[i], RectF(left, rowTop, left + cellW, rowBottom))
        }
        list += Hot("howto", RectF(w * 0.3f, h * 0.735f, w * 0.7f, h * 0.78f))
        return list
    }

    internal fun diverHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        val list = ArrayList<Hot>()
        list += Hot("back", RectF(0f, 0f, w * 0.16f, h * 0.1f))
        var top = h * 0.15f
        val cardH = h * 0.185f
        val gap = h * 0.012f
        for (spec in Divers.all) {
            val card = RectF(w * 0.05f, top, w * 0.95f, top + cardH)
            val owned = spec.id in progress.unlockedDivers
            val button = RectF(card.right - w * 0.26f, card.centerY() - h * 0.032f, card.right - w * 0.035f, card.centerY() + h * 0.032f)
            if (!owned) list += Hot("buyDiver:${spec.id.key}", button)
            else if (progress.selectedDiver != spec.id) list += Hot("pickDiver:${spec.id.key}", button)
            top += cardH + gap
        }
        return list
    }

    internal fun mapHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        val list = ArrayList<Hot>()
        list += Hot("back", RectF(0f, 0f, w * 0.16f, h * 0.1f))
        var top = h * 0.15f
        val cardH = h * 0.185f
        val gap = h * 0.012f
        for (map in Maps.all) {
            val card = RectF(w * 0.05f, top, w * 0.95f, top + cardH)
            val owned = map.id in progress.unlockedMaps
            val button = RectF(card.right - w * 0.26f, card.centerY() - h * 0.032f, card.right - w * 0.035f, card.centerY() + h * 0.032f)
            if (!owned) list += Hot("buyMap:${map.id.key}", button)
            else if (progress.selectedMap != map.id) list += Hot("pickMap:${map.id.key}", button)
            top += cardH + gap
        }
        return list
    }

    internal fun spinHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        return listOf(
            Hot("back", RectF(0f, 0f, w * 0.16f, h * 0.1f)),
            Hot("spinGo", RectF(w * 0.24f, h * 0.70f, w * 0.76f, h * 0.78f)),
        )
    }

    internal fun settingsHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        return listOf(
            Hot("back", RectF(0f, 0f, w * 0.16f, h * 0.1f)),
            Hot("sound", RectF(w * 0.05f, h * 0.2f, w * 0.95f, h * 0.28f)),
            Hot("howto", RectF(w * 0.05f, h * 0.30f, w * 0.95f, h * 0.38f)),
            Hot("reset", RectF(w * 0.05f, h * 0.40f, w * 0.95f, h * 0.48f)),
        )
    }

    internal fun howtoHots(): List<Hot> {
        val u = ui ?: return emptyList()
        return listOf(Hot("back", RectF(0f, 0f, u.width * 0.16f, u.height * 0.1f)))
    }

    internal fun formatCoins(value: Int): String = String.format("%,d", value)

    // ---- screens (Screens.kt) ----------------------------------------------------------

    internal fun drawMenu(canvas: Canvas, u: Ui) = drawMenuScreen(canvas, u)
    internal fun drawDivers(canvas: Canvas, u: Ui) = drawDiversScreen(canvas, u)
    internal fun drawMaps(canvas: Canvas, u: Ui) = drawMapsScreen(canvas, u)
    internal fun drawSpin(canvas: Canvas, u: Ui) = drawSpinScreen(canvas, u)
    internal fun drawSettings(canvas: Canvas, u: Ui) = drawSettingsScreen(canvas, u)
    internal fun drawHowto(canvas: Canvas, u: Ui) = drawHowtoScreen(canvas, u)
}

/** Small colour helpers used by the HUD. */
object WorldRendererMix {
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
}
