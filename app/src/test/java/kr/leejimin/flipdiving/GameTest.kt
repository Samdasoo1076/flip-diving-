package kr.leejimin.flipdiving

import kr.leejimin.flipdiving.core.DivePhysics
import kr.leejimin.flipdiving.core.Divers
import kr.leejimin.flipdiving.core.EntryQuality
import kr.leejimin.flipdiving.core.GameEvent
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Phase
import kr.leejimin.flipdiving.core.Poser
import kr.leejimin.flipdiving.core.PoseKind
import kr.leejimin.flipdiving.core.Progress
import kr.leejimin.flipdiving.core.Ragdoll
import kr.leejimin.flipdiving.core.Scoring
import kr.leejimin.flipdiving.core.StageRules
import kr.leejimin.flipdiving.core.Tricks
import kr.leejimin.flipdiving.core.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class ScoringTest {
    private fun score(
        flips: Int = 2,
        tuck: Boolean = false,
        headFirst: Boolean = true,
        quality: EntryQuality = EntryQuality.PERFECT,
        cycle: Int = 0,
        unlocked: Set<String> = setOf(Tricks.FRONT_FLIP),
        collected: Int = 0,
        backflip: Boolean = false,
    ) = Scoring.scoreDive(
        height = 10f, flips = flips, tuckAtEntry = tuck, headFirst = headFirst,
        quality = quality, coinMultiplier = StageRules.coinMultiplier(cycle), cycle = cycle, spec = Divers.ROOKIE,
        unlockedTricks = unlocked, collectedCoins = collected, backflip = backflip,
    )

    @Test
    fun entryQualityMultipliesTheDive() {
        val perfect = score(quality = EntryQuality.PERFECT)
        val good = score(quality = EntryQuality.GOOD)
        val ok = score(quality = EntryQuality.OK)
        assertTrue(perfect.total > good.total)
        assertTrue(good.total > ok.total)
        assertEquals(0, score(quality = EntryQuality.FAIL).total)
    }

    @Test
    fun flipsAndHeadFirstAddPoints() {
        assertTrue(score(flips = 2).total > score(flips = 1).total)
        assertTrue(score(headFirst = true).total > score(headFirst = false).total)
    }

    @Test
    fun laterCyclesAreWorthMore() {
        assertTrue(score(cycle = 3).total > score(cycle = 1).total)
        assertTrue(score(cycle = 2).coins > score(cycle = 0).coins)
    }

    @Test
    fun bombRequiresTuckAndUnlock() {
        val without = score(tuck = true)
        assertTrue(without.trickNames.none { it == "폭탄 입수" })
        val unlocked = score(tuck = true, unlocked = setOf(Tricks.FRONT_FLIP, Tricks.BOMB))
        assertTrue(unlocked.trickNames.contains("폭탄 입수"))
        assertTrue(unlocked.total > without.total)
        // Tucking into a GOOD entry is not a bomb.
        val sloppy = score(tuck = true, quality = EntryQuality.GOOD, unlocked = setOf(Tricks.FRONT_FLIP, Tricks.BOMB))
        assertTrue(sloppy.trickNames.none { it == "폭탄 입수" })
    }

    @Test
    fun layoutAndQuadAndBlindTricksPayOut() {
        val layout = score(flips = 0, unlocked = setOf(Tricks.FRONT_FLIP, Tricks.LAYOUT))
        assertTrue(layout.trickNames.contains("스트레이트"))
        val quad = score(flips = 4, unlocked = setOf(Tricks.FRONT_FLIP, Tricks.QUAD))
        assertTrue(quad.trickNames.contains("쿼드 스핀"))
        val blind = score(flips = 2, headFirst = true, unlocked = setOf(Tricks.FRONT_FLIP, Tricks.BLIND))
        assertTrue(blind.trickNames.contains("블라인드 다이브"))
        val plain = score(flips = 2, headFirst = true, unlocked = setOf(Tricks.FRONT_FLIP))
        assertTrue(blind.total > plain.total)
    }

    @Test
    fun backflipIsNamedAndPaidOnlyWhenUnlocked() {
        val locked = score(backflip = true)
        assertTrue(locked.trickNames.contains("뒤돌기"))
        val unlocked = score(backflip = true, unlocked = setOf(Tricks.FRONT_FLIP, Tricks.BACK_FLIP))
        assertTrue(unlocked.trickNames.contains("뒤돌기"))
        assertTrue(unlocked.total > locked.total)
    }

    @Test
    fun collectedCoinsAreAddedToPayout() {
        assertEquals(300, score(collected = 300).coins - score(collected = 0).coins)
    }

    @Test
    fun lighterDiversEarnMoreCoinsHeavierOnesMorePoints() {
        fun custom(spec: kr.leejimin.flipdiving.core.DiverSpec) = Scoring.scoreDive(
            height = 12f, flips = 1, tuckAtEntry = false, headFirst = true,
            quality = EntryQuality.GOOD, coinMultiplier = 1f, cycle = 0, spec = spec,
            unlockedTricks = setOf(Tricks.FRONT_FLIP),
        )
        val ninja = custom(Divers.NINJA)
        val builder = custom(Divers.BODYBUILDER)
        assertTrue(ninja.coins > builder.coins)
        assertTrue(builder.total > ninja.total)
    }
}

