package kr.leejimin.flipdiving

import kr.leejimin.flipdiving.core.BuyResult
import kr.leejimin.flipdiving.core.DiverId
import kr.leejimin.flipdiving.core.Divers
import kr.leejimin.flipdiving.core.MapId
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Progress
import kr.leejimin.flipdiving.core.ProgressCodec
import kr.leejimin.flipdiving.core.Prize
import kr.leejimin.flipdiving.core.Rng
import kr.leejimin.flipdiving.core.SpinMachine
import kr.leejimin.flipdiving.core.Tricks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTest {
    @Test
    fun buyingADiverCostsCoinsAndSelectsIt() {
        val progress = Progress()
        progress.coins = 1000
        assertEquals(BuyResult.OK, progress.buyDiver(DiverId.BODYBUILDER))
        assertEquals(1000 - Divers.BODYBUILDER.price, progress.coins)
        assertTrue(DiverId.BODYBUILDER in progress.unlockedDivers)
        assertEquals(DiverId.BODYBUILDER, progress.selectedDiver)
        assertEquals(BuyResult.ALREADY_OWNED, progress.buyDiver(DiverId.BODYBUILDER))
        assertEquals(BuyResult.NOT_ENOUGH_COINS, progress.buyDiver(DiverId.PENGUIN))
        assertEquals(1000 - Divers.BODYBUILDER.price, progress.coins)
    }

    @Test
    fun buyingAMapUnlocksAndSelectsIt() {
        val progress = Progress()
        progress.coins = 800
        assertEquals(BuyResult.OK, progress.buyMap(MapId.TREE))
        assertEquals(MapId.TREE, progress.selectedMap)
        assertTrue(progress.selectMap(MapId.CLIFF))
        assertFalse(progress.selectMap(MapId.CASTLE))
        assertFalse(progress.selectDiver(DiverId.NINJA))
    }

    @Test
    fun bestScoreAndRecordsAreTracked() {
        val progress = Progress()
        progress.recordRun(MapId.CLIFF, score = 1200, flips = 2, entry = "PERFECT")
        progress.recordRun(MapId.TREE, score = 3000, flips = 4, entry = "GOOD")
        assertEquals(3000, progress.bestScore)
        assertEquals(1200, progress.bestScoreFor(MapId.CLIFF))
        assertEquals(3000, progress.bestScoreFor(MapId.TREE))
        assertEquals(2, progress.totalRuns)
        assertEquals(3000, progress.records.first().score)
        repeat(20) { progress.recordRun(MapId.CLIFF, 100 + it, 0, "OK") }
        assertEquals(12, progress.records.size)
    }

    @Test
    fun codecRoundTripKeepsEverything() {
        val progress = Progress()
        progress.coins = 6000
        progress.bestScore = 9876
        progress.soundOn = false
        progress.tutorialSeen = true
        progress.buyDiver(DiverId.NINJA)
        progress.buyMap(MapId.CASTLE)
        progress.unlockedTricks += Tricks.BOMB
        progress.recordRun(MapId.CASTLE, 4321, 3, "PERFECT")

        val restored = ProgressCodec.decode(ProgressCodec.encode(progress))
        assertEquals(progress.coins, restored.coins)
        assertEquals(progress.bestScore, restored.bestScore)
        assertEquals(false, restored.soundOn)
        assertEquals(true, restored.tutorialSeen)
        assertEquals(DiverId.NINJA, restored.selectedDiver)
        assertEquals(MapId.CASTLE, restored.selectedMap)
        assertTrue(DiverId.NINJA in restored.unlockedDivers)
        assertTrue(MapId.CASTLE in restored.unlockedMaps)
        assertTrue(Tricks.BOMB in restored.unlockedTricks)
        assertEquals(4321, restored.bestScoreFor(MapId.CASTLE))
        assertEquals(1, restored.records.size)
    }

    @Test
    fun codecFallsBackToDefaultsOnGarbage() {
        val restored = ProgressCodec.decode(
            mapOf("coins" to "abc", "diver" to "ghost", "map" to "atlantis", "unlockedTricks" to "bomb,nonsense")
        )
        assertEquals(320, restored.coins)
        assertEquals(DiverId.ROOKIE, restored.selectedDiver)
        assertEquals(MapId.CLIFF, restored.selectedMap)
        assertTrue(Tricks.BOMB in restored.unlockedTricks)
        assertFalse(restored.unlockedTricks.contains("nonsense"))
    }

    @Test
    fun resetClearsOwnershipButKeepsStarterKit() {
        val progress = Progress()
        progress.coins = 5000
        progress.buyDiver(DiverId.PENGUIN)
        progress.buyMap(MapId.TRAMPOLINE)
        progress.recordRun(MapId.CLIFF, 100, 1, "OK")
        progress.reset()
        assertEquals(320, progress.coins)
        assertEquals(0, progress.bestScore)
        assertEquals(setOf(DiverId.ROOKIE), progress.unlockedDivers)
        assertEquals(setOf(MapId.CLIFF), progress.unlockedMaps)
        assertEquals(0, progress.records.size)
    }
}

