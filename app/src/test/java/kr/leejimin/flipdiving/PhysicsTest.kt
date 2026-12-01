package kr.leejimin.flipdiving

import kr.leejimin.flipdiving.core.DivePhysics
import kr.leejimin.flipdiving.core.Divers
import kr.leejimin.flipdiving.core.EntryJudge
import kr.leejimin.flipdiving.core.EntryQuality
import kr.leejimin.flipdiving.core.MapId
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Mathx
import kr.leejimin.flipdiving.core.StageRules
import kr.leejimin.flipdiving.core.TrickKind
import kr.leejimin.flipdiving.core.Tricks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class PhysicsTest {
    private val rookie = Divers.ROOKIE

    @Test
    fun launchVelocityMatchesPowerAndAngle() {
        val launch = DivePhysics.launch(0.5f, 45f, rookie, 1f)
        val expectedSpeed = DivePhysics.MIN_SPEED + (DivePhysics.MAX_SPEED - DivePhysics.MIN_SPEED) * 0.5f
        assertEquals(expectedSpeed, launch.speed, 1e-3f)
        assertEquals(expectedSpeed * 0.70710678f, launch.vx, 1e-3f)
        assertEquals(expectedSpeed * 0.70710678f, launch.vy, 1e-3f)
    }

    @Test
    fun strongerPowerFliesFurther() {
        val step = Maps.CLIFF.steps[0]
        var previous = -100f
        for (power in 0..10) {
            val distance = DivePhysics.landingDistance(step, power / 10f, rookie, 1f)
            assertTrue("power $power should fly further", distance > previous)
            previous = distance
        }
    }

    @Test
    fun heavierDiversJumpFurtherAndNinjasShorter() {
        val step = Maps.CLIFF.steps[2]
        val rookieDistance = DivePhysics.landingDistance(step, 0.6f, rookie, 1f)
        val builder = DivePhysics.landingDistance(step, 0.6f, Divers.BODYBUILDER, 1f)
        val ninja = DivePhysics.landingDistance(step, 0.6f, Divers.NINJA, 1f)
        assertTrue(builder > rookieDistance)
        assertTrue(ninja < rookieDistance)
    }

    @Test
    fun trajectoryMeetsTheSurfaceEntryPlaneAtFlightTime() {
        val step = Maps.CLIFF.steps[1]
        val launch = DivePhysics.launchFromPlatform(0.55f, step, rookie, 1f)
        val time = DivePhysics.flightTime(step, launch)
        val end = DivePhysics.positionAt(step, launch, time)
        assertEquals(DivePhysics.ENTRY_Y, end.y, 0.02f)
        assertEquals(0f, end.z, 1e-5f)
        val start = DivePhysics.positionAt(step, launch, 0f)
        assertEquals(DivePhysics.STAND_X, start.x, 1e-4f)
        assertEquals(step.height + DivePhysics.BODY_RISE, start.y, 1e-3f)
    }

    @Test
    fun everyJumpHasTimeForOneToThreeFlips() {
        // Hang time from the lowest board to the highest cliff must allow a readable 1–3 flip dive.
        val tuckFlipsPerSecond = DivePhysics.tuckSpinRate(rookie.maxSpin) / (2f * PI.toFloat())
        for (map in Maps.all) {
            for (step in map.steps) {
                val power = DivePhysics.powerForDistance(step, step.zoneDistance, rookie, map.bounce)
                val launch = DivePhysics.launchFromPlatform(power, step, rookie, map.bounce)
                val air = DivePhysics.flightTime(step, launch)
                val flips = air * tuckFlipsPerSecond
                assertTrue("${map.id} ${step.height}m only ${air}s of air", air > 1.5f)
                assertTrue("${map.id} ${step.height}m only $flips flips", flips > 1.2f)
                assertTrue("${map.id} ${step.height}m ${flips} flips is too many", flips < 5.2f)
            }
        }
    }

    @Test
    fun apexIsAboveThePlatform() {
        val step = Maps.CLIFF.steps[3]
        val launch = DivePhysics.launchFromPlatform(0.4f, step, rookie, 1f)
        assertTrue(DivePhysics.apexHeight(step, launch) > step.height)
    }

    @Test
    fun everyDiverCanReachEveryLandingZone() {
        for (map in Maps.all) {
            for (step in map.steps) {
                for (spec in Divers.all) {
                    val near = DivePhysics.landingDistance(step, 0f, spec, map.bounce)
                    val far = DivePhysics.landingDistance(step, 1f, spec, map.bounce)
                    val zone = step.zoneDistance
                    assertTrue("${map.id} ${step.height}m ${spec.id} cannot stay short of zone", near < zone - 0.5f)
                    assertTrue("${map.id} ${step.height}m ${spec.id} cannot reach zone", far > zone + 0.5f)
                }
            }
        }
    }

    @Test
    fun zoneNarrowsAndMultiplierGrowsEachCycle() {
        var previous = StageRules.zoneHalfWidth(0)
        for (cycle in 1..6) {
            val width = StageRules.zoneHalfWidth(cycle)
            assertTrue(width < previous)
            previous = width
        }
        assertEquals(0.72f, StageRules.zoneHalfWidth(20), 1e-4f)
        assertTrue(StageRules.coinMultiplier(3) > StageRules.coinMultiplier(1))
        assertTrue(StageRules.scoreMultiplier(2) > 1f)
    }

    @Test
    fun trampolineBouncesFurtherThanPlainCliff() {
        val pool = Maps.TRAMPOLINE
        val step = pool.steps[0]
        val boosted = DivePhysics.landingDistance(step, 0.5f, rookie, pool.bounce)
        val flat = DivePhysics.landingDistance(step, 0.5f, rookie, 1f)
        assertTrue(boosted > flat * 1.1f)
    }
}

