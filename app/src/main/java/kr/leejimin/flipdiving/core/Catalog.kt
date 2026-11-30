package kr.leejimin.flipdiving.core

/** Playable divers. Each one really changes the flight physics. */
enum class DiverId(val key: String, val label: String) {
    ROOKIE("rookie", "루키"),
    BODYBUILDER("builder", "보디빌더"),
    NINJA("ninja", "닌자"),
    PENGUIN("penguin", "펭귄 슈트"),
}

/**
 * [mass] is cosmetic-plus-splash weight, [jumpFactor] scales launch speed,
 * [spinAccel] / [maxSpin] drive the tuck spin, [layoutDrag] how fast the body
 * straightens out, and [stability] widens or narrows the entry-angle windows.
 */
data class DiverSpec(
    val id: DiverId,
    val name: String,
    val tagline: String,
    val price: Int,
    val mass: Float,
    val jumpFactor: Float,
    val spinAccel: Float,
    val maxSpin: Float,
    val layoutDrag: Float,
    val stability: Float,
    val bodyScale: Float,
)

object Divers {
    val ROOKIE = DiverSpec(
        id = DiverId.ROOKIE, name = "루키 다이버", tagline = "균형 잡힌 기본 다이버",
        price = 0, mass = 70f, jumpFactor = 1.0f, spinAccel = 26f, maxSpin = 9.6f,
        layoutDrag = 6.0f, stability = 1.0f, bodyScale = 1.0f,
    )
    val BODYBUILDER = DiverSpec(
        id = DiverId.BODYBUILDER, name = "보디빌더", tagline = "무겁고 강하다 · 회전은 느림",
        price = 500, mass = 105f, jumpFactor = 1.11f, spinAccel = 17f, maxSpin = 6.9f,
        layoutDrag = 4.4f, stability = 1.12f, bodyScale = 1.12f,
    )
    val NINJA = DiverSpec(
        id = DiverId.NINJA, name = "닌자", tagline = "가볍고 빠른 회전 · 각도 예민",
        price = 900, mass = 58f, jumpFactor = 0.96f, spinAccel = 35f, maxSpin = 13.8f,
        layoutDrag = 8.0f, stability = 0.88f, bodyScale = 0.94f,
    )
    val PENGUIN = DiverSpec(
        id = DiverId.PENGUIN, name = "펭귄 슈트", tagline = "특수 코스튬 · 입수 안정성 최고",
        price = 1400, mass = 55f, jumpFactor = 0.93f, spinAccel = 29f, maxSpin = 11.2f,
        layoutDrag = 7.0f, stability = 1.35f, bodyScale = 0.97f,
    )

    val all: List<DiverSpec> = listOf(ROOKIE, BODYBUILDER, NINJA, PENGUIN)

    fun of(id: DiverId): DiverSpec = all.first { it.id == id }
}

enum class MapId(val key: String) {
    CLIFF("cliff"),
    TREE("tree"),
    CASTLE("castle") ,
    TRAMPOLINE("trampoline"),
}

/** Which slice of the backdrop is drawn for a stage step. */
enum class PlatformKind { LOW, MID, HIGH, TOP }

data class StageStep(
    val height: Float,
    val angleDeg: Float,
    /** Centre of the landing zone, in metres from the platform edge. */
    val zoneDistance: Float,
    val kind: PlatformKind,
)

/** Colours are plain ARGB ints so the core stays free of Android imports. */
data class MapTheme(
    val skyTop: Int,
    val skyBottom: Int,
    val sun: Int,
    val haze: Int,
    val rockLight: Int,
    val rockMid: Int,
    val rockDark: Int,
    val foliage: Int,
    val waterTop: Int,
    val waterDeep: Int,
    val foam: Int,
    val accent: Int,
)

data class MapSpec(
    val id: MapId,
    val name: String,
    val tagline: String,
    val price: Int,
    val bounce: Float,
    val steps: List<StageStep>,
    val theme: MapTheme,
)

object Maps {
    private fun step(height: Float, angle: Float, zone: Float, kind: PlatformKind) =
        StageStep(height, angle, zone, kind)

    val CLIFF = MapSpec(
        id = MapId.CLIFF, name = "바다 절벽", tagline = "깎아지른 회색 절벽과 짙은 바다",
        price = 0, bounce = 1f,
        steps = listOf(
            step(6f, 56f, 6.7f, PlatformKind.LOW),
            step(10f, 48f, 9.1f, PlatformKind.MID),
            step(16f, 40f, 11.9f, PlatformKind.HIGH),
            step(26f, 32f, 15.4f, PlatformKind.TOP),
        ),
        theme = MapTheme(
            skyTop = 0xFF2E86C1.toInt(), skyBottom = 0xFFBEE7F5.toInt(), sun = 0xFFFFF3C4.toInt(),
            haze = 0xFFD6F1FB.toInt(),
            rockLight = 0xFF8D9AA5.toInt(), rockMid = 0xFF5D6B75.toInt(), rockDark = 0xFF3A464E.toInt(),
            foliage = 0xFF4E8C5A.toInt(),
            waterTop = 0xFF38C8D8.toInt(), waterDeep = 0xFF0B3C63.toInt(), foam = 0xFFEAFBFF.toInt(),
            accent = 0xFFFF6B57.toInt(),
        ),
    )