class SpinMachineTest {
    @Test
    fun spinCostsCoinsAndAwardsAPrize() {
        val progress = Progress()
        progress.coins = 1000
        val result = SpinMachine.spin(progress, Rng(5L))
        assertNotNull(result)
        val expected = 1000 - SpinMachine.COST + result!!.coinsAwarded
        assertEquals(expected, progress.coins)
        assertEquals(SpinMachine.COST, result.spent)
        assertTrue(result.slot in SpinMachine.slots.indices)
    }

    @Test
    fun sameSeedGivesSamePrize() {
        fun play(seed: Long): String {
            val progress = Progress()
            progress.coins = 2000
            val result = SpinMachine.spin(progress, Rng(seed))!!
            return result.slot.toString() + result.prize.label
        }
        assertEquals(play(99L), play(99L))
    }

    @Test
    fun cannotSpinWithoutCoins() {
        val progress = Progress()
        progress.coins = 10
        assertFalse(SpinMachine.canSpin(progress))
        assertNull(SpinMachine.spin(progress, Rng(1L)))
        assertEquals(10, progress.coins)
    }

    @Test
    fun prizesNeverDuplicateOwnedContent() {
        val progress = Progress()
        progress.coins = 100_000
        val rng = Rng(2026L)
        val unlockedTricks = mutableSetOf<String>()
        repeat(400) {
            val result = SpinMachine.spin(progress, rng) ?: return@repeat
            when (val prize = result.prize) {
                is Prize.TrickPrize -> {
                    assertTrue(progress.unlockedTricks.contains(prize.id))
                    unlockedTricks += prize.id
                }
                is Prize.Diver -> assertTrue(progress.unlockedDivers.contains(prize.id))
                is Prize.MapPrize -> assertTrue(progress.unlockedMaps.contains(prize.id))
                is Prize.Coins -> assertTrue(prize.amount > 0)
                Prize.Jackpot -> Unit
            }
        }
        // Eventually some specials are unlocked, and duplicates never appear.
        assertTrue(progress.unlockedTricks.size >= 3)
        assertEquals(progress.unlockedTricks.size, progress.unlockedTricks.toSet().size)
    }

    @Test
    fun soldOutSlotsFallBackToCoins() {
        val progress = Progress()
        progress.coins = 100_000
        progress.unlockedDivers += Divers.all.map { it.id }
        progress.unlockedMaps += Maps.all.map { it.id }
        progress.unlockedTricks += Tricks.all.map { it.id }
        val rng = Rng(11L)
        var sawFallback = false
        repeat(600) {
            val result = SpinMachine.spin(progress, rng) ?: return@repeat
            if (result.prize is Prize.Coins && result.slot != 0 && result.slot != 1 && result.slot != 3 && result.slot != 5) {
                sawFallback = true
            }
        }
        assertTrue("special slots should fall back to coins", sawFallback)
    }

}
