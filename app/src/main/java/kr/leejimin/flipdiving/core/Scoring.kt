package kr.leejimin.flipdiving.core

data class Trick(
    val id: String,
    val name: String,
    val description: String,
    val bonus: Int,
)

object Tricks {
    const val FRONT_FLIP = "front_flip"
    const val BACK_FLIP = "back_flip"
    const val BOMB = "bomb"
    const val LAYOUT = "layout"
    const val QUAD = "quad"
    const val BLIND = "blind"

    val FRONT = Trick(FRONT_FLIP, "앞돌기", "공중에서 눌러 앞으로 회전", 0)
    val BACK = Trick(BACK_FLIP, "뒤돌기", "왼쪽을 눌러 뒤로 회전 (+80)", 80)
    val BOMB_TRICK = Trick(BOMB, "폭탄 입수", "몸을 말아 수직 입수 (+450)", 450)
    val LAYOUT_TRICK = Trick(LAYOUT, "스트레이트", "회전 없이 각 잡고 입수 (+200)", 200)
    val QUAD_TRICK = Trick(QUAD, "쿼드 스핀", "4바퀴 이상 회전 (+600)", 600)
    val BLIND_TRICK = Trick(BLIND, "블라인드 다이브", "2바퀴 이상 머리 입수 (+300)", 300)

    val all: List<Trick> = listOf(FRONT, BACK, BOMB_TRICK, LAYOUT_TRICK, QUAD_TRICK, BLIND_TRICK)

    fun of(id: String): Trick = all.first { it.id == id }
}

data class DiveScore(
    val base: Int,
    val flipPoints: Int,
    val trickNames: List<String>,
    val trickPoints: Int,
    val quality: EntryQuality,
    val headFirst: Boolean,
    val flips: Int,
    val height: Float,
    val total: Int,
    val coins: Int,
    val bomb: Boolean,
    val collectedCoins: Int,
)

object Scoring {
    /**
     * @param flips completed 360° rotations
     * @param tuckAtEntry the diver was still tucked when touching the water
     * @param quality entry-angle quality (FAIL means the dive is not scored)
     */
    fun scoreDive(
        height: Float,
        flips: Int,
        tuckAtEntry: Boolean,
        headFirst: Boolean,
        quality: EntryQuality,
        coinMultiplier: Float,
        cycle: Int,
        spec: DiverSpec,
        unlockedTricks: Set<String>,
        collectedCoins: Int = 0,
        backflip: Boolean = false,
    ): DiveScore {
        val base = (120f + height * 22f).toInt()
        val flipPoints = flips * 140
        val tricks = mutableListOf<String>()
        var trickPoints = 0

        if (flips > 0) tricks += if (backflip) "뒤돌기" else "앞돌기"
        if (backflip && flips > 0 && Tricks.BACK_FLIP in unlockedTricks) trickPoints += Tricks.BACK.bonus
        if (quality == EntryQuality.FAIL) {
            return DiveScore(
                base = base, flipPoints = 0, trickNames = tricks, trickPoints = 0,
                quality = quality, headFirst = headFirst, flips = flips, height = height,
                total = 0, coins = 0, bomb = false, collectedCoins = collectedCoins,
            )
        }
        if (Tricks.BOMB in unlockedTricks && tuckAtEntry && quality == EntryQuality.PERFECT) {
            tricks += Tricks.BOMB_TRICK.name
            trickPoints += Tricks.BOMB_TRICK.bonus
        }
        if (Tricks.LAYOUT in unlockedTricks && flips == 0) {
            tricks += Tricks.LAYOUT_TRICK.name
            trickPoints += Tricks.LAYOUT_TRICK.bonus
        }
        if (Tricks.QUAD in unlockedTricks && flips >= 4) {
            tricks += Tricks.QUAD_TRICK.name
            trickPoints += Tricks.QUAD_TRICK.bonus
        }
        if (Tricks.BLIND in unlockedTricks && flips >= 2 && headFirst) {
            tricks += Tricks.BLIND_TRICK.name
            trickPoints += Tricks.BLIND_TRICK.bonus
        }
        val raw = (base + flipPoints + trickPoints).toFloat() * quality.multiplier *
            (if (headFirst) 1.12f else 1f) * StageRules.scoreMultiplier(cycle) * spec.massFactor()
        val total = Math.max(0, raw.toInt())
        val coins = Math.round(
            (6f + flips * 8f + quality.coinBonus) * coinMultiplier * spec.coinFactor()
        ) + collectedCoins
        return DiveScore(
            base = base, flipPoints = flipPoints, trickNames = tricks, trickPoints = trickPoints,
            quality = quality, headFirst = headFirst, flips = flips, height = height,
            total = total, coins = coins, bomb = tuckAtEntry, collectedCoins = collectedCoins,
        )
    }

    /** Heavier divers get a small score bonus, light ones a coin bonus. */
    private fun DiverSpec.massFactor(): Float = 0.95f + mass / 1000f

    private fun DiverSpec.coinFactor(): Float = 1.0f + (70f - mass) / 400f

    fun flipLabel(flips: Int): String = when {
        flips <= 0 -> ""
        flips == 1 -> "1x FLIP"
        else -> "${flips}x FLIP"
    }
}