class RagdollTest {
    @Test
    fun limbsKeepTheirLengthAndStayAfloat() {
        val spec = Divers.ROOKIE
        val pose = Poser.pose(PoseKind.TUCK, Vec2(10f, 2f), 1.2f, spec)
        val ragdoll = Ragdoll.fromPose(pose, Vec2(6f, -4f), 6f)
        repeat(120) { ragdoll.step(1f / 60f) }
        val after = ragdoll.pose()
        fun dist(a: Vec2, b: Vec2) = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
        // Neck-to-pelvis and knee-to-foot should stay roughly rigid.
        val neckPelvis = dist(after.neck, after.pelvis)
        assertTrue("neck-pelvis $neckPelvis", neckPelvis in 0.25f..0.85f)
        val kneeFoot = dist(after.kneeL, after.footL)
        assertTrue("knee-foot $kneeFoot", kneeFoot in 0.15f..0.75f)
        for (point in listOf(after.head, after.pelvis, after.handL, after.footR)) {
            assertTrue(point.y.isFinite() && point.x.isFinite())
            assertTrue("point sank too far: ${point.y}", point.y > -2.3f)
        }
    }

    @Test
    fun ragdollFallsWhenAboveWater() {
        val pose = Poser.pose(PoseKind.LAYOUT, Vec2(4f, 12f), 0f, Divers.ROOKIE)
        val ragdoll = Ragdoll.fromPose(pose, Vec2(2f, 0f), 0f)
        val start = ragdoll.point(Ragdoll.Joint.PELVIS).y
        repeat(60) { ragdoll.step(1f / 60f) }
        assertTrue(ragdoll.point(Ragdoll.Joint.PELVIS).y < start)
    }
}

class SessionTest {
    private fun newSession(map: kr.leejimin.flipdiving.core.MapSpec = Maps.CLIFF, progress: Progress = Progress()): GameSession {
        progress.unlockedMaps += map.id
        return GameSession(progress, map, Divers.ROOKIE, seed = 42L)
    }

    private fun aimAndJump(session: GameSession, targetPower: Float) {
        session.press(0.8f)
        var guard = 0
        while (session.power < targetPower - 0.003f && guard++ < 4000) session.update(1f / 120f)
        session.release()
    }

    private fun simulateUntilNotFlying(session: GameSession) {
        var guard = 0
        while (session.phase == Phase.FLYING && guard++ < 4000) session.update(1f / 120f)
    }

    @Test
    fun aimingChargesAndLaunches() {
        val session = newSession()
        assertEquals(Phase.READY, session.phase)
        session.press(0.8f)
        assertEquals(Phase.AIMING, session.phase)
        repeat(30) { session.update(1f / 60f) }
        assertTrue(session.power > 0f)
        val events = session.drainEvents()
        session.release()
        assertEquals(Phase.FLYING, session.phase)
        assertTrue(session.diverVel.y > 0f)
        assertTrue(events.isEmpty())
        assertTrue(session.drainEvents().contains(GameEvent.Whoosh))
    }

