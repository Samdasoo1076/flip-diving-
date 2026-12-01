package kr.leejimin.flipdiving.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

data class Coin(val pos: Vec3, var taken: Boolean = false)

enum class Phase { READY, AIMING, FLYING, SUBMERGED, LANDED, CRASHED, FINISHED }

sealed class GameEvent {
    object Whoosh : GameEvent()
    object Splash : GameEvent()
    object Perfect : GameEvent()
    object BellyFlop : GameEvent()
    object CoinPickup : GameEvent()
    object Cheer : GameEvent()
    object Bounce : GameEvent()
    object Underwater : GameEvent()
    object Surface : GameEvent()
    object Land : GameEvent()
}

data class DiveEntry(
    val height: Float,
    val score: DiveScore,
    val success: Boolean,
    val reason: String,
)

/**
 * One continuous run in 3D: four heights per cycle, buoys tightening each cycle. Holds the whole
 * one-touch dive state machine, scoring and the underwater dive-out.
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

    var diverPos: Vec3 = Vec3(DivePhysics.STAND_X, map.steps[0].height + DivePhysics.BODY_RISE, 0f)
        private set
    var diverVel: Vec3 = Vec3.ZERO
        private set
    var bodyAngle: Float = 0f
        private set
    var angularVel: Float = 0f
        private set
    private var angularMomentum: Float = 0f
    var tuck: Boolean = false
        private set
    var tuckAmount: Float = 0f
        private set

    var power: Float = 0f
        private set
    private var powerDir = 1f
    private var aiming = false

    var flips: Int = 0
        private set
    private var rotation: Float = 0f

    var trick: TrickKind = TrickKind.FRONT
        private set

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

    var ragdoll: Ragdoll3? = null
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
    var submergedDepth: Float = 0f
        private set
    /** Where the diver met the water; the camera keeps framing it after the entry. */
    var entryPoint: Vec3 = Vec3(0f, 0f, 0f)
        private set

    private val events = mutableListOf<GameEvent>()

    init {
        trick = selectableTrick()
        prepareStep()
    }

    private fun selectableTrick(): TrickKind {
        val chosen = TrickKind.of(progress.selectedTrick)
        return if (chosen.unlockTrick in progress.unlockedTricks) chosen else TrickKind.FRONT
    }

    fun selectTrick(kind: TrickKind): Boolean {
        if (kind.unlockTrick !in progress.unlockedTricks) return false
        trick = kind
        progress.selectedTrick = kind.id
        if (phase == Phase.READY) {
            angularMomentum = 0f
            angularVel = 0f
            bodyAngle = 0f
        }
        return true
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
        angularMomentum = 0f
        bodyAngle = 0f
        rotation = 0f
        flips = 0
        collectedCoins = 0
        submergedDepth = 0f
        ragdoll = null
        splashAge = 99f
        entryPoint = Vec3(step.zoneDistance, DivePhysics.ENTRY_Y, 0f)
        diverPos = Vec3(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE, 0f)
        diverVel = Vec3.ZERO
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
            coins += Coin(Vec3(p.x, p.y + 0.55f, 0f))
        }
        val apexTime = launch.vy / DivePhysics.GRAVITY
        val apex = DivePhysics.positionAt(step, launch, apexTime)
        coins += Coin(Vec3(apex.x - 0.9f, apex.y + 0.5f, 0f))
        coins += Coin(Vec3(apex.x + 0.9f, apex.y + 0.5f, 0f))
    }

    fun press(screenFraction: Float) {
        when (phase) {
            Phase.READY -> {
                phase = Phase.AIMING
                aiming = true
                power = 0f
                powerDir = 1f
                phaseTimer = 0f
            }
            Phase.FLYING -> if (!tuck) tuck = true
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
        diverVel = Vec3(launch.vx, launch.vy, 0f)
        diverPos = Vec3(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE, 0f)
        bodyAngle = 0f
        rotation = 0f
        flips = 0
        tuck = false
        tuckAmount = 0f
        angularMomentum = DivePhysics.initialMomentum(spec, trick)
        angularVel = DivePhysics.angularVelocity(angularMomentum, 0f)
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
                bodyAngle = 0f
                diverPos = Vec3(DivePhysics.STAND_X, step.height + DivePhysics.BODY_RISE + kotlin.math.sin(idleTime * 3.1f) * 0.012f, 0f)
            }
            Phase.AIMING -> {
                // A full sweep in ~1.05s: quick enough to stay in rhythm, slow enough to stop on.
                power += powerDir * delta / POWER_CYCLE
                if (power >= 1f) { power = 1f; powerDir = -1f }
                if (power <= 0f) { power = 0f; powerDir = 1f }
                tuckAmount = Mathx.approach(tuckAmount, -1f, delta * 4f)
            }
            Phase.FLYING -> updateFlight(delta)
            Phase.SUBMERGED -> updateSubmerged(delta)
            Phase.LANDED -> {
                tuckAmount = Mathx.approach(tuckAmount, 0f, delta * 5f)
                if (phaseTimer > 1.5f) advanceStep()
            }
            Phase.CRASHED -> {
                ragdoll?.step(delta)
                if (phaseTimer > 2.6f) finishRun()
            }
            Phase.FINISHED -> Unit
        }
    }

    private fun updateFlight(dt: Float) {
        val gravityScale = if (tuckAmount > 0.5f) 0.92f else 1f
        val drag = exp(-DivePhysics.AIR_DRAG * dt)
        diverVel = Vec3(diverVel.x * drag, diverVel.y - DivePhysics.GRAVITY * gravityScale * dt, 0f)
        diverPos = diverPos + diverVel * dt

        // Crisp but not instant: the body is fully tucked in ~0.13s, fully open in ~0.13s.
        tuckAmount = Mathx.approach(tuckAmount, if (tuck) 1f else 0f, dt * 8f)
        angularMomentum = DivePhysics.stepMomentum(
            angularMomentum, tuckAmount, spinDirection(), dt, spec.maxSpin, DivePhysics.tuckResponse(spec),
        )
        angularVel = DivePhysics.angularVelocity(angularMomentum, tuckAmount)
        bodyAngle += angularVel * dt
        rotation += angularVel * dt
        flips = (abs(rotation) / (2f * PI.toFloat())).toInt()

        for (coin in coins) {
            if (!coin.taken && (coin.pos - diverPos).length < 1.15f) {
                coin.taken = true
                collectedCoins++
                emit(GameEvent.CoinPickup)
            }
        }

        if (diverPos.x < -0.25f && diverPos.y < step.height + 0.3f) {
            crash("절벽 충돌!")
            return
        }
        // Judge at the surface plane where the body first touches the water, not once the centre
        // of mass is a metre under it. Flat dives meet the water sooner than vertical ones.
        if (diverPos.y <= DivePhysics.entryHeight(bodyAngle)) {
            judgeEntry()
        }
    }

    /** +1 front flip, -1 back flip, 0 when the diver is not rotating (bomb). */
    private fun spinDirection(): Int = when {
        angularMomentum < -0.02f -> -1
        angularMomentum > 0.02f -> 1
        else -> 0
    }

    private fun judgeEntry() {
        val errorDeg = Mathx.uprightErrorDegrees(bodyAngle)
        val quality = EntryJudge.quality(errorDeg, spec.stability)
        val inside = EntryJudge.insideZone(diverPos.x, zoneCenter, zoneHalf)
        val headFirst = EntryJudge.headFirst(bodyAngle)

        splashX = diverPos.x
        splashStrength = Mathx.clamp(diverVel.length / 11f, 0.35f, 1.4f)
        splashAge = 0f
        entryPoint = Vec3(diverPos.x, DivePhysics.ENTRY_Y, 0f)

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
            backflip = trick == TrickKind.BACK || trick == TrickKind.GAINER,
        )
        lastScore = score
        lastReason = quality.label
        runScore += score.total
        runCoins += score.coins
        progress.coins += score.coins
        progress.totalCoinsEarned += score.coins
        maxFlips = Math.max(maxFlips, flips)
        entries += DiveEntry(step.height, score, true, quality.label)
        phase = Phase.SUBMERGED
        phaseTimer = 0f
        tuck = false
        angularMomentum *= 0.45f
        // The water swallows most of the impact; what is left is the glide under the surface.
        diverVel = Vec3(diverVel.x * 0.45f, diverVel.y * 0.40f, 0f)
        emit(GameEvent.Splash)
        emit(GameEvent.Underwater)
        if (quality == EntryQuality.PERFECT) emit(GameEvent.Perfect)
    }

    /** The diver ploughs under the surface, slows down and floats back up. */
    private fun updateSubmerged(dt: Float) {
        val drag = exp(-2.8f * dt)
        // Buoyancy grows with depth, so the plunge bottoms out naturally instead of sinking away.
        val buoyancy = 4.5f + 3.5f * Math.max(0f, -diverPos.y)
        diverVel = Vec3(diverVel.x * drag, diverVel.y * drag + buoyancy * dt, 0f)
        diverPos = diverPos + diverVel * dt
        submergedDepth = Math.min(submergedDepth, diverPos.y)
        bodyAngle += angularVel * dt * 0.25f
        angularVel *= exp(-3f * dt)
        tuckAmount = Mathx.approach(tuckAmount, 0f, dt * 4f)
        if (phaseTimer > SUBMERGE_DRIFT) {
            // Smoothly rise to the surface for the cheer instead of teleporting out of frame.
            diverPos = Vec3(diverPos.x, Mathx.approach(diverPos.y, 0.75f, dt * 2.6f), 0f)
        }
        if (phaseTimer > SUBMERGE_TIME) {
            phase = Phase.LANDED
            phaseTimer = 0f
            diverPos = Vec3(diverPos.x, 0.75f, 0f)
            emit(GameEvent.Surface)
            emit(GameEvent.Cheer)
        }
    }

    private fun crash(reason: String) {
        lastReason = reason
        lastScore = null
        // Start the ragdoll where the body actually met the water so the splash reads in place.
        entryPoint = Vec3(diverPos.x, DivePhysics.ENTRY_Y, 0f)
        val pose = Poser3.pose(
            if (tuckAmount > 0.5f) PoseKind.TUCK else PoseKind.LAYOUT,
            Vec3(diverPos.x, Math.max(diverPos.y, 0.4f), 0f),
            bodyAngle,
            spec,
        )
        ragdoll = Ragdoll3.fromPose(pose, Vec3(diverVel.x * 0.55f, diverVel.y * 0.28f, 0f), angularVel * 0.7f, 0.5f)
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

    fun abandonRun() {
        finishRun()
    }

    fun restart(): GameSession = GameSession(progress, map, spec, rng.nextLong())

    // ---- poses -------------------------------------------------------------------------

    fun currentPose(): Pose3 {
        return when (phase) {
            Phase.READY -> Poser3.pose(PoseKind.STAND, diverPos, 0f, spec)
            Phase.AIMING -> {
                val stand = Poser3.pose(PoseKind.STAND, diverPos, -0.10f * power, spec)
                val crouch = Poser3.pose(PoseKind.CROUCH, diverPos, -0.16f * power, spec)
                stand.lerp(crouch, (0.18f + 0.72f * power).coerceIn(0f, 1f))
            }
            Phase.FLYING, Phase.SUBMERGED -> {
                val layout = Poser3.pose(PoseKind.LAYOUT, diverPos, bodyAngle, spec)
                val tuckPose = Poser3.pose(
                    if (trick == TrickKind.BOMB && tuck) PoseKind.BOMB else PoseKind.TUCK,
                    diverPos, bodyAngle, spec,
                )
                layout.lerp(tuckPose, Mathx.clamp(tuckAmount, 0f, 1f))
            }
            Phase.LANDED -> Poser3.pose(PoseKind.CHEER, Vec3(diverPos.x, 0.55f, 0f), 0f, spec)
            Phase.CRASHED, Phase.FINISHED -> ragdoll?.pose()
                ?: Poser3.pose(PoseKind.LAYOUT, Vec3(diverPos.x, 0.9f, 0f), bodyAngle, spec)
        }
    }

    val heightAboveWater: Float get() = Math.max(0f, diverPos.y)

    val isAirborne: Boolean get() = phase == Phase.FLYING

    /** What the camera should keep in frame: the diver, or the tumbling body after a crash. */
    val focusPoint: Vec3
        get() = when (phase) {
            Phase.CRASHED -> ragdoll?.centre ?: entryPoint
            else -> diverPos
        }

    /** True while the impact splash is still fresh (drives the camera shake). */
    val impactShake: Float
        get() = when (phase) {
            Phase.CRASHED -> Mathx.clamp(splashStrength * (1f - phaseTimer / 0.55f), 0f, 1.4f)
            Phase.SUBMERGED -> Mathx.clamp(splashStrength * 0.45f * (1f - phaseTimer / 0.45f), 0f, 0.6f)
            else -> 0f
        }

    fun previewApex(): Float {
        val launch = DivePhysics.launchFromPlatform(power, step, spec, map.bounce)
        return DivePhysics.apexHeight(step, launch)
    }

    fun previewDistance(): Float = DivePhysics.landingDistance(step, power, spec, map.bounce)

    fun previewArc(samples: Int = 30): List<Vec3> {
        val launch = DivePhysics.launchFromPlatform(power, step, spec, map.bounce)
        return DivePhysics.arc(step, launch, samples)
    }

    fun skip(): Boolean = when (phase) {
        Phase.LANDED -> { advanceStep(); true }
        Phase.CRASHED -> { finishRun(); true }
        else -> false
    }

    companion object {
        /** Seconds the aim gauge takes for a full 0 → 1 sweep. */
        const val POWER_CYCLE = 1.05f
        /** Seconds of underwater glide before the diver starts rising to the surface. */
        const val SUBMERGE_DRIFT = 0.80f
        /** Total time spent under the surface after a clean entry. */
        const val SUBMERGE_TIME = 1.45f
    }

    fun trickBadges(): List<String> = progress.unlockedTricks
        .filter { it != Tricks.FRONT_FLIP }
        .mapNotNull { id -> Tricks.all.firstOrNull { it.id == id }?.name }
}
