package kr.leejimin.flipdiving

import kr.leejimin.flipdiving.core.DivePhysics
import kr.leejimin.flipdiving.core.DiverSpec
import kr.leejimin.flipdiving.core.Divers
import kr.leejimin.flipdiving.core.EntryQuality
import kr.leejimin.flipdiving.core.GameEvent
import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.MapSpec
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Phase
import kr.leejimin.flipdiving.core.Pose3
import kr.leejimin.flipdiving.core.PoseKind
import kr.leejimin.flipdiving.core.Poser3
import kr.leejimin.flipdiving.core.Progress
import kr.leejimin.flipdiving.core.Ragdoll3
import kr.leejimin.flipdiving.core.Scoring
import kr.leejimin.flipdiving.core.StageRules
import kr.leejimin.flipdiving.core.TrickKind
import kr.leejimin.flipdiving.core.Tricks
import kr.leejimin.flipdiving.core.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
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
        quality = quality, coinMultiplier = StageRules.coinMultiplier(cycle), cycle = cycle,
        spec = Divers.ROOKIE, unlockedTricks = unlocked, collectedCoins = collected, backflip = backflip,
    )

    @Test
    fun entryQualityMultipliesTheDive() {
        assertTrue(score(quality = EntryQuality.PERFECT).total > score(quality = EntryQuality.GOOD).total)
        assertTrue(score(quality = EntryQuality.GOOD).total > score(quality = EntryQuality.OK).total)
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
        fun custom(spec: DiverSpec) = Scoring.scoreDive(
            height = 12f, flips = 1, tuckAtEntry = false, headFirst = true,
            quality = EntryQuality.GOOD, coinMultiplier = 1f, cycle = 0, spec = spec,
            unlockedTricks = setOf(Tricks.FRONT_FLIP),
        )
        assertTrue(custom(Divers.NINJA).coins > custom(Divers.BODYBUILDER).coins)
        assertTrue(custom(Divers.BODYBUILDER).total > custom(Divers.NINJA).total)
    }
}

class PoseTest {
    @Test
    fun posesKeepTheirShapeWhenPitched() {
        val spec = Divers.ROOKIE
        val stand = Poser3.pose(PoseKind.STAND, Vec3(2f, 5f, 0f), 0f, spec)
        val upsideDown = Poser3.pose(PoseKind.STAND, Vec3(2f, 5f, 0f), Math.PI.toFloat(), spec)
        val up = stand.head - stand.pelvis
        val down = upsideDown.head - upsideDown.pelvis
        assertTrue(up.y > 0f)
        assertTrue(down.y < 0f)
        assertEquals(up.length, down.length, 1e-3f)
        assertEquals(0f, upsideDown.head.z, 1e-4f)
    }

    @Test
    fun tuckBringsLimbsTowardsTheBody() {
        val spec = Divers.ROOKIE
        val layout = Poser3.pose(PoseKind.LAYOUT, Vec3.ZERO, 0f, spec)
        val tuck = Poser3.pose(PoseKind.TUCK, Vec3.ZERO, 0f, spec)
        fun spread(p: Pose3) = (p.footL - p.pelvis).length + (p.handL - p.pelvis).length
        assertTrue("tuck should be compact", spread(tuck) < spread(layout) * 0.75f)
    }

    @Test
    fun charactersScaleTheirPose() {
        val small = Poser3.pose(PoseKind.STAND, Vec3.ZERO, 0f, Divers.NINJA)
        val big = Poser3.pose(PoseKind.STAND, Vec3.ZERO, 0f, Divers.BODYBUILDER)
        assertTrue((big.head - big.pelvis).length > (small.head - small.pelvis).length)
    }
}

