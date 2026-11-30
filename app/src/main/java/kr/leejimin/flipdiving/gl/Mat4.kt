package kr.leejimin.flipdiving.gl

import kr.leejimin.flipdiving.core.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Column-major 4x4 matrices, the layout OpenGL expects. */
object Mat4 {
    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (c in 0 until 4) {
            for (r in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) sum += a[k * 4 + r] * b[c * 4 + k]
                out[c * 4 + r] = sum
            }
        }
        return out
    }

    fun translation(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        x, y, z, 1f,
    )

    fun scale(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        x, 0f, 0f, 0f,
        0f, y, 0f, 0f,
        0f, 0f, z, 0f,
        0f, 0f, 0f, 1f,
    )

    fun rotationX(a: Float): FloatArray {
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, c, s, 0f,
            0f, -s, c, 0f,
            0f, 0f, 0f, 1f,
        )
    }

    fun rotationY(a: Float): FloatArray {
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(
            c, 0f, -s, 0f,
            0f, 1f, 0f, 0f,
            s, 0f, c, 0f,
            0f, 0f, 0f, 1f,
        )
    }

    fun rotationZ(a: Float): FloatArray {
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(
            c, s, 0f, 0f,
            -s, c, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
    }

    fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(Math.toRadians(fovYDeg.toDouble() / 2).toFloat())
        val out = FloatArray(16)
        out[0] = f / aspect
        out[5] = f
        out[10] = (far + near) / (near - far)
        out[11] = -1f
        out[14] = 2f * far * near / (near - far)
        return out
    }

    fun lookAt(eye: Vec3, center: Vec3, up: Vec3): FloatArray {
        val f = (center - eye).normalized()
        var s = f.cross(up)
        if (s.length < 1e-4f) s = f.cross(Vec3(0f, 0f, 1f))
        s = s.normalized()
        val u = s.cross(f)
        return floatArrayOf(
            s.x, u.x, -f.x, 0f,
            s.y, u.y, -f.y, 0f,
            s.z, u.z, -f.z, 0f,
            -s.dot(eye), -u.dot(eye), f.dot(eye), 1f,
        )
    }

    /** Model matrix that maps a unit capsule (radius 1, length 1 along +Y) onto segment a->b. */
    fun segment(a: Vec3, b: Vec3, radius: Float): FloatArray {
        val delta = b - a
        val length = delta.length.coerceAtLeast(1e-4f)
        val yAxis = delta / length
        val helper = if (abs(yAxis.y) > 0.99f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
        val xAxis = helper.cross(yAxis).normalized()
        val zAxis = xAxis.cross(yAxis).normalized()
        return floatArrayOf(
            xAxis.x * radius, xAxis.y * radius, xAxis.z * radius, 0f,
            yAxis.x * length, yAxis.y * length, yAxis.z * length, 0f,
            zAxis.x * radius, zAxis.y * radius, zAxis.z * radius, 0f,
            a.x, a.y, a.z, 1f,
        )
    }

    fun transform(m: FloatArray, v: Vec3): Vec3 = Vec3(
        m[0] * v.x + m[4] * v.y + m[8] * v.z + m[12],
        m[1] * v.x + m[5] * v.y + m[9] * v.z + m[13],
        m[2] * v.x + m[6] * v.y + m[10] * v.z + m[14],
    )
}