    val TREE = MapSpec(
        id = MapId.TREE, name = "거대 나무", tagline = "거목 위에서 뛰어내리는 정글 호수",
        price = 700, bounce = 1f,
        steps = listOf(
            step(9f, 54f, 7.9f, PlatformKind.LOW),
            step(14f, 46f, 10.5f, PlatformKind.MID),
            step(20f, 39f, 13.1f, PlatformKind.HIGH),
            step(30f, 31f, 16.5f, PlatformKind.TOP),
        ),
        theme = MapTheme(
            skyTop = 0xFF5FA777.toInt(), skyBottom = 0xFFE6F4C8.toInt(), sun = 0xFFFFF6B8.toInt(),
            haze = 0xFFDDF3CB.toInt(),
            rockLight = 0xFF8A6242.toInt(), rockMid = 0xFF6A4630.toInt(), rockDark = 0xFF42291B.toInt(),
            foliage = 0xFF2F7C43.toInt(),
            waterTop = 0xFF4FC79B.toInt(), waterDeep = 0xFF0C4A3D.toInt(), foam = 0xFFE9FFF2.toInt(),
            accent = 0xFFFFC94D.toInt(),
        ),
    )

    val CASTLE = MapSpec(
        id = MapId.CASTLE, name = "중세 성", tagline = "노을빛 성벽 위에서의 다이빙",
        price = 1200, bounce = 1f,
        steps = listOf(
            step(7f, 55f, 7.1f, PlatformKind.LOW),
            step(12f, 47f, 9.8f, PlatformKind.MID),
            step(18f, 40f, 12.4f, PlatformKind.HIGH),
            step(28f, 33f, 15.8f, PlatformKind.TOP),
        ),
        theme = MapTheme(
            skyTop = 0xFF2B1B4B.toInt(), skyBottom = 0xFFFF9B6B.toInt(), sun = 0xFFFFD27A.toInt(),
            haze = 0xFFF6C6A8.toInt(),
            rockLight = 0xFFB9AF9A.toInt(), rockMid = 0xFF8A7C68.toInt(), rockDark = 0xFF554A3E.toInt(),
            foliage = 0xFF4F6B46.toInt(),
            waterTop = 0xFF6F7FD8.toInt(), waterDeep = 0xFF1B1F52.toInt(), foam = 0xFFEFF0FF.toInt(),
            accent = 0xFFFF5D73.toInt(),
        ),
    )

    val TRAMPOLINE = MapSpec(
        id = MapId.TRAMPOLINE, name = "트램펄린 풀", tagline = "도약 탄성 보너스가 있는 수영장",
        price = 1600, bounce = 1.18f,
        steps = listOf(
            step(5f, 58f, 8.2f, PlatformKind.LOW),
            step(9f, 50f, 11.1f, PlatformKind.MID),
            step(14f, 43f, 13.9f, PlatformKind.HIGH),
            step(22f, 36f, 17.4f, PlatformKind.TOP),
        ),
        theme = MapTheme(
            skyTop = 0xFF21A3C9.toInt(), skyBottom = 0xFFDFF6FF.toInt(), sun = 0xFFFFF6C0.toInt(),
            haze = 0xFFE4FAFF.toInt(),
            rockLight = 0xFFE7EEF2.toInt(), rockMid = 0xFFC3D2DA.toInt(), rockDark = 0xFF8FA3AE.toInt(),
            foliage = 0xFF57B98A.toInt(),
            waterTop = 0xFF57DCF0.toInt(), waterDeep = 0xFF0C5C86.toInt(), foam = 0xFFF2FDFF.toInt(),
            accent = 0xFFFFD34D.toInt(),
        ),
    )

    val all: List<MapSpec> = listOf(CLIFF, TREE, CASTLE, TRAMPOLINE)

    fun of(id: MapId): MapSpec = all.first { it.id == id }
}

object StageRules {
    const val STEPS_PER_CYCLE = 4

    /** Landing zone half-width for a completion cycle: each full cycle narrows it visibly. */
    fun zoneHalfWidth(cycle: Int): Float = Math.max(0.72f, 2.6f - 0.34f * cycle)

    /** Coin/score multiplier grows with each completed cycle. */
    fun coinMultiplier(cycle: Int): Float = Math.min(5.5f, 1f + 0.5f * cycle)

    fun scoreMultiplier(cycle: Int): Float = 1f + 0.3f * cycle
}
