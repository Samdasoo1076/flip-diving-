package kr.leejimin.flipdiving.core

import kotlin.math.cos
import kotlin.math.sin

enum class PoseKind { STAND, CROUCH, TUCK, LAYOUT, CHEER }

/**
 * A full 2D skeleton in world space. Rendering and ragdoll both speak this language, so the
 * diver keeps the same silhouette whether he is flying, tucked or tumbling out of control.
 */
data class Pose(
    val head: Vec2,
    val neck: Vec2,
    val pelvis: Vec2,
    val elbowL: Vec2,
    val handL: Vec2,
    val elbowR: Vec2,
    val handR: Vec2,
    val kneeL: Vec2,
    val footL: Vec2,
    val kneeR: Vec2,
    val footR: Vec2,
    val scale: Float,
) {
    fun lerp(other: Pose, t: Float): Pose {
        fun l(a: Vec2, b: Vec2) = Vec2(Mathx.lerp(a.x, b.x, t), Mathx.lerp(a.y, b.y, t))
        return Pose(
            l(head, other.head), l(neck, other.neck), l(pelvis, other.pelvis),
            l(elbowL, other.elbowL), l(handL, other.handL),
            l(elbowR, other.elbowR), l(handR, other.handR),
            l(kneeL, other.kneeL), l(footL, other.footL),
            l(kneeR, other.kneeR), l(footR, other.footR),
            Mathx.lerp(scale, other.scale, t),
        )
    }

    /** Body's long axis from feet to head, used for drawing the suit stripe and the entry marker. */
    val axis: Vec2 get() = (head - pelvis).normalized()

    val centre: Vec2 get() = (head + pelvis) * 0.5f
}

object Poser {
    private fun local(kind: PoseKind): List<Vec2> = when (kind) {
        PoseKind.STAND -> listOf(
            Vec2(0f, 0.68f), Vec2(0f, 0.46f), Vec2(0f, -0.02f),
            Vec2(-0.23f, 0.26f), Vec2(-0.30f, 0.02f),
            Vec2(0.23f, 0.26f), Vec2(0.30f, 0.02f),
            Vec2(-0.12f, -0.36f), Vec2(-0.15f, -0.78f),
            Vec2(0.12f, -0.36f), Vec2(0.15f, -0.78f),
        )
        PoseKind.CROUCH -> listOf(
            Vec2(0.06f, 0.55f), Vec2(0.03f, 0.34f), Vec2(0f, -0.10f),
            Vec2(-0.22f, 0.12f), Vec2(-0.28f, -0.14f),
            Vec2(0.22f, 0.12f), Vec2(0.28f, -0.14f),
            Vec2(-0.16f, -0.44f), Vec2(-0.15f, -0.72f),
            Vec2(0.16f, -0.44f), Vec2(0.15f, -0.72f),
        )
        PoseKind.TUCK -> listOf(
            Vec2(0.30f, 0.30f), Vec2(0.16f, 0.28f), Vec2(0f, 0f),
            Vec2(-0.18f, 0.10f), Vec2(-0.30f, -0.02f),
            Vec2(0.18f, 0.10f), Vec2(0.30f, -0.02f),
            Vec2(0.30f, 0.06f), Vec2(-0.02f, -0.22f),
            Vec2(0.30f, 0.06f), Vec2(-0.02f, -0.22f),
        )
        PoseKind.LAYOUT -> listOf(
            Vec2(0f, 0.66f), Vec2(0f, 0.46f), Vec2(0f, 0f),
            Vec2(-0.09f, 0.62f), Vec2(-0.05f, 0.86f),
            Vec2(0.09f, 0.62f), Vec2(0.05f, 0.86f),
            Vec2(-0.10f, -0.40f), Vec2(-0.08f, -0.82f),
            Vec2(0.10f, -0.40f), Vec2(0.08f, -0.82f),
        )
        PoseKind.CHEER -> listOf(
            Vec2(0f, 0.68f), Vec2(0f, 0.46f), Vec2(0f, -0.02f),
            Vec2(-0.28f, 0.62f), Vec2(-0.36f, 0.92f),
            Vec2(0.28f, 0.62f), Vec2(0.36f, 0.92f),
            Vec2(-0.12f, -0.36f), Vec2(-0.15f, -0.78f),
            Vec2(0.12f, -0.36f), Vec2(0.15f, -0.78f),
        )
    }