    @Test
    fun aimingPowerPingPongsBetweenZeroAndOne() {
        val session = newSession()
        session.press(0.8f)
        var max = 0f
        repeat(300) {
            session.update(1f / 60f)
            max = Math.max(max, session.power)
        }
        assertEquals(1f, max, 0.02f)
        assertTrue(session.power < 1f)
    }

    @Test
    fun deadCentreDiveScoresAndAdvances() {
        val session = newSession()
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        simulateUntilNotFlying(session)
        assertEquals(Phase.LANDED, session.phase)
        val score = session.lastScore
        assertNotNull(score)
        assertEquals(EntryQuality.PERFECT, score!!.quality)
        assertTrue(score.total > 0)
        assertTrue(session.runScore > 0)
        assertTrue(session.progress.coins > 320)
        assertTrue(session.collectedCoins > 0)
        assertTrue(session.entries.size == 1 && session.entries[0].success)

        // After a moment the game moves on to the next height.
        repeat(120) { session.update(1f / 60f) }
        assertEquals(Phase.READY, session.phase)
        assertEquals(1, session.stepIndex)
        assertEquals(10f, session.step.height, 0.01f)
    }

    @Test
    fun fourHeightsCompleteACycleAndTightenTheBuoys() {
        val session = newSession()
        val zoneAtStart = session.zoneHalf
        repeat(4) {
            val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
            aimAndJump(session, target)
            simulateUntilNotFlying(session)
            assertEquals("dive ${it + 1} should land", Phase.LANDED, session.phase)
            repeat(110) { session.update(1f / 60f) }
        }
        assertEquals(1, session.cycle)
        assertEquals(0, session.stepIndex)
        assertEquals(6f, session.step.height, 0.01f)
        assertTrue(session.zoneHalf < zoneAtStart)
        assertEquals(4, session.entries.size)
    }

    @Test
    fun shortJumpMissesTheZoneAndCrashesIntoARagdoll() {
        val session = newSession()
        session.press(0.8f)
        session.release() // power still 0 -> splashes down short of the buoys
        simulateUntilNotFlying(session)
        assertEquals(Phase.CRASHED, session.phase)
        assertNotNull(session.ragdoll)
        assertTrue(session.lastReason.contains("부표"))
        assertEquals(0, session.runScore)
        var guard = 0
        while (session.phase != Phase.FINISHED && guard++ < 600) session.update(1f / 60f)
        assertEquals(Phase.FINISHED, session.phase)
        assertEquals(1, session.progress.totalRuns)
    }

    @Test
    fun tuckingSpinsFasterThanLayingOut() {
        val session = newSession()
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        session.update(1f / 60f)
        session.press(0.8f)
        repeat(20) { session.update(1f / 60f) }
        val tucked = abs(session.angularVel)
        assertTrue("tucked spin $tucked", tucked > 3f)
        session.release()
        repeat(30) { session.update(1f / 60f) }
        assertTrue(abs(session.angularVel) < tucked)
    }

    @Test
    fun backflipOnlyAvailableWhenTrickUnlocked() {
        val progress = Progress()
        val session = GameSession(progress, Maps.CLIFF, Divers.ROOKIE, 7L)
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        session.press(0.1f) // left side, trick not unlocked yet
        repeat(5) { session.update(1f / 60f) }
        assertTrue(session.angularVel > 0f)

        progress.unlockedTricks += Tricks.BACK_FLIP
        val second = GameSession(progress, Maps.CLIFF, Divers.ROOKIE, 8L)
        aimAndJump(second, target)
        second.press(0.1f)
        repeat(5) { second.update(1f / 60f) }
        assertTrue(second.angularVel < 0f)
    }

    @Test
    fun previewFollowsTheAim() {
        val session = newSession()
        session.press(0.8f)
        repeat(40) { session.update(1f / 60f) }
        val arc = session.previewArc(12)
        assertEquals(12, arc.size)
        assertTrue(session.previewDistance() > DivePhysics.STAND_X)
        assertTrue(session.previewApex() > session.step.height)
    }

    @Test
    fun tooMuchPowerOvershootsTheZone() {
        val session = newSession()
        aimAndJump(session, 0.99f)
        simulateUntilNotFlying(session)
        assertEquals(Phase.CRASHED, session.phase)
        assertNull(session.lastScore)
    }
}
