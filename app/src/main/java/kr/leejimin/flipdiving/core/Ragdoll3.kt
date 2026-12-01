package kr.leejimin.flipdiving.core

import kotlin.math.exp

/**
 * 3D Verlet ragdoll: 13 joints, distance links, a water plane and a soft seabed.
 *
 * When a dive fails the diver comes apart and slaps into the surface. The water is simulated per
 * point — heavy drag once a joint is wet, buoyancy that grows with depth — so the body actually
 * plunges under the surface, drifts for a moment and then floats back up, instead of being pinned
 * flat on top of the water.
 */
class Ragdoll3 private constructor(
    val points: List<Point>,
    private val links: List<Link>,
    private val bodyScale: Float,
) {
    class Point(var pos: Vec3, var prev: Vec3, val invMass: Float, val radius: Float)

    private class Link(val a: Int, val b: Int, val rest: Float, val stiffness: Float)

    enum class Joint {
        HEAD, NECK, PELVIS,
        SHOULDER_L, ELBOW_L, HAND_L,
        SHOULDER_R, ELBOW_R, HAND_R,
        KNEE_L, FOOT_L, KNEE_R, FOOT_R,
    }

    var time: Float = 0f
        private set
    /** Deepest point reached since the crash, metres below the surface (positive = under). */
    var deepest: Float = 0f
        private set

    fun point(joint: Joint): Vec3 = points[joint.ordinal].pos

    val centre: Vec3
        get() {
            var x = 0f
            var y = 0f
            var z = 0f
            for (p in points) {
                x += p.pos.x
                y += p.pos.y
                z += p.pos.z
            }
            val n = points.size.toFloat()
            return Vec3(x / n, y / n, z / n)
        }

    fun pose(): Pose3 = Pose3(
        points[Joint.HEAD.ordinal].pos, points[Joint.NECK.ordinal].pos, points[Joint.PELVIS.ordinal].pos,
        points[Joint.SHOULDER_L.ordinal].pos, points[Joint.ELBOW_L.ordinal].pos, points[Joint.HAND_L.ordinal].pos,
        points[Joint.SHOULDER_R.ordinal].pos, points[Joint.ELBOW_R.ordinal].pos, points[Joint.HAND_R.ordinal].pos,
        points[Joint.KNEE_L.ordinal].pos, points[Joint.FOOT_L.ordinal].pos,
        points[Joint.KNEE_R.ordinal].pos, points[Joint.FOOT_R.ordinal].pos,
        bodyScale,
    )

    fun step(dt: Float) {
        val h = 1f / 240f
        var remaining = Mathx.clamp(dt, 0f, 0.05f)
        while (remaining > 0f) {
            val stepH = kotlin.math.min(h, remaining)
            remaining -= stepH
            time += stepH
            integrate(stepH)
            repeat(4) { solve() }
            collide()
        }
    }

    private fun integrate(h: Float) {
        for (p in points) {
            var vx = (p.pos.x - p.prev.x) * 0.999f
            var vy = (p.pos.y - p.prev.y) * 0.999f
            var vz = (p.pos.z - p.prev.z) * 0.999f
            // 0 = dry air, 1 = fully under the surface.
            val depth = Mathx.clamp(-p.pos.y, 0f, 2.5f)
            val wet = Mathx.clamp(depth / 0.3f, 0f, 1f)
            if (wet > 0f) {
                // Thick water drag so the splash is absorbed instead of bouncing off the surface.
                val drag = exp(-(1.6f + 7f * wet) * h)
                vx *= drag
                vy *= drag
                vz *= drag
            }
            // Gravity fades with depth and turns into buoyancy; deeper joints are pushed up harder,
            // so the body settles bobbing at the surface with the odd limb hanging under it.
            val lift = 0.95f + 0.5f * kotlin.math.min(depth, 1.4f)
            val accel = -DivePhysics.GRAVITY * (1f - wet) + wet * lift * DivePhysics.GRAVITY
            p.prev = p.pos
            p.pos = Vec3(p.pos.x + vx, p.pos.y + vy + accel * h * h, p.pos.z + vz)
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

    private fun collide() {
        for (p in points) {
            var dx = p.pos.x - p.prev.x
            var dy = p.pos.y - p.prev.y
            var dz = p.pos.z - p.prev.z
            val speed = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            if (speed > 0.2f) {
                val k = 0.2f / speed
                dx *= k; dy *= k; dz *= k
                p.prev = Vec3(p.pos.x - dx, p.pos.y - dy, p.pos.z - dz)
            }
            deepest = Math.max(deepest, -p.pos.y)
            // Soft seabed: nothing sinks out of the world, but the body is free to go under.
            if (p.pos.y < SEABED_Y) {
                p.pos = Vec3(p.pos.x, SEABED_Y, p.pos.z)
                p.prev = Vec3(p.pos.x - dx * 0.6f, SEABED_Y, p.pos.z - dz * 0.6f)
            }
        }
    }

    companion object {
        /** Sea floor for the ragdoll; a body never sinks further than this. */
        const val SEABED_Y = -2.6f

        fun fromPose(pose: Pose3, velocity: Vec3, angularVelocity: Float, looseness: Float = 0.5f): Ragdoll3 {
            val joints = listOf(
                pose.head, pose.neck, pose.pelvis,
                pose.shoulderL, pose.elbowL, pose.handL,
                pose.shoulderR, pose.elbowR, pose.handR,
                pose.kneeL, pose.footL, pose.kneeR, pose.footR,
            )
            val centre = pose.centre
            val masses = floatArrayOf(4f, 6f, 9f, 2.6f, 2.2f, 1.4f, 2.6f, 2.2f, 1.4f, 3.6f, 2.0f, 3.6f, 2.0f)
            val points = joints.mapIndexed { i, pos ->
                val r = pos - centre
                // Pitch spin: v = omega x r for rotation about z.
                val spin = Vec3(-r.y, r.x, 0f) * angularVelocity
                val v = velocity + spin
                Point(pos, pos - v * (1f / 120f), 1f / masses[i], if (i == 0) pose.scale * 0.12f else 0.06f)
            }
            fun link(a: Joint, b: Joint, stiffness: Float = looseness): Link {
                val len = (joints[b.ordinal] - joints[a.ordinal]).length
                return Link(a.ordinal, b.ordinal, len, stiffness)
            }
            val links = listOf(
                link(Joint.NECK, Joint.HEAD, 0.9f),
                link(Joint.NECK, Joint.PELVIS, 0.95f),
                link(Joint.HEAD, Joint.PELVIS, 0.7f),
                link(Joint.NECK, Joint.SHOULDER_L, 0.9f),
                link(Joint.SHOULDER_L, Joint.ELBOW_L), link(Joint.ELBOW_L, Joint.HAND_L),
                link(Joint.NECK, Joint.SHOULDER_R, 0.9f),
                link(Joint.SHOULDER_R, Joint.ELBOW_R), link(Joint.ELBOW_R, Joint.HAND_R),
                link(Joint.PELVIS, Joint.KNEE_L), link(Joint.KNEE_L, Joint.FOOT_L),
                link(Joint.PELVIS, Joint.KNEE_R), link(Joint.KNEE_R, Joint.FOOT_R),
                link(Joint.PELVIS, Joint.FOOT_L, 0.2f), link(Joint.PELVIS, Joint.FOOT_R, 0.2f),
                link(Joint.HEAD, Joint.SHOULDER_L, 0.15f), link(Joint.HEAD, Joint.SHOULDER_R, 0.15f),
            )
            return Ragdoll3(points, links, pose.scale)
        }
    }
}
