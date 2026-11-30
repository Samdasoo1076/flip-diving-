package kr.leejimin.flipdiving.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import android.opengl.GLES20
import kr.leejimin.flipdiving.core.Vec3

/** A static mesh with interleaved position(3) / normal(3) / colour(3) floats. */
class Mesh(vertices: FloatArray) {
    val data: FloatArray = vertices
    private val buffer: FloatBuffer
    val count: Int

    init {
        buffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buffer.put(vertices).position(0)
        count = vertices.size / STRIDE
    }

    fun bind(locationPosition: Int, locationNormal: Int, locationColor: Int) {
        buffer.position(0)
        GLES20.glVertexAttribPointer(locationPosition, 3, GLES20.GL_FLOAT, false, STRIDE * 4, buffer)
        GLES20.glEnableVertexAttribArray(locationPosition)
        buffer.position(3)
        GLES20.glVertexAttribPointer(locationNormal, 3, GLES20.GL_FLOAT, false, STRIDE * 4, buffer)
        GLES20.glEnableVertexAttribArray(locationNormal)
        buffer.position(6)
        GLES20.glVertexAttribPointer(locationColor, 3, GLES20.GL_FLOAT, false, STRIDE * 4, buffer)
        GLES20.glEnableVertexAttribArray(locationColor)
        buffer.position(0)
    }

    fun draw() {
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
    }

    companion object {
        const val STRIDE = 9
    }
}

/** Builds interleaved vertex arrays for boxes, spheres, capsules, cones and grids. */
class MeshBuilder {
    private val data = ArrayList<Float>(4096)

    private fun push(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, color: Int) {
        data.add(x); data.add(y); data.add(z)
        data.add(nx); data.add(ny); data.add(nz)
        data.add(((color shr 16) and 0xFF) / 255f)
        data.add(((color shr 8) and 0xFF) / 255f)
        data.add((color and 0xFF) / 255f)
    }

    fun build(): Mesh = Mesh(data.toFloatArray())

    fun vertexCount(): Int = data.size / Mesh.STRIDE