class RagdollTest {
    private fun dist(a: Vec3, b: Vec3) = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z))

    @Test
    fun limbsKeepTheirLengthAndStayAfloat() {
        val pose = Poser3.pose(PoseKind.TUCK, Vec3(10f, 2f, 0f), 1.2f, Divers.ROOKIE)
        val ragdoll = Ragdoll3.fromPose(pose, Vec3(6f, -4f, 0f), 6f)
        repeat(120) { ragdoll.step(1f / 60f) }
        val after = ragdoll.pose()
        val neckPelvis = dist(after.neck, after.pelvis)
        assertTrue("neck-pelvis $neckPelvis", neckPelvis in 0.25f..0.9f)
        val kneeFoot = dist(after.kneeL, after.footL)
        assertTrue("knee-foot $kneeFoot", kneeFoot in 0.15f..0.8f)
        for (point in listOf(after.head, after.pelvis, after.handL, after.footR)) {
            assertTrue(point.y.isFinite() && point.x.isFinite() && point.z.isFinite())
            assertTrue("point sank too far: ${point.y}", point.y > Ragdoll3.SEABED_Y)
        }
    }

    @Test
    fun ragdollFallsWhenAboveWater() {
        val pose = Poser3.pose(PoseKind.LAYOUT, Vec3(4f, 12f, 0f), 0f, Divers.ROOKIE)
        val ragdoll = Ragdoll3.fromPose(pose, Vec3(2f, 0f, 0f), 0f)
        val start = ragdoll.point(Ragdoll3.Joint.PELVIS).y
        repeat(60) { ragdoll.step(1f / 60f) }
        assertTrue(ragdoll.point(Ragdoll3.Joint.PELVIS).y < start)
    }

    @Test
    fun ragdollSettlesOnTheSurfaceInsteadOfLaunching() {
        val pose = Poser3.pose(PoseKind.LAYOUT, Vec3(3f, 1.2f, 0f), 0f, Divers.ROOKIE)
        val ragdoll = Ragdoll3.fromPose(pose, Vec3(2f, -3f, 0f), 0f)
        repeat(150) { ragdoll.step(1f / 60f) }
        assertTrue(ragdoll.point(Ragdoll3.Joint.PELVIS).y < 2.5f)
    }

    @Test
    fun bellyFlopActuallyPlungesUnderAndFloatsBackUp() {
        // The old build pinned every joint onto y = 0.02, so the body never went under.
        val pose = Poser3.pose(PoseKind.LAYOUT, Vec3(8f, 1.4f, 0f), 1.4f, Divers.ROOKIE)
        val ragdoll = Ragdoll3.fromPose(pose, Vec3(9f, -9f, 0f), 4f)
        var deepestMean = 0f
        repeat(90) {
            ragdoll.step(1f / 60f)
            deepestMean = Math.max(deepestMean, ragdoll.centre.y)
        }
        // Deepest point of the body is at least half a metre under the surface...
        assertTrue("body never went under (deepest ${ragdoll.deepest})", ragdoll.deepest > 0.5f)
        // ...and by the end it is back at the surface, not stuck on the sea bed.
        repeat(120) { ragdoll.step(1f / 60f) }
        assertTrue("body stayed under (centre ${ragdoll.centre.y})", ragdoll.centre.y > -0.6f)
        assertTrue("body flew out of the water (centre ${ragdoll.centre.y})", ragdoll.centre.y < 0.8f)
        for (joint in Ragdoll3.Joint.entries) {
            assertTrue("${joint} below the sea bed", ragdoll.point(joint).y >= Ragdoll3.SEABED_Y - 0.01f)
        }
    }
}

class SessionTest {
    private fun newSession(map: MapSpec = Maps.CLIFF, progress: Progress = Progress()): GameSession {
        progress.unlockedMaps += map.id
        return GameSession(progress, map, Divers.ROOKIE, seed = 42L)
    }

