package kr.leejimin.flipdiving.core

/** Small deterministic LCG so spin results can be tested with a fixed seed. */
class Rng(seed: Long) {
    private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed

    fun nextLong(): Long {
        state = state * 6364136223846793005L + 1442695040888963407L
        var z = state
        z = (z xor (z ushr 33))
        z *= -49064778989728563L
        z = (z xor (z ushr 33))
        return z
    }

    fun nextFloat(): Float = ((nextLong() ushr 40).toFloat() / (1 shl 24).toFloat())

    fun nextBoolean(): Boolean = (nextLong() and 1L) == 1L

    fun nextInt(bound: Int): Int = if (bound <= 0) 0 else ((nextLong() ushr 1) % bound).toInt()

    fun <T> pick(list: List<T>): T? = if (list.isEmpty()) null else list[nextInt(list.size)]
}

sealed class Prize(val label: String) {
    data class Coins(val amount: Int) : Prize("$amount 코인")
    data class Diver(val id: DiverId) : Prize(Divers.of(id).name)
    data class MapPrize(val id: MapId) : Prize(Maps.of(id).name)
    data class TrickPrize(val id: String) : Prize(Tricks.of(id).name)
    object Jackpot : Prize("잭팟")
}

data class SpinResult(
    val slot: Int,
    val prize: Prize,
    val coinsAwarded: Int,
    val spent: Int,
)

/**
 * The prize wheel. Slot positions are fixed so the UI wheel and the draw stay in sync; when a
 * slot's special prize is sold out it falls back to coins so a spin is never wasted.
 */
object SpinMachine {
    const val COST = 150
    const val JACKPOT_COINS = 1200

    data class Slot(val label: String, val weight: Int, val kind: Kind)
    enum class Kind { COIN_50, COIN_100, COIN_200, COIN_500, TRICK, DIVER, MAP, JACKPOT }

    val slots: List<Slot> = listOf(
        Slot("50", 18, Kind.COIN_50),
        Slot("100", 17, Kind.COIN_100),
        Slot("트릭", 10, Kind.TRICK),
        Slot("200", 14, Kind.COIN_200),
        Slot("다이버", 6, Kind.DIVER),
        Slot("500", 8, Kind.COIN_500),
        Slot("맵", 5, Kind.MAP),
        Slot("잭팟", 3, Kind.JACKPOT),
    )

    fun canSpin(progress: Progress): Boolean = progress.coins >= COST

    fun spin(progress: Progress, rng: Rng): SpinResult? {
        if (!canSpin(progress)) return null
        val totalWeight = slots.sumOf { it.weight }
        var ticket = rng.nextInt(totalWeight)
        var index = 0
        while (index < slots.size - 1 && ticket >= slots[index].weight) {
            ticket -= slots[index].weight
            index++
        }
        progress.coins -= COST
        val slot = slots[index]
        val prize: Prize
        var coinsAwarded = 0
        when (slot.kind) {
            Kind.COIN_50 -> { coinsAwarded = 50; prize = Prize.Coins(50) }
            Kind.COIN_100 -> { coinsAwarded = 100; prize = Prize.Coins(100) }
            Kind.COIN_200 -> { coinsAwarded = 200; prize = Prize.Coins(200) }
            Kind.COIN_500 -> { coinsAwarded = 500; prize = Prize.Coins(500) }
            Kind.TRICK -> {
                val locked = Tricks.all.filter { it.id !in progress.unlockedTricks }
                val chosen = rng.pick(locked)
                if (chosen != null) {
                    progress.addTrick(chosen.id)
                    prize = Prize.TrickPrize(chosen.id)
                } else {
                    coinsAwarded = 250
                    prize = Prize.Coins(250)
                }
            }
            Kind.DIVER -> {
                val locked = Divers.all.filter { it.id !in progress.unlockedDivers }
                val chosen = rng.pick(locked)
                if (chosen != null) {
                    progress.unlockedDivers += chosen.id
                    prize = Prize.Diver(chosen.id)
                } else {
                    coinsAwarded = 350
                    prize = Prize.Coins(350)
                }
            }
            Kind.MAP -> {
                val locked = Maps.all.filter { it.id !in progress.unlockedMaps }
                val chosen = rng.pick(locked)
                if (chosen != null) {
                    progress.unlockedMaps += chosen.id
                    prize = Prize.MapPrize(chosen.id)
                } else {
                    coinsAwarded = 600
                    prize = Prize.Coins(600)
                }
            }
            Kind.JACKPOT -> { coinsAwarded = JACKPOT_COINS; prize = Prize.Jackpot }
        }
        progress.coins += coinsAwarded
        progress.totalCoinsEarned += coinsAwarded
        return SpinResult(index, prize, coinsAwarded, COST)
    }
}
