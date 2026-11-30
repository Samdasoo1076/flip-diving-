package kr.leejimin.flipdiving.core

enum class PoseKind { STAND, CROUCH, TUCK, LAYOUT, CHEER, BOMB }

/**
 * Full 3D skeleton. Bones run between joint pairs; the renderer turns each pair into a
 * capsule, so the same pose drives the standing/charging diver, the spin and the ragdoll.
 */
data class Pose3(
    val head: Vec3,
    val neck: Vec3,
    val pelvis: Vec3,
    val shoulderL: Vec3,
    val elbowL: Vec3,
    val handL: Vec3,
    val shoulderR: Vec3,
    val elbowR: Vec3,
    val handR: Vec3,
    val kneeL: Vec3,
    val footL: Vec3,
    val kneeR: Vec3,
    val footR: Vec3,
    val scale: Float,
) {
    val centre: Vec3 get() = (head + pelvis) * 0.5f

    /** Feet-to-head axis, used for the entry angle. */
    val axis: Vec3 get() = (head - pelvis).normalized()

    fun lerp(other: Pose3, t: Float): Pose3 = Pose3(
        head.lerp(other.head, t), neck.lerp(other.neck, t), pelvis.lerp(other.pelvis, t),
        shoulderL.lerp(other.shoulderL, t), elbowL.lerp(other.elbowL, t), handL.lerp(other.handL, t),
        shoulderR.lerp(other.shoulderR, t), elbowR.lerp(other.elbowR, t), handR.lerp(other.handR, t),
        kneeL.lerp(other.kneeL, t), footL.lerp(other.footL, t),
        kneeR.lerp(other.kneeR, t), footR.lerp(other.footR, t),
        Mathx.lerp(scale, other.scale, t),
    )
}

object Poser3 {
    private data class Local(
        val head: Vec3, val neck: Vec3, val pelvis: Vec3,
        val shoulderL: Vec3, val elbowL: Vec3, val handL: Vec3,
        val shoulderR: Vec3, val elbowR: Vec3, val handR: Vec3,
        val kneeL: Vec3, val footL: Vec3, val kneeR: Vec3, val footR: Vec3,
    )

    private fun of(kind: PoseKind): Local = when (kind) {
        PoseKind.STAND -> Local(
            head = Vec3(0f, 0.68f, 0f), neck = Vec3(0f, 0.46f, 0f), pelvis = Vec3(0f, 0f, 0f),
            shoulderL = Vec3(0f, 0.43f, 0.10f), elbowL = Vec3(0.02f, 0.25f, 0.23f), handL = Vec3(0.03f, 0.03f, 0.29f),
            shoulderR = Vec3(0f, 0.43f, -0.10f), elbowR = Vec3(0.02f, 0.25f, -0.23f), handR = Vec3(0.03f, 0.03f, -0.29f),
            kneeL = Vec3(0f, -0.38f, 0.12f), footL = Vec3(0f, -0.78f, 0.13f),
            kneeR = Vec3(0f, -0.38f, -0.12f), footR = Vec3(0f, -0.78f, -0.13f),
        )
        PoseKind.CROUCH -> Local(
            head = Vec3(0.06f, 0.55f, 0f), neck = Vec3(0.04f, 0.34f, 0f), pelvis = Vec3(0f, -0.10f, 0f),
            shoulderL = Vec3(-0.02f, 0.32f, 0.11f), elbowL = Vec3(-0.12f, 0.12f, 0.22f), handL = Vec3(-0.22f, -0.12f, 0.26f),
            shoulderR = Vec3(-0.02f, 0.32f, -0.11f), elbowR = Vec3(-0.12f, 0.12f, -0.22f), handR = Vec3(-0.22f, -0.12f, -0.26f),
            kneeL = Vec3(0.12f, -0.44f, 0.14f), footL = Vec3(0.02f, -0.72f, 0.14f),
            kneeR = Vec3(0.12f, -0.44f, -0.14f), footR = Vec3(0.02f, -0.72f, -0.14f),
        )
        PoseKind.TUCK, PoseKind.BOMB -> Local(
            head = Vec3(0.27f, 0.28f, 0f), neck = Vec3(0.13f, 0.26f, 0f), pelvis = Vec3(0f, 0f, 0f),
            shoulderL = Vec3(0.10f, 0.22f, 0.09f), elbowL = Vec3(0.20f, 0.06f, 0.17f), handL = Vec3(0.30f, -0.06f, 0.10f),
            shoulderR = Vec3(0.10f, 0.22f, -0.09f), elbowR = Vec3(0.20f, 0.06f, -0.17f), handR = Vec3(0.30f, -0.06f, -0.10f),
            kneeL = Vec3(0.27f, 0.05f, 0.10f), footL = Vec3(0.03f, -0.20f, 0.13f),
            kneeR = Vec3(0.27f, 0.05f, -0.10f), footR = Vec3(0.03f, -0.20f, -0.13f),
        )
        PoseKind.LAYOUT -> Local(
            head = Vec3(0f, 0.68f, 0f), neck = Vec3(0f, 0.46f, 0f), pelvis = Vec3(0f, 0f, 0f),
            shoulderL = Vec3(0f, 0.43f, 0.10f), elbowL = Vec3(0f, 0.63f, 0.09f), handL = Vec3(0.01f, 0.88f, 0.05f),
            shoulderR = Vec3(0f, 0.43f, -0.10f), elbowR = Vec3(0f, 0.63f, -0.09f), handR = Vec3(0.01f, 0.88f, -0.05f),
            kneeL = Vec3(0f, -0.40f, 0.09f), footL = Vec3(0f, -0.82f, 0.07f),
            kneeR = Vec3(0f, -0.40f, -0.09f), footR = Vec3(0f, -0.82f, -0.07f),
        )
        PoseKind.CHEER -> Local(
            head = Vec3(0f, 0.70f, 0f), neck = Vec3(0f, 0.46f, 0f), pelvis = Vec3(0f, 0f, 0f),
            shoulderL = Vec3(0f, 0.44f, 0.10f), elbowL = Vec3(0f, 0.64f, 0.26f), handL = Vec3(0f, 0.92f, 0.34f),
            shoulderR = Vec3(0f, 0.44f, -0.10f), elbowR = Vec3(0f, 0.64f, -0.26f), handR = Vec3(0f, 0.92f, -0.34f),
            kneeL = Vec3(0.04f, -0.36f, 0.12f), footL = Vec3(0.08f, -0.76f, 0.13f),
            kneeR = Vec3(0.04f, -0.36f, -0.12f), footR = Vec3(0.08f, -0.76f, -0.13f),
        )
    }

    /** Places a pose at [centre], pitched by [angle] radians (positive = head towards +x). */
    fun pose(kind: PoseKind, centre: Vec3, angle: Float, spec: DiverSpec): Pose3 {
        val l = of(kind)
        val s = spec.bodyScale
        fun place(v: Vec3) = v.pitched(angle) * s + centre
        return Pose3(
            place(l.head), place(l.neck), place(l.pelvis),
            place(l.shoulderL), place(l.elbowL), place(l.handL),
            place(l.shoulderR), place(l.elbowR), place(l.handR),
            place(l.kneeL), place(l.footL), place(l.kneeR), place(l.footR),
            s,
        )
    }
}