    private fun selectBomb(session: GameSession) {
        session.progress.unlockedTricks += Tricks.BOMB
        session.selectTrick(TrickKind.BOMB)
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

    private fun advanceToReady(session: GameSession) {
        var guard = 0
        while (session.phase != Phase.READY && guard++ < 3000) session.update(1f / 60f)
    }

    @Test
    fun aimingChargesAndLaunches() {
        val session = newSession()
        assertEquals(Phase.READY, session.phase)
        session.press(0.8f)
        assertEquals(Phase.AIMING, session.phase)
        repeat(30) { session.update(1f / 60f) }
        assertTrue(session.power > 0f)
        session.drainEvents()
        session.release()
        assertEquals(Phase.FLYING, session.phase)
        assertTrue(session.diverVel.y > 0f)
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
    fun bombDiveScoresSubmergesAndAdvances() {
        val session = newSession()
        selectBomb(session)
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        simulateUntilNotFlying(session)
        assertEquals(Phase.SUBMERGED, session.phase)
        val score = session.lastScore
        assertNotNull(score)
        assertEquals(EntryQuality.PERFECT, score!!.quality)
        assertTrue(score.total > 0)
        assertTrue(session.progress.coins > 320)
        assertTrue(session.collectedCoins > 0)

        advanceToReady(session)
        assertEquals(1, session.stepIndex)
        assertEquals(10f, session.step.height, 0.01f)
    }

    @Test
    fun fourHeightsCompleteACycleAndTightenTheBuoys() {
        val session = newSession()
        selectBomb(session)
        val zoneAtStart = session.zoneHalf
        repeat(4) {
            val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
            aimAndJump(session, target)
            simulateUntilNotFlying(session)
            assertEquals("dive ${it + 1} should land", Phase.SUBMERGED, session.phase)
            advanceToReady(session)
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
        selectBomb(session)
        session.press(0.8f)
        session.release()
        simulateUntilNotFlying(session)
        assertEquals(Phase.CRASHED, session.phase)
        assertNotNull(session.ragdoll)
        assertTrue(session.lastReason.contains("부표"))
        assertEquals(0, session.runScore)
        var guard = 0
        while (session.phase != Phase.FINISHED && guard++ < 900) session.update(1f / 60f)
        assertEquals(Phase.FINISHED, session.phase)
        assertEquals(1, session.progress.totalRuns)
    }

    @Test
    fun tuckingSpinsFasterAndReleasingBrakes() {
        val session = newSession()
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        session.update(1f / 60f)
        val before = abs(session.angularVel)
        session.press(0.8f)
        repeat(40) { session.update(1f / 60f) }
        val tucked = abs(session.angularVel)
        assertTrue("tuck should spin faster (before $before, tucked $tucked)", tucked > before * 1.6f)
        // Tucked spin stays in the readable window instead of the old 3.8 flips/sec blur.
        val tuckedRevs = tucked / (2f * PI.toFloat())
        assertTrue("tucked at $tuckedRevs rev/s", tuckedRevs in 1.3f..1.9f)
        session.release()
        repeat(60) { session.update(1f / 60f) }
        val drift = abs(session.angularVel) / (2f * PI.toFloat())
        assertTrue("opening should brake to a drift (was $tuckedRevs, now $drift rev/s)", drift < 0.6f)
        assertTrue("opening should not stop dead ($drift rev/s)", drift > 0.15f)
    }

    @Test
    fun entryIsJudgedAtTheWaterSurfaceNotAFathomUnder() {
        val session = newSession()
        selectBomb(session)
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        var lastY = Float.MAX_VALUE
        var guard = 0
        while (session.phase == Phase.FLYING && guard++ < 4000) {
            lastY = session.diverPos.y
            session.update(1f / 120f)
        }
        assertEquals(Phase.SUBMERGED, session.phase)
        // The centre of mass was still at the surface plane when the entry was called, instead of
        // a metre under the water as in v2.0.0.
        assertTrue("judged at y=$lastY", lastY >= DivePhysics.entryHeight(0f) - 0.01f)
        assertTrue("judged at y=$lastY", lastY < DivePhysics.ENTRY_Y + 0.35f)
        assertEquals(DivePhysics.ENTRY_Y, session.entryPoint.y, 0.02f)
        assertEquals(session.splashX, session.entryPoint.x, 0.02f)
    }

    @Test
    fun cleanEntryGlidesUnderAndSurfacesForTheCheer() {
        val session = newSession()
        selectBomb(session)
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        simulateUntilNotFlying(session)
        assertEquals(Phase.SUBMERGED, session.phase)
        var deepest = 0f
        var guard = 0
        while (session.phase == Phase.SUBMERGED && guard++ < 2000) {
            session.update(1f / 120f)
            deepest = Math.min(deepest, session.diverPos.y)
        }
        assertEquals(Phase.LANDED, session.phase)
        assertTrue("the dive should go under the surface, deepest $deepest", deepest < -0.35f)
        assertTrue("the dive should not sink to the sea bed, deepest $deepest", deepest > -3.5f)
        assertEquals(0.75f, session.diverPos.y, 0.01f)
    }

    @Test
    fun aimGaugeSweepsInAboutASecond() {
        val session = newSession()
        session.press(0.8f)
        var elapsed = 0f
        while (session.power < 0.999f && elapsed < 5f) {
            session.update(1f / 120f)
            elapsed += 1f / 120f
        }
        assertTrue("gauge took ${elapsed}s for a full sweep", elapsed in 0.9f..1.25f)
        assertEquals(GameSession.POWER_CYCLE, elapsed, 0.05f)
    }

    @Test
    fun backflipTrickReversesTheRotation() {
        val session = newSession()
        session.progress.unlockedTricks += Tricks.BACK_FLIP
        assertTrue(session.selectTrick(TrickKind.BACK))
        val target = DivePhysics.powerForDistance(session.step, session.zoneCenter, session.spec, session.map.bounce)
        aimAndJump(session, target)
        session.update(1f / 60f)
        assertTrue(session.angularVel < 0f)

        val front = newSession()
        val frontTarget = DivePhysics.powerForDistance(front.step, front.zoneCenter, front.spec, front.map.bounce)
        aimAndJump(front, frontTarget)
        front.update(1f / 60f)
        assertTrue(front.angularVel > 0f)
    }

    @Test
    fun lockedTricksCannotBeSelected() {
        val session = newSession()
        assertTrue(!session.selectTrick(TrickKind.BACK))
        assertEquals(TrickKind.FRONT, session.trick)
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
        selectBomb(session)
        aimAndJump(session, 0.99f)
        simulateUntilNotFlying(session)
        assertEquals(Phase.CRASHED, session.phase)
        assertNull(session.lastScore)
    }
}
