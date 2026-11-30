package kr.leejimin.flipdiving.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class Coin(val pos: Vec2, var taken: Boolean = false)

enum class Phase { READY, AIMING, FLYING, LANDED, CRASHED, FINISHED }

sealed class GameEvent {
    object Whoosh : GameEvent()
    object Splash : GameEvent()
    object Perfect : GameEvent()
    object BellyFlop : GameEvent()
    object CoinPickup : GameEvent()
    object Cheer : GameEvent()
    object Bounce : GameEvent()
    object Land : GameEvent()
}

data class DiveEntry(
    val height: Float,
    val score: DiveScore,
    val success: Boolean,
    val reason: String,
)

/**
 * One continuous run: four heights per cycle, the buoys tightening each cycle. The class holds
 * the entire dive state machine so the view only has to read it and draw it.
 */
class GameSession(
    val progress: Progress,
    val map: MapSpec,
    val spec: DiverSpec,
    seed: Long = 20261130L,
) {
    val rng = Rng(seed)

    var phase: Phase = Phase.READY
        private set

    var cycle: Int = 0
        private set
    var stepIndex: Int = 0
        private set

    val step: StageStep get() = map.steps[stepIndex]

    var zoneCenter: Float = map.steps[0].zoneDistance
        private set
    var zoneHalf: Float = StageRules.zoneHalfWidth(0)
        private set

    var diverPos: Vec2 = Vec2(DivePhysics.STAND_X, map.steps[0].height + DivePhysics.BODY_RISE)
        private set
    var diverVel: Vec2 = Vec2.ZERO
        private set
    var bodyAngle: Float = 0f
        private set
    var angularVel: Float = 0f
        private set
    var tuck: Boolean = false
        private set
    var tuckAmount: Float = 0f

    var power: Float = 0f
        private set
    private var powerDir = 1f
    private var aiming = false

    var flips: Int = 0
        private set
    private var rotation: Float = 0f
    private var spinDirection: Int = 1
    private var backflip: Boolean = false

    var collectedCoins: Int = 0
        private set
    var coinValue: Int = 10
        private set
    val coins: MutableList<Coin> = mutableListOf()

    var runScore: Int = 0
        private set
    var runCoins: Int = 0
        private set
    var maxFlips: Int = 0
        private set
    var lastScore: DiveScore? = null
        private set
    var lastReason: String = ""
        private set
    var newBest: Boolean = false
        private set
    val entries: MutableList<DiveEntry> = mutableListOf()

    var ragdoll: Ragdoll? = null
        private set

    var phaseTimer: Float = 0f
        private set
    var idleTime: Float = 0f
        private set
    var splashX: Float = 0f
        private set
    var splashStrength: Float = 0f
        private set
    var splashAge: Float = 99f
        private set

    private val events = mutableListOf<GameEvent>()

    init {
        prepareStep()
    }

    fun drainEvents(): List<GameEvent> {
        if (events.isEmpty()) return emptyList()
        val copy = events.toList()
        events.clear()
        return copy
    }

    private fun emit(event: GameEvent) {
        events += event
    }

    private fun prepareStep() {
        phase = Phase.READY
        phaseTimer = 0f
        power = 0f
        powerDir = 1f
        aiming = false
        tuck = false
        tuckAmount = 0f
        angularVel = 0f
        bodyAngle = 0f
        rotation = 0f
        flips = 0
        collectedCoins = 0
        spinDirection = 1
        backflip = false
        ragdoll = null
        splashAge = 99f
        diverPos = Vec2(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE)
        diverVel = Vec2.ZERO
        zoneCenter = step.zoneDistance
        zoneHalf = StageRules.zoneHalfWidth(cycle)
        coinValue = Math.max(5, Math.round(10f * StageRules.coinMultiplier(cycle)))
        placeCoins()
    }

    private fun placeCoins() {
        coins.clear()
        val reference = Mathx.clamp(DivePhysics.powerForDistance(step, zoneCenter, spec, map.bounce), 0.25f, 0.85f)
        val launch = DivePhysics.launchFromPlatform(reference, step, spec, map.bounce)
        val total = DivePhysics.flightTime(step, launch)
        for (i in 0 until 7) {
            val fraction = 0.2f + 0.1f * i
            val p = DivePhysics.positionAt(step, launch, total * fraction)
            coins += Coin(Vec2(p.x, p.y + 0.55f))
        }
        // Two bonus coins hanging just above the apex of the reference arc.
        val apexTime = launch.vy / DivePhysics.GRAVITY
        val apex = DivePhysics.positionAt(step, launch, apexTime)
        coins += Coin(Vec2(apex.x - 0.9f, apex.y + 0.5f))
        coins += Coin(Vec2(apex.x + 0.9f, apex.y + 0.5f))
    }

    /** Screen x is a 0..1 fraction, used to choose a backflip on the left side of the screen. */
    fun press(screenFraction: Float) {
        when (phase) {
            Phase.READY -> {
                phase = Phase.AIMING
                aiming = true
                power = 0f
                powerDir = 1f
                phaseTimer = 0f
            }
            Phase.FLYING -> if (!tuck) {
                tuck = true
                if (screenFraction < 0.42f && Tricks.BACK_FLIP in progress.unlockedTricks) {
                    spinDirection = -1
                    backflip = true
                } else {
                    spinDirection = 1
                    backflip = false
                }
            }
            Phase.LANDED -> if (phaseTimer > 0.45f) advanceStep()
            else -> Unit
        }
    }

    fun release() {
        when (phase) {
            Phase.AIMING -> launch()
            Phase.FLYING -> tuck = false
            else -> Unit
        }
    }

    private fun launch() {
        if (phase != Phase.AIMING) return
        val launch = DivePhysics.launchFromPlatform(power, step, spec, map.bounce)
        diverVel = Vec2(launch.vx, launch.vy)
        diverPos = Vec2(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE)
        bodyAngle = 0f
        angularVel = 0f
        rotation = 0f
        flips = 0
        tuck = false
        tuckAmount = 0f
        phase = Phase.FLYING
        phaseTimer = 0f
        aiming = false
        progress.totalDives++
        emit(GameEvent.Whoosh)
        if (map.bounce > 1.05f) emit(GameEvent.Bounce)
    }

    fun update(dt: Float) {
        val delta = Mathx.clamp(dt, 0f, 0.05f)
        idleTime += delta
        phaseTimer += delta
        splashAge += delta
        when (phase) {
            Phase.READY -> {
                bodyAngle = sin(idleTime * 2.0f) * 0.035f
                diverPos = Vec2(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE + sin(idleTime * 3.1f) * 0.015f)
            }
            Phase.AIMING -> {
                power += powerDir * delta / 1.35f
                if (power >= 1f) { power = 1f; powerDir = -1f }
                if (power <= 0f) { power = 0f; powerDir = 1f }
                bodyAngle = -0.16f * power
            }
            Phase.FLYING -> updateFlight(delta)
            Phase.LANDED -> {
                tuckAmount = Mathx.approach(tuckAmount, 0f, delta * 5f)
                if (phaseTimer > 1.6f) advanceStep()
            }
            Phase.CRASHED -> {
                ragdoll?.step(delta)
                if (phaseTimer > 2.6f) finishRun()
            }
            Phase.FINISHED -> Unit
        }
    }

    private fun updateFlight(dt: Float) {
        // More drag while curled up, so a tuck falls a little slower.
        val gravityScale = if (tuck) 0.9f else 1f
        val drag = kotlin.math.exp(-DivePhysics.AIR_DRAG * dt)
        diverVel = Vec2(diverVel.x * drag, diverVel.y - DivePhysics.GRAVITY * gravityScale * dt)
        diverPos = diverPos + diverVel * dt

        if (tuck) {
            angularVel += spec.spinAccel * spinDirection * dt
            if (abs(angularVel) > spec.maxSpin) angularVel = spec.maxSpin * spinDirection
        } else {
            angularVel = Mathx.approach(angularVel, 0f, spec.layoutDrag * dt)
        }
        bodyAngle += angularVel * dt
        rotation += angularVel * dt
        flips = (abs(rotation) / (2f * PI.toFloat())).toInt()
        tuckAmount = Mathx.approach(tuckAmount, if (tuck) 1f else 0f, dt * 8f)

        for (coin in coins) {
            if (!coin.taken && (coin.pos - diverPos).length < 1.15f) {
                coin.taken = true
                collectedCoins++
                emit(GameEvent.CoinPickup)
            }
        }

        // A dive that never leaves the rock hits it.
        if (diverPos.x < -0.25f && diverPos.y < step.height + 0.3f) {
            crash("절벽 충돌!")
            return
        }

        if (diverPos.y <= 0f) {
            judgeEntry()
        }
    }

    private fun judgeEntry() {
        val errorDeg = Mathx.uprightErrorDegrees(bodyAngle)
        val quality = EntryJudge.quality(errorDeg, spec.stability)
        val inside = EntryJudge.insideZone(diverPos.x, zoneCenter, zoneHalf)
        val headFirst = EntryJudge.headFirst(bodyAngle)

        splashX = diverPos.x
        splashStrength = Mathx.clamp(diverVel.length / 11f, 0.35f, 1.4f)
        splashAge = 0f

        if (!inside) {
            crash("부표 밖 착수!")
            return
        }
        if (quality == EntryQuality.FAIL) {
            crash("벨리플롭!")
            return
        }

        val score = Scoring.scoreDive(
            height = step.height,
            flips = flips,
            tuckAtEntry = tuck,
            headFirst = headFirst,
            quality = quality,
            coinMultiplier = StageRules.coinMultiplier(cycle),
            cycle = cycle,
            spec = spec,
            unlockedTricks = progress.unlockedTricks,
            collectedCoins = collectedCoins * coinValue,
            backflip = backflip,
        )
        lastScore = score
        lastReason = quality.label
        runScore += score.total
        runCoins += score.coins
        progress.coins += score.coins
        progress.totalCoinsEarned += score.coins
        maxFlips = Math.max(maxFlips, flips)
        entries += DiveEntry(step.height, score, true, quality.label)
        phase = Phase.LANDED
        phaseTimer = 0f
        emit(GameEvent.Splash)
        emit(GameEvent.Cheer)
        if (quality == EntryQuality.PERFECT) emit(GameEvent.Perfect)
    }

    private fun crash(reason: String) {
        lastReason = reason
        lastScore = null
        val pose = Poser.pose(
            if (tuckAmount > 0.5f) PoseKind.TUCK else PoseKind.LAYOUT,
            // Spawn just above the splash so the body falls in instead of being pushed out of the water.
            Vec2(diverPos.x, 1.15f),
            bodyAngle,
            spec,
        )
        ragdoll = Ragdoll.fromPose(pose, Vec2(diverVel.x * 0.55f, diverVel.y * 0.25f), angularVel * 0.75f, 0.5f)
        phase = Phase.CRASHED
        phaseTimer = 0f
        splashX = diverPos.x
        splashStrength = 1.4f
        splashAge = 0f
        entries += DiveEntry(step.height, DiveScore(
            base = 0, flipPoints = 0, trickNames = emptyList(), trickPoints = 0,
            quality = EntryQuality.FAIL, headFirst = false, flips = flips, height = step.height,
            total = 0, coins = collectedCoins * coinValue, bomb = false, collectedCoins = collectedCoins * coinValue,
        ), false, reason)
        // Coins picked up before the crash still count.
        progress.coins += collectedCoins * coinValue
        progress.totalCoinsEarned += collectedCoins * coinValue
        runCoins += collectedCoins * coinValue
        emit(GameEvent.Splash)
        emit(GameEvent.BellyFlop)
    }

    private fun advanceStep() {
        stepIndex++
        if (stepIndex >= StageRules.STEPS_PER_CYCLE) {
            stepIndex = 0
            cycle++
        }
        prepareStep()
    }

    private fun finishRun() {
        if (phase == Phase.FINISHED) return
        newBest = runScore > progress.bestScore
        if (runScore > 0 || entries.isNotEmpty()) {
            progress.recordRun(map.id, runScore, maxFlips, lastReason)
        }
        phase = Phase.FINISHED
        phaseTimer = 0f
    }

    /** Ends the run immediately (player chose 그만하기): banked dives still count. */
    fun abandonRun() {
        finishRun()
    }

    /** Used by the result screen when the player taps "다시 하기". */
    fun restart(): GameSession = GameSession(progress, map, spec, rng.nextLong())

    fun currentPose(): Pose {
        val base = when (phase) {
            Phase.READY, Phase.AIMING -> {
                val stand = Poser.pose(PoseKind.STAND, Vec2(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE), bodyAngle, spec)
                if (power <= 0.01f) stand
                else stand.lerp(
                    Poser.pose(PoseKind.CROUCH, Vec2(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE), bodyAngle, spec),
                    0.25f + 0.6f * power,
                )
            }
            Phase.FLYING -> Poser.pose(PoseKind.LAYOUT, diverPos, bodyAngle, spec)
                .lerp(Poser.pose(PoseKind.TUCK, diverPos, bodyAngle, spec), tuckAmount)
            Phase.LANDED -> Poser.pose(PoseKind.CHEER, Vec2(diverPos.x, 0.85f), 0f, spec)
            Phase.CRASHED, Phase.FINISHED -> ragdoll?.pose()
                ?: Poser.pose(PoseKind.LAYOUT, Vec2(diverPos.x, 0.8f), bodyAngle, spec)
        }
        return base
    }

    /** Height of the diver above the water, for the HUD. */
    val heightAboveWater: Float get() = Math.max(0f, diverPos.y)

    val isAirborne: Boolean get() = phase == Phase.FLYING

    /** Best simulated apex, shown in the aiming preview. */
    fun previewApex(): Float {
        val launch = DivePhysics.launchFromPlatform(power, step, spec, map.bounce)
        return DivePhysics.apexHeight(step, launch)
    }

    fun previewDistance(): Float {
        val launch = DivePhysics.launchFromPlatform(power, step, spec, map.bounce)
        return DivePhysics.landingDistance(step, power, spec, map.bounce)
    }

    fun previewArc(samples: Int = 30): List<Vec2> {
        val launch = DivePhysics.launchFromPlatform(power, step, spec, map.bounce)
        return DivePhysics.arc(step, launch, samples)
    }

    fun skip(): Boolean {
        return when (phase) {
            Phase.LANDED -> { advanceStep(); true }
            Phase.CRASHED -> { finishRun(); true }
            else -> false
        }
    }

    /** Length of the currently unlocked trick list, for the HUD badge. */
    fun trickBadges(): List<String> = progress.unlockedTricks
        .filter { it != Tricks.FRONT_FLIP }
        .mapNotNull { id -> Tricks.all.firstOrNull { it.id == id }?.name }

    companion object {
        fun sqrt0(value: Float): Float = sqrt(value)
    }
}