    /** Places a pose so that the body centre sits at [centre], rotated by [angle] (radians, clockwise-positive). */
    fun pose(kind: PoseKind, centre: Vec2, angle: Float, spec: DiverSpec): Pose {
        val scale = spec.bodyScale
        val points = local(kind).map { it * scale }
        // World y is up; a positive angle tips the body forward (+x) the way a front flip turns.
        val rotated = points.map { Vec2(it.x, it.y).rotated(-angle) }
        val offset = Vec2(centre.x, centre.y) - Vec2(0f, -0.02f * scale).rotated(-angle)
        return Pose(
            rotated[0] + offset, rotated[1] + offset, rotated[2] + offset,
            rotated[3] + offset, rotated[4] + offset,
            rotated[5] + offset, rotated[6] + offset,
            rotated[7] + offset, rotated[8] + offset,
            rotated[9] + offset, rotated[10] + offset,
            scale,
        )
    }
}

/**
 * Verlet ragdoll with 13 joints and distance links. Used for the belly-flop / missed-zone
 * tumble, where the body comes apart and slaps into the water.
 */
class Ragdoll private constructor(
    val points: List<Point>,
    private val links: List<Link>,
    private val bodyScale: Float,
) {
    class Point(var pos: Vec2, var prev: Vec2, val invMass: Float, val radius: Float)

    private class Link(val a: Int, val b: Int, val rest: Float, val stiffness: Float)

    enum class Joint {
        HEAD, NECK, PELVIS,
        ELBOW_L, HAND_L, ELBOW_R, HAND_R,
        KNEE_L, FOOT_L, KNEE_R, FOOT_R,
    }

    var time: Float = 0f
        private set

    fun point(joint: Joint): Vec2 = points[joint.ordinal].pos

    fun pose(): Pose {
        return Pose(
            points[Joint.HEAD.ordinal].pos, points[Joint.NECK.ordinal].pos, points[Joint.PELVIS.ordinal].pos,
            points[Joint.ELBOW_L.ordinal].pos, points[Joint.HAND_L.ordinal].pos,
            points[Joint.ELBOW_R.ordinal].pos, points[Joint.HAND_R.ordinal].pos,
            points[Joint.KNEE_L.ordinal].pos, points[Joint.FOOT_L.ordinal].pos,
            points[Joint.KNEE_R.ordinal].pos, points[Joint.FOOT_R.ordinal].pos,
            bodyScale,
        )
    }

    /** Tips the whole body with an extra impulse, e.g. hitting a rock or the buoy line. */
    fun kick(impulse: Vec2) {
        for (p in points) {
            p.prev = p.prev - impulse * (0.35f + 0.65f * p.invMass)
        }
    }

    /**
     * Advances the simulation. Water sits at y = 0: joints get buoyancy, drag and a splashy
     * bounce, while anything below -1.6 m is pushed back up by the seabed.
     */
    fun step(dt: Float) {
        val h = 1f / 240f
        var remaining = Mathx.clamp(dt, 0f, 0.05f)
        while (remaining > 0f) {
            val stepH = kotlin.math.min(h, remaining)
            remaining -= stepH
            time += stepH
            integrate(stepH)
            repeat(4) { solve() }
            collide(stepH)
        }
    }

    private fun integrate(h: Float) {
        for (p in points) {
            val vx = (p.pos.x - p.prev.x) * 0.994f
            val vy = (p.pos.y - p.prev.y) * 0.994f
            p.prev = p.pos
            val inWater = p.pos.y < 0.15f
            val gravity = if (p.pos.y < 0f) -2.5f else -DivePhysics.GRAVITY
            val drag = if (inWater) 0.90f else 0.999f
            val nvx = vx * drag
            val nvy = vy + gravity * h * h
            p.pos = Vec2(p.pos.x + nvx, p.pos.y + nvy)
        }
    }

    private fun solve() {
        for (link in links) {
            val a = points[link.a]
            val b = points[link.b]
            val delta = b.pos - a.pos
            val dist = delta.length
            if (dist < 1e-5f) continue
            val difference = (dist - link.rest) / dist * link.stiffness
            val wa = a.invMass
            val wb = b.invMass
            val total = wa + wb
            if (total <= 0f) continue
            a.pos = a.pos + delta * (difference * wa / total)
            b.pos = b.pos - delta * (difference * wb / total)
        }
    }

    private fun collide(h: Float) {
        for (p in points) {
            var dx = p.pos.x - p.prev.x
            var dy = p.pos.y - p.prev.y
            // A hard cap on per-step displacement keeps the constraints from pumping energy.
            val speed = kotlin.math.sqrt(dx * dx + dy * dy)
            if (speed > 0.2f) {
                val k = 0.2f / speed
                dx *= k
                dy *= k
                p.prev = Vec2(p.pos.x - dx, p.pos.y - dy)
            }
            if (p.pos.y < -2.2f) {
                p.pos = Vec2(p.pos.x, -2.2f)
                p.prev = Vec2(p.pos.x - dx * 0.7f, -2.2f)
            }
            if (p.pos.y < 0.02f) {
                // The surface kills vertical motion (water, not a trampoline) but lets the body slide.
                p.pos = Vec2(p.pos.x, 0.02f)
                p.prev = Vec2(p.pos.x - dx * 0.72f, 0.02f)
            }
        }
    }

    companion object {
        /** Builds a ragdoll from a pose, with every limb inheriting the body's velocity plus spin. */
        fun fromPose(pose: Pose, velocity: Vec2, angularVelocity: Float, looseness: Float = 0.55f): Ragdoll {
            val joints = listOf(
                pose.head, pose.neck, pose.pelvis,
                pose.elbowL, pose.handL, pose.elbowR, pose.handR,
                pose.kneeL, pose.footL, pose.kneeR, pose.footR,
            )
            val centre = pose.centre
            val masses = floatArrayOf(4f, 6f, 8f, 2.4f, 1.6f, 2.4f, 1.6f, 3.2f, 2.2f, 3.2f, 2.2f)
            val points = joints.mapIndexed { i, pos ->
                val r = pos - centre
                // v + ω × r in the plane
                val spin = Vec2(-r.y, r.x) * angularVelocity
                val v = velocity + spin
                Point(pos, pos - v * (1f / 120f), 1f / masses[i], if (i == 0) pose.scale * 0.18f else 0.06f)
            }
            fun link(a: Joint, b: Joint, stiffness: Float = looseness): Link {
                val len = (joints[b.ordinal] - joints[a.ordinal]).length
                return Link(a.ordinal, b.ordinal, len, stiffness)
            }
            val links = listOf(
                link(Joint.NECK, Joint.HEAD, 0.9f),
                link(Joint.NECK, Joint.PELVIS, 0.92f),
                link(Joint.HEAD, Joint.PELVIS, 0.75f),
                link(Joint.NECK, Joint.ELBOW_L), link(Joint.ELBOW_L, Joint.HAND_L),
                link(Joint.NECK, Joint.ELBOW_R), link(Joint.ELBOW_R, Joint.HAND_R),
                link(Joint.PELVIS, Joint.KNEE_L), link(Joint.KNEE_L, Joint.FOOT_L),
                link(Joint.PELVIS, Joint.KNEE_R), link(Joint.KNEE_R, Joint.FOOT_R),
                link(Joint.PELVIS, Joint.FOOT_L, 0.25f), link(Joint.PELVIS, Joint.FOOT_R, 0.25f),
                link(Joint.HAND_L, Joint.HAND_R, 0.2f),
            )
            return Ragdoll(points, links, pose.scale)
        }
    }
}