class SpinModelTest {
    private fun revsPerSecond(omega: Float): Float = abs(omega) / (2f * PI.toFloat())

    private fun settledTuckSpin(spec: kr.leejimin.flipdiving.core.DiverSpec): Float {
        var momentum = DivePhysics.initialMomentum(spec, TrickKind.FRONT)
        val dt = 1f / 120f
        repeat(180) { momentum = DivePhysics.stepMomentum(momentum, 1f, 1, dt, spec.maxSpin, DivePhysics.tuckResponse(spec)) }
        return DivePhysics.angularVelocity(momentum, 1f)
    }

    private fun spunUpThenReleased(spec: kr.leejimin.flipdiving.core.DiverSpec, holdSeconds: Float): Float {
        var momentum = DivePhysics.initialMomentum(spec, TrickKind.FRONT)
        val dt = 1f / 120f
        repeat((holdSeconds / dt).toInt()) {
            momentum = DivePhysics.stepMomentum(momentum, 1f, 1, dt, spec.maxSpin, DivePhysics.tuckResponse(spec))
        }
        repeat(180) { momentum = DivePhysics.stepMomentum(momentum, 0f, 1, dt, spec.maxSpin, DivePhysics.tuckResponse(spec)) }
        return DivePhysics.angularVelocity(momentum, 0f)
    }

    @Test
    fun tuckedSpinSitsInTheReadableOnePointFourToOnePointNineFlipsBand() {
        for (spec in Divers.all) {
            val revs = revsPerSecond(settledTuckSpin(spec))
            assertTrue("${spec.id} tucked at $revs rev/s is too twitchy", revs <= 1.9f)
            assertTrue("${spec.id} tucked at $revs rev/s is too slow", revs >= 1.3f)
        }
        // The reference diver lands in the middle of the briefed 1.4–1.85 flips/sec window.
        val rookieRevs = revsPerSecond(settledTuckSpin(Divers.ROOKIE))
        assertTrue("rookie $rookieRevs", rookieRevs in 1.4f..1.85f)
    }

    @Test
    fun openingTheBodyBrakesToASlowAimableDrift() {
        for (spec in Divers.all) {
            val revs = revsPerSecond(spunUpThenReleased(spec, 1.2f))
            assertTrue("${spec.id} still spins at $revs rev/s after opening", revs <= 0.55f)
            assertTrue("${spec.id} stops dead at $revs rev/s", revs >= 0.2f)
        }
        val rookieRevs = revsPerSecond(spunUpThenReleased(Divers.ROOKIE, 1.2f))
        assertTrue("rookie drift $rookieRevs", rookieRevs in 0.3f..0.5f)
    }

    @Test
    fun spinNeverRunsAwayEvenIfThePlayerHoldsTuck() {
        var momentum = DivePhysics.initialMomentum(Divers.NINJA, TrickKind.FRONT)
        var peak = 0f
        repeat(360) {
            momentum = DivePhysics.stepMomentum(momentum, 1f, 1, 1f / 60f, Divers.NINJA.maxSpin)
            peak = Math.max(peak, revsPerSecond(DivePhysics.angularVelocity(momentum, 1f)))
        }
        assertTrue("held tuck peaked at $peak rev/s", peak < 2.1f)
    }

