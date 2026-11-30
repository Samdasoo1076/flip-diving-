package kr.leejimin.flipdiving

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kr.leejimin.flipdiving.core.DiverId
import kr.leejimin.flipdiving.core.GameEvent
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.MapId
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Phase
import kr.leejimin.flipdiving.core.Prize
import kr.leejimin.flipdiving.core.Progress
import kr.leejimin.flipdiving.core.Rng
import kr.leejimin.flipdiving.core.SpinMachine
import kr.leejimin.flipdiving.core.Tricks
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class Hot(val id: String, val rect: RectF)

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    enum class Screen { MENU, PLAY, DIVERS, MAPS, SPIN, SETTINGS, HOWTO }

    private val store = ProgressStore(context)
    internal var progress: Progress = store.load()
    internal var screen: Screen = Screen.MENU
    internal var session: GameSession? = null
    internal var ui: Ui? = null
    internal val world = WorldRenderer(resources.displayMetrics.density)
    internal val sfx = Sfx()
    internal val particles = ArrayList<Particle>()
    internal val floaters = ArrayList<Floater>()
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

    private var thread: Thread? = null
    @Volatile private var running = false
    private var lastFrame = 0L
    private var lastPhase = Phase.READY
    private val lock = Any()

    private var touchDown = false
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = true
        sfx.enabled = progress.soundOn
        sfx.prepare()
    }

    // ---- surface lifecycle -------------------------------------------------------------

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        lastFrame = System.nanoTime()
        thread = Thread(this, "flip-render").also { it.start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        ui = Ui(width.toFloat(), height.toFloat(), resources.displayMetrics.density)
        world.clearCache()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        thread?.let {
            try {
                it.join(1200)
            } catch (ignored: InterruptedException) {
            }
        }
        thread = null
    }

    fun onPause() {
        if (screen == Screen.PLAY && session?.phase != Phase.FINISHED) paused = true
        save()
    }

    fun onDestroy() {
        sfx.release()
        world.clearCache()
    }

    override fun run() {
        while (running) {
            val now = System.nanoTime()
            var dt = (now - lastFrame) / 1_000_000_000f
            lastFrame = now
            if (dt > 0.05f) dt = 0.05f
            if (dt < 0f) dt = 0f
            try {
                synchronized(lock) { update(dt) }
            } catch (error: Throwable) {
                CrashLog.record(context, error)
            }
            val h = holder
            if (h.surface.isValid) {
                var canvas: Canvas? = null
                try {
                    canvas = h.lockCanvas()
                    if (canvas != null) synchronized(lock) { drawFrame(canvas) }
                } catch (error: Throwable) {
                    CrashLog.record(context, error)
                } finally {
                    if (canvas != null) try {
                        h.unlockCanvasAndPost(canvas)
                    } catch (ignored: Throwable) {
                    }
                }
            }
            val frame = 16L
            val spent = (System.nanoTime() - now) / 1_000_000L
            if (spent < frame) SystemClock.sleep(frame - spent)
        }
    }

    // ---- update ------------------------------------------------------------------------

    private fun update(dt: Float) {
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
        }
        updateParticles(dt)
        updateFloaters(dt)
        updateWheel(dt)
    }

    private fun handleEvent(event: GameEvent, s: GameSession) {
        when (event) {
            GameEvent.Whoosh -> {
                sfx.play(Sfx.WHOOSH)
                val x = s.diverPos.x
                val y = s.step.height
                repeat(10) {
                    particles += Particle(
                        x + rng.nextFloat() * 0.4f - 0.2f, y + rng.nextFloat() * 0.2f,
                        -rng.nextFloat() * 1.2f, 0.4f + rng.nextFloat(),
                        0.4f + rng.nextFloat() * 0.3f, 0.7f,
                        0.03f + rng.nextFloat() * 0.03f, 0xFFE8F6FF.toInt(), -2f, 2f,
                    )
                }
            }
            GameEvent.Splash -> {
                sfx.play(Sfx.SPLASH)
                spawnSplash(s.splashX, s.splashStrength)
            }
            GameEvent.BellyFlop -> sfx.play(Sfx.FLOP)
            GameEvent.Perfect -> sfx.play(Sfx.FANFARE)
            GameEvent.Bounce -> sfx.play(Sfx.BOUNCE)
            GameEvent.CoinPickup -> {
                sfx.play(Sfx.COIN)
                floaters += Floater(s.diverPos.x, s.diverPos.y + 0.5f, "+${s.coinValue}", 0.9f, 0.9f, Palette.GOLD, 0.55f)
                repeat(6) {
                    particles += Particle(
                        s.diverPos.x, s.diverPos.y, rng.nextFloat() * 2f - 1f, rng.nextFloat() * 2f,
                        0.35f, 0.35f, 0.05f, Palette.GOLD, -2f, 1f,
                    )
                }
            }
            GameEvent.Cheer, GameEvent.Land -> Unit
        }
    }

    private fun spawnSplash(x: Float, strength: Float) {
        val count = (46 * strength).toInt().coerceIn(18, 80)
        for (i in 0 until count) {
            val angle = (PI * (0.12f + 0.76f * rng.nextFloat())).toFloat()
            val speed = (3.2f + rng.nextFloat() * 6.2f) * strength
            val vx = cos(angle) * speed * (if (rng.nextBoolean()) 1f else -1f) * 0.55f
            val vy = sin(angle) * speed
            particles += Particle(
                x + (rng.nextFloat() - 0.5f) * 1.4f, 0.15f + rng.nextFloat() * 0.2f,
                vx, vy, 0.8f + rng.nextFloat() * 0.7f, 1.5f,
                0.05f + rng.nextFloat() * 0.10f,
                if (rng.nextFloat() < 0.6f) 0xFFFFFFFF.toInt() else 0xFFCFF6FF.toInt(),
                -13f, 0.8f,
            )
        }
    }

    private fun showLandingText(s: GameSession) {
        val score = s.lastScore ?: return
        val color = when (score.quality) {
            kr.leejimin.flipdiving.core.EntryQuality.PERFECT -> Palette.GOLD
            kr.leejimin.flipdiving.core.EntryQuality.GOOD -> Palette.GREEN
            else -> Palette.WHITE
        }
        floaters += Floater(s.splashX, 2.6f, score.quality.label, 1.6f, 1.6f, color, 1.1f)
        floaters += Floater(s.splashX, 1.9f, "+${score.total}", 1.7f, 1.7f, Palette.WHITE, 0.85f)
        if (score.flips > 0) {
            floaters += Floater(s.splashX, 1.2f, "${score.flips}x FLIP", 1.7f, 1.7f, Palette.TEAL, 0.6f)
        }
        if (score.trickNames.isNotEmpty()) {
            floaters += Floater(s.splashX, 3.3f, score.trickNames.last(), 1.8f, 1.8f, Palette.CORAL, 0.55f)
        }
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
            p.vy *= drag
            p.x += p.vx * dt
            p.y += p.vy * dt
            if (p.y < 0f && p.vy < 0f) {
                p.y = 0f
                p.vy *= -0.25f
                p.vx *= 0.6f
            }
            i++
        }
    }

    private fun updateFloaters(dt: Float) {
        var i = 0
        while (i < floaters.size) {
            val f = floaters[i]
            f.life -= dt
            if (f.life <= 0f) floaters.removeAt(i) else i++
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val u = ui ?: return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDown = true
                moved = false
                downX = event.x
                downY = event.y
                synchronized(lock) { onDown(event.x, event.y) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > u.px(30f) || abs(event.y - downY) > u.px(30f)) moved = true
            }
            MotionEvent.ACTION_UP -> {
                if (touchDown) synchronized(lock) { onUp(event.x, event.y) }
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
                        toast = "${kr.leejimin.flipdiving.core.Divers.of(id).name} 해금!"
                        toastTimer = 2.2f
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
                if (progress.selectDiver(id)) sfx.play(Sfx.CLICK)
                save()
            }
            hit.id.startsWith("buyMap:") -> {
                val id = MapId.entries.firstOrNull { it.key == hit.id.substringAfter(':') } ?: return
                when (progress.buyMap(id)) {
                    kr.leejimin.flipdiving.core.BuyResult.OK -> {
                        sfx.play(Sfx.UNLOCK)
                        toast = "${Maps.of(id).name} 해금!"
                        toastTimer = 2.2f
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
                if (progress.selectMap(id)) sfx.play(Sfx.CLICK)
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
                    save()
                    toast = "진행을 초기화했어요"
                    toastTimer = 2.4f
                } else {
                    resetArmed = true
                    resetTimer = 3.5f
                    sfx.play(Sfx.CLICK)
                }
            }
            hit.id == "resetConfirm" -> Unit
        }
    }

    private fun handlePlayDown(x: Float, y: Float) {
        val s = session ?: return
        if (s.phase == Phase.FINISHED) {
            val hit = playHots().lastOrNull { it.rect.contains(x, y) } ?: return
            when (hit.id) {
                "retry" -> { sfx.play(Sfx.CLICK); startPlay() }
                "menu" -> { sfx.play(Sfx.CLICK); screen = Screen.MENU; save() }
                "divers" -> { sfx.play(Sfx.CLICK); screen = Screen.DIVERS }
            }
            return
        }
        if (paused) {
            val hit = playHots().lastOrNull { it.rect.contains(x, y) } ?: return
            when (hit.id) {
                "resume" -> { paused = false; sfx.play(Sfx.CLICK) }
                "quit" -> { paused = false; endRun(); sfx.play(Sfx.CLICK) }
            }
            return
        }
        val u = ui ?: return
        if (!progress.tutorialSeen) {
            progress.tutorialSeen = true
            save()
            sfx.play(Sfx.CLICK)
            return
        }
        // Tap on the pause button area
        if (x > width - u.px(120f) && y < u.px(190f)) {
            paused = true
            session?.release()
            sfx.play(Sfx.CLICK)
            return
        }
        if (s.phase == Phase.READY || s.phase == Phase.FLYING) {
            s.press(x / width.toFloat())
        } else if (s.phase == Phase.LANDED) {
            s.skip()
        }
    }

    private fun onUp(x: Float, y: Float) {
        if (screen != Screen.PLAY) return
        if (paused) return
        val s = session ?: return
        if (s.phase == Phase.AIMING || s.phase == Phase.FLYING) s.release()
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

    // ---- actions -----------------------------------------------------------------------

    private fun startPlay() {
        val p = progress
        session = GameSession(p, p.mapSpec, p.diverSpec, System.nanoTime())
        lastPhase = Phase.READY
        particles.clear()
        floaters.clear()
        paused = false
        screen = Screen.PLAY
        world.clearCache()
        sfx.play(Sfx.CLICK)
    }

    private fun endRun() {
        val s = session ?: return
        s.abandonRun()
        save()
        lastPhase = Phase.FINISHED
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

    // ---- drawing -----------------------------------------------------------------------

    private fun drawFrame(canvas: Canvas) {
        val u = ui ?: return
        canvas.drawColor(Color.BLACK)
        when (screen) {
            Screen.MENU -> drawMenu(canvas, u)
            Screen.DIVERS -> drawDivers(canvas, u)
            Screen.MAPS -> drawMaps(canvas, u)
            Screen.SPIN -> drawSpin(canvas, u)
            Screen.SETTINGS -> drawSettings(canvas, u)
            Screen.HOWTO -> drawHowto(canvas, u)
            Screen.PLAY -> drawPlay(canvas, u)
        }
    }

    private fun drawPlay(canvas: Canvas, u: Ui) {
        val s = session
        if (s == null) {
            screen = Screen.MENU
            return
        }
        val aiming = s.phase == Phase.AIMING
        world.draw(canvas, s, time, particles, floaters, aiming)
        drawHud(canvas, u, s)
        if (!progress.tutorialSeen) drawTutorial(canvas, u)
        if (paused) drawPause(canvas, u)
        if (s.phase == Phase.FINISHED && !paused) drawResult(canvas, u, s)
    }

    // ---- HUD ---------------------------------------------------------------------------

    private fun drawHud(canvas: Canvas, u: Ui, s: GameSession) {
        val w = u.width
        val h = u.height

        // top gradient for legibility
        val scrim = android.graphics.LinearGradient(
            0f, 0f, 0f, u.px(260f),
            intArrayOf(0x88000000.toInt(), 0x00000000), floatArrayOf(0f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
        val paint = Paint().apply { shader = scrim }
        canvas.drawRect(0f, 0f, w, u.px(260f), paint)

        u.text(canvas, "SCORE", u.pad, u.px(66f), 26f, Palette.MUTED, Paint.Align.LEFT, u.titleFace, letterSpacing = 0.15f)
        u.text(canvas, String.format("%,d", s.runScore), u.pad, u.px(118f), 54f, Palette.WHITE, Paint.Align.LEFT, u.titleFace, shadow = true)

        u.chip(canvas, w - u.pad, u.px(76f), formatCoins(progress.coins), "coin")

        val stepLabel = "${s.step.height.toInt()}m  ·  ${s.stepIndex + 1}/4"
        u.text(canvas, stepLabel, u.pad, u.px(162f), 30f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
        val cycleLabel = if (s.cycle > 0) "사이클 ${s.cycle + 1}  x${String.format("%.1f", 1f + 0.5f * s.cycle)}" else "사이클 1"
        u.text(canvas, cycleLabel, u.pad, u.px(198f), 26f, Palette.TEAL, Paint.Align.LEFT, u.bodyFace)

        // flip counter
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
        val bottom = h * 0.70f
        u.line(canvas, meterX, top, meterX, bottom, 0x66FFFFFF, 4f)
        val maxHeight = Maps.of(s.map.id).steps.last().height + 4f
        val markerY = bottom - (bottom - top) * (s.heightAboveWater / maxHeight).coerceIn(0f, 1f)
        u.circle(canvas, meterX, markerY, u.px(7f), Palette.CORAL)
        u.text(canvas, "${s.heightAboveWater.toInt()}m", meterX + u.px(16f), markerY + u.px(7f), 22f, Palette.WHITE, Paint.Align.LEFT, u.bodyFace)

        // power gauge
        if (s.phase == Phase.AIMING || s.phase == Phase.READY) {
            val barW = w * 0.56f
            val barH = u.px(16f)
            val left = (w - barW) / 2f
            val topBar = h * 0.845f
            val bg = RectF(left, topBar, left + barW, topBar + barH)
            u.round(canvas, bg, barH / 2, 0x66000000)
            val powerColor = WorldRenderer.mix(Palette.TEAL, Palette.CORAL, s.power)
            val fillRect = RectF(left, topBar, left + barW * s.power, topBar + barH)
            if (fillRect.width() > 2f) u.round(canvas, fillRect, barH / 2, powerColor)
            u.roundStroke(canvas, bg, barH / 2, 0x88FFFFFF.toInt(), 2f)
            val label = if (s.phase == Phase.AIMING) "눌러서 파워 · 떼면 도약" else "화면을 꾹 눌러 시작"
            u.text(canvas, label, w / 2f, topBar - u.px(18f), 28f, Palette.WHITE, Paint.Align.CENTER, u.bodyFace, shadow = true)
        } else if (s.phase == Phase.FLYING) {
            val hint = if (s.tuck) "떼면 펴져요 · 입수 각도 조절" else "꾹 누르면 회전!"
            u.text(canvas, hint, w / 2f, h * 0.86f, 30f, 0xCCFFFFFF.toInt(), Paint.Align.CENTER, u.bodyFace, shadow = true)
        } else if (s.phase == Phase.LANDED) {
            u.text(canvas, "성공!  탭하면 다음 높이로", w / 2f, h * 0.86f, 30f, Palette.WHITE, Paint.Align.CENTER, u.bodyFace, shadow = true)
        }

        // pause button
        val cx = w - u.px(62f)
        val cy = u.px(182f)
        u.circle(canvas, cx, cy, u.px(30f), 0x66000000)
        u.rect(canvas, cx - u.px(10f), cy - u.px(12f), cx - u.px(4f), cy + u.px(12f), Palette.WHITE)
        u.rect(canvas, cx + u.px(4f), cy - u.px(12f), cx + u.px(10f), cy + u.px(12f), Palette.WHITE)

        // trick badges
        val badges = s.trickBadges()
        if (badges.isNotEmpty() && s.phase == Phase.READY) {
            u.text(canvas, badges.joinToString(" · "), w / 2f, h * 0.93f, 24f, 0x99FFFFFF.toInt(), Paint.Align.CENTER, u.bodyFace)
        }

        toast?.let { drawToast(canvas, u, it) }
    }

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
        val panel = RectF(u.pad, h * 0.22f, w - u.pad, h * 0.78f)
        u.panel(canvas, panel, 40f, 0xF21A3149.toInt())
        u.text(canvas, "조작법", panel.centerX(), panel.top + u.px(80f), 44f, Palette.GOLD, Paint.Align.CENTER, u.titleFace)
        val lines = listOf(
            "1. 다이빙대에서 꾹 누르면 파워가 차요" to "점선 궤적을 보고 타이밍을 맞춰 떼면 도약!",
            "2. 공중에서 다시 꾹 누르면 회전" to "왼쪽을 누르면 뒤돌기 (뽑기로 해금)",
            "3. 떼면 몸을 펴서 회전이 느려져요" to "수직으로 입수해야 PERFECT 판정",
            "4. 4개 높이를 모두 성공하면" to "부표가 좁아지고 코인 배수가 올라가요",
        )
        var y = panel.top + u.px(160f)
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

        // summary chips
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

        // dive list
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
            list += Hot(
                listOf("divers", "maps", "spin", "settings")[i],
                RectF(left, rowTop, left + cellW, rowBottom),
            )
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
        for (spec in kr.leejimin.flipdiving.core.Divers.all) {
            val card = RectF(w * 0.05f, top, w * 0.95f, top + cardH)
            val owned = spec.id in progress.unlockedDivers
            val button = RectF(card.right - w * 0.26f, card.centerY() - h * 0.032f, card.right - w * 0.035f, card.centerY() + h * 0.032f)
            if (!owned) {
                list += Hot("buyDiver:${spec.id.key}", button)
            } else if (progress.selectedDiver != spec.id) {
                list += Hot("pickDiver:${spec.id.key}", button)
            }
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
            if (!owned) {
                list += Hot("buyMap:${map.id.key}", button)
            } else if (progress.selectedMap != map.id) {
                list += Hot("pickMap:${map.id.key}", button)
            }
            top += cardH + gap
        }
        return list
    }

    internal fun spinHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        val list = ArrayList<Hot>()
        list += Hot("back", RectF(0f, 0f, w * 0.16f, h * 0.1f))
        list += Hot("spinGo", RectF(w * 0.24f, h * 0.70f, w * 0.76f, h * 0.78f))
        return list
    }

    internal fun settingsHots(): List<Hot> {
        val u = ui ?: return emptyList()
        val w = u.width
        val h = u.height
        val list = ArrayList<Hot>()
        list += Hot("back", RectF(0f, 0f, w * 0.16f, h * 0.1f))
        list += Hot("sound", RectF(w * 0.05f, h * 0.2f, w * 0.95f, h * 0.28f))
        list += Hot("howto", RectF(w * 0.05f, h * 0.30f, w * 0.95f, h * 0.38f))
        list += Hot("reset", RectF(w * 0.05f, h * 0.40f, w * 0.95f, h * 0.48f))
        return list
    }

    internal fun howtoHots(): List<Hot> {
        val u = ui ?: return emptyList()
        return listOf(Hot("back", RectF(0f, 0f, u.width * 0.16f, u.height * 0.1f)))
    }

    internal fun formatCoins(value: Int): String = String.format("%,d", value)

    // ---- screen drawings (implemented in Screens.kt) ------------------------------------

    internal fun drawMenu(canvas: Canvas, u: Ui) = drawMenuScreen(canvas, u)
    internal fun drawDivers(canvas: Canvas, u: Ui) = drawDiversScreen(canvas, u)
    internal fun drawMaps(canvas: Canvas, u: Ui) = drawMapsScreen(canvas, u)
    internal fun drawSpin(canvas: Canvas, u: Ui) = drawSpinScreen(canvas, u)
    internal fun drawSettings(canvas: Canvas, u: Ui) = drawSettingsScreen(canvas, u)
    internal fun drawHowto(canvas: Canvas, u: Ui) = drawHowtoScreen(canvas, u)
}