    fun box(min: FloatArray, max: FloatArray, color: Int, shade: Boolean = true) {
        val x0 = min[0]; val y0 = min[1]; val z0 = min[2]
        val x1 = max[0]; val y1 = max[1]; val z1 = max[2]
        fun c(factor: Float) = if (shade) shade(color, factor) else color
        // +x
        quad(x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, 1f, 0f, 0f, c(1.0f))
        // -x
        quad(x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, -1f, 0f, 0f, c(0.72f))
        // +y
        quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, c(1.12f))
        // -y
        quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, c(0.6f))
        // +z
        quad(x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, 0f, 0f, 1f, c(0.95f))
        // -z
        quad(x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, 0f, 0f, -1f, c(0.85f))
    }

    /** Axis-aligned box given by its corners. */
    fun boxRange(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, color: Int, shade: Boolean = true) {
        box(floatArrayOf(x0, y0, z0), floatArrayOf(x1, y1, z1), color, shade)
    }

    fun box(center: FloatArray, sizeX: Float, sizeY: Float, sizeZ: Float, color: Int, shade: Boolean = true) {
        box(
            floatArrayOf(center[0] - sizeX / 2, center[1] - sizeY / 2, center[2] - sizeZ / 2),
            floatArrayOf(center[0] + sizeX / 2, center[1] + sizeY / 2, center[2] + sizeZ / 2),
            color, shade,
        )
    }

    fun quad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        nx: Float, ny: Float, nz: Float, color: Int,
    ) {
        push(x0, y0, z0, nx, ny, nz, color)
        push(x1, y1, z1, nx, ny, nz, color)
        push(x2, y2, z2, nx, ny, nz, color)
        push(x0, y0, z0, nx, ny, nz, color)
        push(x2, y2, z2, nx, ny, nz, color)
        push(x3, y3, z3, nx, ny, nz, color)
    }

    fun sphere(cx: Float, cy: Float, cz: Float, radius: Float, color: Int, segments: Int = 14, rings: Int = 10) {
        for (i in 0 until rings) {
            val v0 = i.toFloat() / rings
            val v1 = (i + 1).toFloat() / rings
            val phi0 = (v0 * Math.PI).toFloat()
            val phi1 = (v1 * Math.PI).toFloat()
            for (j in 0 until segments) {
                val u0 = j.toFloat() / segments
                val u1 = (j + 1).toFloat() / segments
                val t0 = (u0 * 2f * Math.PI).toFloat()
                val t1 = (u1 * 2f * Math.PI).toFloat()
                val c = shade(color, 0.86f + 0.28f * kotlin.math.cos(phi0).toFloat())
                val p00 = Vec3(radius * kotlin.math.sin(phi0) * kotlin.math.cos(t0), radius * kotlin.math.cos(phi0), radius * kotlin.math.sin(phi0) * kotlin.math.sin(t0))
                val p01 = Vec3(radius * kotlin.math.sin(phi0) * kotlin.math.cos(t1), radius * kotlin.math.cos(phi0), radius * kotlin.math.sin(phi0) * kotlin.math.sin(t1))
                val p10 = Vec3(radius * kotlin.math.sin(phi1) * kotlin.math.cos(t0), radius * kotlin.math.cos(phi1), radius * kotlin.math.sin(phi1) * kotlin.math.sin(t0))
                val p11 = Vec3(radius * kotlin.math.sin(phi1) * kotlin.math.cos(t1), radius * kotlin.math.cos(phi1), radius * kotlin.math.sin(phi1) * kotlin.math.sin(t1))
                triFlat(cx, cy, cz, p00, p10, p11, c)
                triFlat(cx, cy, cz, p00, p11, p01, c)
            }
        }
    }

    private fun triFlat(cx: Float, cy: Float, cz: Float, a: Vec3, b: Vec3, c: Vec3, color: Int) {
        val n = (b - a).cross(c - a).normalized()
        push(cx + a.x, cy + a.y, cz + a.z, n.x, n.y, n.z, color)
        push(cx + b.x, cy + b.y, cz + b.z, n.x, n.y, n.z, color)
        push(cx + c.x, cy + c.y, cz + c.z, n.x, n.y, n.z, color)
    }

    /** Cylinder from a to b (world space) with two radii, optional flat caps. */
    fun cylinder(a: Vec3, b: Vec3, r0: Float, r1: Float, color: Int, segments: Int = 12, caps: Boolean = true) {
        val axis = (b - a).normalized()
        val helper = if (kotlin.math.abs(axis.y) > 0.99f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
        val side = axis.cross(helper).normalized()
        val side2 = axis.cross(side).normalized()
        for (i in 0 until segments) {
            val t0 = i.toFloat() / segments * 2f * Math.PI.toFloat()
            val t1 = (i + 1).toFloat() / segments * 2f * Math.PI.toFloat()
            val n0 = (side * kotlin.math.cos(t0) + side2 * kotlin.math.sin(t0)).normalized()
            val n1 = (side * kotlin.math.cos(t1) + side2 * kotlin.math.sin(t1)).normalized()
            val a0 = a + n0 * r0
            val a1 = a + n1 * r0
            val b0 = b + n0 * r1
            val b1 = b + n1 * r1
            push(a0.x, a0.y, a0.z, n0.x, n0.y, n0.z, color)
            push(b0.x, b0.y, b0.z, n0.x, n0.y, n0.z, color)
            push(b1.x, b1.y, b1.z, n1.x, n1.y, n1.z, color)
            push(a0.x, a0.y, a0.z, n0.x, n0.y, n0.z, color)
            push(b1.x, b1.y, b1.z, n1.x, n1.y, n1.z, color)
            push(a1.x, a1.y, a1.z, n1.x, n1.y, n1.z, color)
            if (caps) {
                if (r0 > 0.001f) triNormal(a.x, a.y, a.z, -axis, a0 - a, a1 - a, color)
                if (r1 > 0.001f) triNormal(b.x, b.y, b.z, axis, b1 - b, b0 - b, color)
            }
        }
    }

    private fun triNormal(cx: Float, cy: Float, cz: Float, normal: Vec3, a: Vec3, b: Vec3, color: Int) {
        push(cx, cy, cz, normal.x, normal.y, normal.z, color)
        push(cx + a.x, cy + a.y, cz + a.z, normal.x, normal.y, normal.z, color)
        push(cx + b.x, cy + b.y, cz + b.z, normal.x, normal.y, normal.z, color)
    }

    fun capsule(a: Vec3, b: Vec3, radius: Float, color: Int, segments: Int = 12) {
        cylinder(a, b, radius, radius, color, segments, caps = false)
        sphere(a.x, a.y, a.z, radius, color, segments, 6)
        sphere(b.x, b.y, b.z, radius, color, segments, 6)
    }

    fun cone(baseX: Float, baseY: Float, baseZ: Float, radius: Float, height: Float, color: Int, segments: Int = 10) {
        val apex = Vec3(baseX, baseY + height, baseZ)
        for (i in 0 until segments) {
            val t0 = i.toFloat() / segments * 2f * Math.PI.toFloat()
            val t1 = (i + 1).toFloat() / segments * 2f * Math.PI.toFloat()
            val p0 = Vec3(baseX + radius * kotlin.math.cos(t0), baseY, baseZ + radius * kotlin.math.sin(t0))
            val p1 = Vec3(baseX + radius * kotlin.math.cos(t1), baseY, baseZ + radius * kotlin.math.sin(t1))
            val n = (p0 - apex).cross(p1 - apex).normalized()
            push(apex.x, apex.y, apex.z, n.x, n.y, n.z, color)
            push(p0.x, p0.y, p0.z, n.x, n.y, n.z, color)
            push(p1.x, p1.y, p1.z, n.x, n.y, n.z, color)
            triNormal(baseX, baseY, baseZ, Vec3(0f, -1f, 0f), p1 - Vec3(baseX, baseY, baseZ), p0 - Vec3(baseX, baseY, baseZ), color)
        }
    }

    fun grid(x0: Float, x1: Float, z0: Float, z1: Float, nx: Int, nz: Int, color: Int) {
        for (i in 0 until nx) {
            for (j in 0 until nz) {
                val ax = x0 + (x1 - x0) * i / nx
                val bx = x0 + (x1 - x0) * (i + 1) / nx
                val az = z0 + (z1 - z0) * j / nz
                val bz = z0 + (z1 - z0) * (j + 1) / nz
                quad(ax, 0f, az, bx, 0f, az, bx, 0f, bz, ax, 0f, bz, 0f, 1f, 0f, color)
            }
        }
    }

    companion object {
        fun shade(color: Int, factor: Float): Int {
            val r = (((color shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
            val g = (((color shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
            val b = ((color and 0xFF) * factor).toInt().coerceIn(0, 255)
            return (color and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
    }
}