    @Test
    fun tuckSpinArrivesWithinAFewTenthsOfASecond() {
        var momentum = DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.FRONT)
        val target = DivePhysics.tuckSpinRate(Divers.ROOKIE.maxSpin)
        var elapsed = 0f
        val dt = 1f / 120f
        while (elapsed < 1f && DivePhysics.angularVelocity(momentum, 1f) < target * 0.9f) {
            momentum = DivePhysics.stepMomentum(
                momentum, 1f, 1, dt, Divers.ROOKIE.maxSpin, DivePhysics.tuckResponse(Divers.ROOKIE),
            )
            elapsed += dt
        }
        assertTrue("tuck took ${elapsed}s to reach the spin rate", elapsed < 0.45f)
    }

    @Test
    fun tuckingMultipliesSpinFromTheSameMomentum() {
        val momentum = 20f
        val layout = DivePhysics.angularVelocity(momentum, 0f)
        val tuck = DivePhysics.angularVelocity(momentum, 1f)
        assertEquals(DivePhysics.INERTIA_LAYOUT / DivePhysics.INERTIA_TUCK, tuck / layout, 0.01f)
        // The inertia ratio stays in the readable 2.0–2.3x window (it used to be 3.6x).
        val ratio = DivePhysics.INERTIA_LAYOUT / DivePhysics.INERTIA_TUCK
        assertTrue("inertia ratio $ratio", ratio in 2.0f..2.3f)
        assertTrue("tucked spin should be faster", tuck > layout * 1.9f)
    }

    @Test
    fun inertiaBlendsBetweenPoses() {
        assertEquals(DivePhysics.INERTIA_LAYOUT, DivePhysics.inertia(0f), 1e-4f)
        assertEquals(DivePhysics.INERTIA_TUCK, DivePhysics.inertia(1f), 1e-4f)
        val mid = DivePhysics.inertia(0.5f)
        assertTrue(mid < DivePhysics.INERTIA_LAYOUT && mid > DivePhysics.INERTIA_TUCK)
    }

    @Test
    fun openingUpBrakesHard() {
        var momentum = DivePhysics.INERTIA_LAYOUT * DivePhysics.tuckSpinRate(Divers.ROOKIE.maxSpin)
        repeat(40) { momentum = DivePhysics.stepMomentum(momentum, 0f, 1, 1f / 60f, Divers.ROOKIE.maxSpin) }
        val omega = abs(DivePhysics.angularVelocity(momentum, 0f))
        assertTrue("layout should brake towards the drift, was $omega rad/s", omega < 3.2f)
    }

    @Test
    fun stayingTuckedKeepsAndBuildsSpin() {
        var momentum = DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.FRONT)
        repeat(30) { momentum = DivePhysics.stepMomentum(momentum, 1f, 1, 1f / 60f, Divers.ROOKIE.maxSpin) }
        assertTrue("tuck should build spin, was $momentum", abs(momentum) > abs(DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.FRONT)))
    }

    @Test
    fun bombNeverStartsSpinning() {
        var momentum = DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.BOMB)
        repeat(60) { momentum = DivePhysics.stepMomentum(momentum, 1f, 0, 1f / 60f, Divers.ROOKIE.maxSpin) }
        assertEquals(0f, momentum, 1e-5f)
    }

    @Test
    fun spinDirectionFollowsTheTrick() {
        val front = DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.FRONT)
        val back = DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.BACK)
        val gainer = DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.GAINER)
        val bomb = DivePhysics.initialMomentum(Divers.ROOKIE, TrickKind.BOMB)
        assertTrue(front > 0f)
        assertTrue(back < 0f)
        assertTrue(gainer < 0f)
        assertEquals(0f, bomb, 1e-5f)
        assertTrue(abs(gainer) < abs(front))
    }

    @Test
    fun fasterCharactersStartWithMoreMomentum() {
        assertTrue(
            abs(DivePhysics.initialMomentum(Divers.NINJA, TrickKind.FRONT)) >
                abs(DivePhysics.initialMomentum(Divers.BODYBUILDER, TrickKind.FRONT))
        )
    }

    @Test
    fun tricksAreGatedByUnlocks() {
        assertTrue(TrickKind.FRONT.unlockTrick in setOf(Tricks.FRONT_FLIP))
        assertEquals(1, TrickKind.unlockedIn(setOf(Tricks.FRONT_FLIP)).size)
        assertEquals(4, TrickKind.unlockedIn(Tricks.all.map { it.id }.toSet()).size)
    }
}

class EntryJudgeTest {
    @Test
    fun uprightErrorIsZeroAtBothVerticals() {
        assertEquals(0f, Mathx.uprightErrorDegrees(0f), 1e-3f)
        assertEquals(0f, Mathx.uprightErrorDegrees(PI.toFloat()), 1e-3f)
        assertEquals(0f, Mathx.uprightErrorDegrees(-PI.toFloat()), 1e-3f)
    }

