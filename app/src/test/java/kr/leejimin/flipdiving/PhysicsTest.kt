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
        val expectedSpeed = 6.2f + (12.5f - 6.2f) * 0.5f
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
    fun trajectoryReturnsToWaterAtFlightTime() {
        val step = Maps.CLIFF.steps[1]
        val launch = DivePhysics.launchFromPlatform(0.55f, step, rookie, 1f)
        val time = DivePhysics.flightTime(step, launch)
        val end = DivePhysics.positionAt(step, launch, time)
        assertEquals(0f, end.y, 0.02f)
        assertEquals(0f, end.z, 1e-5f)
        val start = DivePhysics.positionAt(step, launch, 0f)
        assertEquals(DivePhysics.STAND_X, start.x, 1e-4f)
        assertEquals(step.height + DivePhysics.BODY_RISE, start.y, 1e-3f)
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
    @Test
    fun tuckingMultipliesSpinFromTheSameMomentum() {
        val momentum = 20f
        val layout = DivePhysics.angularVelocity(momentum, 0f)
        val tuck = DivePhysics.angularVelocity(momentum, 1f)
        assertEquals(DivePhysics.INERTIA_LAYOUT / DivePhysics.INERTIA_TUCK, tuck / layout, 0.01f)
        assertTrue("tucked spin should be much faster", tuck > layout * 3f)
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
        var momentum = 34f
        repeat(40) { momentum = DivePhysics.stepMomentum(momentum, 0f, 1, 1f / 60f) }
        assertTrue("layout should brake towards zero, was $momentum", abs(momentum) < 8f)
    }

    @Test
    fun stayingTuckedKeepsAndBuildsSpin() {
        var momentum = 20f
        repeat(30) { momentum = DivePhysics.stepMomentum(momentum, 1f, 1, 1f / 60f) }
        assertTrue("tuck should not lose spin, was $momentum", momentum > 20f)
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
        assertEquals(EntryQuality.GOOD, EntryJudge.quality(12f, 1f))
        assertEquals(EntryQuality.OK, EntryJudge.quality(25f, 1f))
        assertEquals(EntryQuality.FAIL, EntryJudge.quality(45f, 1f))
        assertEquals(EntryQuality.GOOD, EntryJudge.quality(8.5f, Divers.NINJA.stability))
        assertEquals(EntryQuality.PERFECT, EntryJudge.quality(8.5f, Divers.PENGUIN.stability))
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