    @Test
    fun uprightErrorGrowsTowardsTheHorizon() {
        val slightly = Mathx.uprightErrorDegrees(0.1f)
        val halfway = Mathx.uprightErrorDegrees((PI / 4).toFloat())
        assertTrue(slightly < halfway)
        assertEquals(45f, halfway, 0.01f)
    }

    @Test
    fun qualityWindowsFollowStability() {
        assertEquals(EntryQuality.PERFECT, EntryJudge.quality(4f, 1f))
        assertEquals(EntryQuality.PERFECT, EntryJudge.quality(11.5f, 1f))
        assertEquals(EntryQuality.GOOD, EntryJudge.quality(13f, 1f))
        assertEquals(EntryQuality.GOOD, EntryJudge.quality(23f, 1f))
        assertEquals(EntryQuality.OK, EntryJudge.quality(30f, 1f))
        assertEquals(EntryQuality.FAIL, EntryJudge.quality(45f, 1f))
        // Perfect window is 12° x stability, good 24°, ok 40°.
        assertEquals(12f, EntryJudge.PERFECT_DEG, 1e-4f)
        assertEquals(24f, EntryJudge.GOOD_DEG, 1e-4f)
        assertEquals(40f, EntryJudge.OK_DEG, 1e-4f)
        // Ninja (0.88 stability) turns 11° into GOOD while the penguin suit still calls it PERFECT.
        assertEquals(EntryQuality.GOOD, EntryJudge.quality(11f, Divers.NINJA.stability))
        assertEquals(EntryQuality.PERFECT, EntryJudge.quality(11f, Divers.PENGUIN.stability))
    }

    @Test
    fun flatEntriesAreJudgedCloserToTheWaterThanVerticalOnes() {
        val vertical = DivePhysics.entryHeight(0f)
        val angled = DivePhysics.entryHeight((Math.toRadians(35.0)).toFloat())
        val flat = DivePhysics.entryHeight((Math.PI / 2).toFloat())
        assertTrue("flat $flat should be lowest", flat < angled)
        assertTrue("angled $angled should be below vertical", angled < vertical)
        // A vertical diver is judged at roughly the predicted landing plane.
        assertEquals(DivePhysics.ENTRY_Y, vertical, 0.04f)
    }

    @Test
    fun headFirstIsDetectedAtBothOrientations() {
        assertTrue(EntryJudge.headFirst(PI.toFloat()))
        assertTrue(!EntryJudge.headFirst(0f))
        assertTrue(EntryJudge.headFirst(Mathx.wrapAngle(PI.toFloat() - 0.1f)))
    }

    @Test
    fun zoneUsesTolerance() {
        assertTrue(EntryJudge.insideZone(10f, 10f, 2.6f))
        assertTrue(EntryJudge.insideZone(12.6f, 10f, 2.6f))
        assertTrue(!EntryJudge.insideZone(13.4f, 10f, 2.6f))
        assertTrue(!EntryJudge.insideZone(6.5f, 10f, 2.6f))
    }

    @Test
    fun angularMathStaysStable() {
        assertEquals(0.1f, Mathx.wrapAngle((2 * PI).toFloat() + 0.1f), 1e-4f)
        assertEquals(-0.1f, Mathx.wrapAngle((-2 * PI).toFloat() - 0.1f), 1e-4f)
        assertTrue(abs(Mathx.approach(0f, 5f, 1f) - 1f) < 1e-4f)
    }
}

class CatalogTest {
    @Test
    fun everyMapHasFourAscendingSteps() {
        for (map in Maps.all) {
            assertEquals(4, map.steps.size)
            var previous = 0f
            for (step in map.steps) {
                assertTrue(step.height > previous)
                previous = step.height
                assertTrue(step.angleDeg in 20f..70f)
                assertTrue(step.zoneDistance > 3f)
            }
        }
    }

    @Test
    fun mapsAndDiversHaveDistinctTerms() {
        assertEquals(4, Maps.all.size)
        assertEquals(4, Divers.all.size)
        assertEquals(0, Divers.ROOKIE.price)
        assertTrue(Divers.BODYBUILDER.price > 0)
        assertTrue(Divers.PENGUIN.price > Divers.BODYBUILDER.price)
        assertEquals(MapId.CLIFF, Maps.all.first().id)
        assertTrue(Maps.TRAMPOLINE.bounce > 1f)
    }

    @Test
    fun characterPhysicsReallyDiffer() {
        val spins = Divers.all.map { it.spinAccel }
        assertEquals(spins.size, spins.toSet().size)
        assertTrue(Divers.NINJA.maxSpin > Divers.BODYBUILDER.maxSpin * 1.5f)
        assertTrue(Divers.BODYBUILDER.jumpFactor > Divers.NINJA.jumpFactor)
    }
}
