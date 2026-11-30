package kr.leejimin.flipdiving.gl

import kr.leejimin.flipdiving.core.GameSession
import kr.leejimin.flipdiving.core.MapId
import kr.leejimin.flipdiving.core.MapTheme
import kr.leejimin.flipdiving.core.Vec3

/** Builds the static 3D world (terrain, clouds, islands) for a stage. Pure Kotlin, no GL calls. */
object WorldGeometry {

    fun build(session: GameSession): Mesh {
        val b = MeshBuilder()
        val theme = session.map.theme
        val h = session.step.height

        farScenery(b, theme)
        when (session.map.id) {
            MapId.CLIFF -> cliff(b, theme, h)
            MapId.TREE -> tree(b, theme, h)
            MapId.CASTLE -> castle(b, theme, h)
            MapId.TRAMPOLINE -> trampoline(b, theme, h)
        }
        heightSign(b, theme, h)
        return b.build()
    }

    private fun farScenery(b: MeshBuilder, theme: MapTheme) {
        val ridge = mix(MeshBuilder.shade(theme.rockMid, 0.95f), theme.haze, 0.6f)
        for (i in 0 until 7) {
            val x = -120f + i * 36f
            b.cone(x, -2f, -120f, 22f, 7f + (i % 4) * 3f, ridge, 6)
        }
        for (i in 0 until 6) {
            val cx = -50f + i * 22f
            val cy = 36f + (i % 3) * 7f
            val cz = -80f - (i % 4) * 10f
            val white = 0xF4FAFF
            b.sphere(cx, cy, cz, 5.5f + (i % 3), white, 9, 6)
            b.sphere(cx + 5f, cy - 1.2f, cz + 2f, 4f, white, 9, 6)
            b.sphere(cx - 4.5f, cy - 1.4f, cz - 2f, 3.6f, white, 9, 6)
        }
        // Sail boat well past the buoys.
        b.boxRange(27f, 0f, -42f, 29.4f, 0.6f, -41.2f, 0xF2F6FA, shade = false)
        b.cone(28.2f, 0.5f, -41.6f, 0.9f, 2.8f, 0xFFFFFF, 3)
    }

    private fun cliff(b: MeshBuilder, theme: MapTheme, h: Float) {
        // Stepped rock mass: wider at the bottom, flush with the launch edge on top.
        for (i in 0 until 5) {
            val y0 = -1.5f + (h + 1.5f) * i / 5f
            val y1 = -1.5f + (h + 1.5f) * (i + 1) / 5f
            val edge = -3.4f + 3.4f * (i / 4f)
            val color = if (i % 2 == 0) theme.rockMid else MeshBuilder.shade(theme.rockMid, 1.08f)
            b.boxRange(-42f, y0, -7f, edge, y1, 0.6f, color)
            b.boxRange(-42f, y0, 0.6f, edge, y1, 1.4f, MeshBuilder.shade(color, 1.12f))
            b.boxRange(-42f, y1 - 0.12f, 0.6f, edge, y1, 1.6f, MeshBuilder.shade(theme.rockDark, 0.95f), shade = false)
        }
        // Grass cap.
        b.boxRange(-42f, h, -6f, -0.05f, h + 0.22f, 2.1f, theme.foliage)
        b.boxRange(-41.8f, h + 0.22f, -5.8f, -0.2f, h + 0.3f, 1.9f, MeshBuilder.shade(theme.foliage, 1.14f))
        // Launch board over the lip.
        b.boxRange(-3.0f, h + 0.06f, -0.85f, 0.35f, h + 0.2f, 0.85f, 0xE7D6B3)
        b.boxRange(-2.9f, h - 0.05f, -0.6f, -0.4f, h + 0.08f, 0.6f, 0xB79A6D)
        // Rocks in the water (light so they read as boulders).
        b.sphere(-12f, -0.1f, 8f, 1.6f, 0x9AA6AE, 9, 6)
        b.sphere(16f, -0.2f, -12f, 2.2f, 0x8E9AA2, 9, 6)
    }

    private fun tree(b: MeshBuilder, theme: MapTheme, h: Float) {
        b.cylinder(Vec3(-3.2f, -2f, 0f), Vec3(-2.8f, h, 0f), 2.9f, 1.8f, theme.rockMid, 18, caps = false)
        b.cylinder(Vec3(-3.4f, -2f, 1.5f), Vec3(-3.0f, h, 1.3f), 1.2f, 0.8f, theme.rockLight, 12, caps = false)
        for (i in 0 until 7) {
            val a = i * 0.9f
            b.cylinder(
                Vec3(-2.8f, 1.2f, 0f),
                Vec3(-2.8f + kotlin.math.cos(a) * 5.5f, -0.6f, kotlin.math.sin(a) * 5.5f),
                0.6f, 0.12f, theme.rockDark, 7, caps = false,
            )
        }
        // Branch platform.
        b.boxRange(-4.6f, h - 0.1f, -1.6f, 0.6f, h + 0.3f, 1.6f, theme.rockLight)
        b.boxRange(-4.6f, h + 0.3f, -1.6f, 0.6f, h + 0.4f, 1.6f, theme.foliage)
        // Canopy above.
        for (i in 0 until 16) {
            val a = i * 0.75f
            val cx = -3.6f + kotlin.math.cos(a) * (3.2f + (i % 4))
            val cz = kotlin.math.sin(a) * (3.2f + (i % 3))
            val cy = h + 2.6f + (i % 5) * 1.1f
            b.sphere(cx, cy, cz, 2.3f + (i % 3) * 0.7f, MeshBuilder.shade(theme.foliage, if (i % 2 == 0) 1f else 0.88f), 10, 6)
        }
        for (i in 0 until 4) {
            b.cylinder(
                Vec3(-4.4f + i * 1.7f, h - 0.1f, 1.7f),
                Vec3(-4.4f + i * 1.7f, h - 2.4f - (i % 3), 1.7f),
                0.05f, 0.03f, theme.foliage, 5, caps = false,
            )
        }
    }

    private fun castle(b: MeshBuilder, theme: MapTheme, h: Float) {
        // Keep: shadowed main mass plus a lit front wall.
        b.boxRange(-9f, -1f, -3.5f, 0f, h, 2.4f, theme.rockMid)
        b.boxRange(-9f, -1f, 2.4f, -0.1f, h * 0.98f, 3.6f, theme.rockLight)
        // Battlements along the front edge.
        b.boxRange(-9f, h, -3.5f, 0f, h + 0.6f, 3.6f, theme.rockLight)
        for (i in 0 until 5) {
            val x0 = -8.6f + i * 1.9f
            b.boxRange(x0, h + 0.6f, 2.6f, x0 + 1.1f, h + 1.4f, 3.6f, theme.rockMid)
        }
        // Windows.
        b.boxRange(-4.4f, h * 0.52f, 3.6f, -2.9f, h * 0.52f + 2.4f, 3.75f, 0x24262D, shade = false)
        b.boxRange(-7.2f, h * 0.25f, 3.6f, -5.9f, h * 0.25f + 1.9f, 3.75f, 0x24262D, shade = false)
        b.boxRange(-2.2f, h * 0.25f, 3.6f, -0.9f, h * 0.25f + 1.9f, 3.75f, 0x24262D, shade = false)
        // Flag on the front corner.
        b.boxRange(-1.2f, h + 0.6f, 2.8f, -1.0f, h + 5.2f, 3.0f, 0x3B2C22)
        b.boxRange(-1.0f, h + 4.2f, 2.9f, 0.8f, h + 5.2f, 3.0f, theme.accent, shade = false)
        // Side tower with a pointed roof.
        b.cylinder(Vec3(-11f, -1f, 1f), Vec3(-11f, h * 0.72f, 1f), 2.6f, 2.2f, theme.rockLight, 14)
        b.cone(-11f, h * 0.72f, 1f, 2.9f, 3.8f, theme.accent, 14)
    }

    private fun trampoline(b: MeshBuilder, theme: MapTheme, h: Float) {
        // White pool deck.
        b.boxRange(-12f, -1.5f, -6f, 0f, h, 6f, theme.rockLight)
        b.boxRange(-12f, h, -6f, -0.05f, h + 0.35f, 6f, theme.rockMid)
        // Trampoline frame + bed at the lip.
        b.boxRange(-3.3f, h + 0.35f, -1.9f, 0.3f, h + 0.6f, 1.9f, 0x22303C)
        b.boxRange(-3.0f, h + 0.6f, -1.6f, 0.1f, h + 0.7f, 1.6f, 0x1B5E8C)
        val cx = -1.45f
        for (i in 0 until 10) {
            val a = i * 0.628f
            b.cylinder(
                Vec3(cx + kotlin.math.cos(a) * 1.7f, h + 0.62f, kotlin.math.sin(a) * 1.7f),
                Vec3(cx + kotlin.math.cos(a) * 1.95f, h + 0.85f, kotlin.math.sin(a) * 1.95f),
                0.06f, 0.06f, theme.accent, 5, caps = false,
            )
        }
        // Ladder.
        b.boxRange(-5.4f, h * 0.3f, 5.2f, -5.25f, h + 0.3f, 5.35f, theme.rockDark)
        b.boxRange(-4.2f, h * 0.3f, 5.2f, -4.05f, h + 0.3f, 5.35f, theme.rockDark)
        for (i in 0 until 4) {
            b.boxRange(-5.3f, h * 0.35f + i * 1.1f, 5.2f, -4.1f, h * 0.35f + i * 1.1f + 0.12f, 5.35f, theme.rockDark)
        }
    }

    private fun heightSign(b: MeshBuilder, theme: MapTheme, h: Float) {
        b.boxRange(-3.7f, h, 1.9f, -3.55f, h + 2.4f, 2.05f, 0x6B5A45)
        b.boxRange(-4.6f, h + 2.3f, 1.85f, -2.6f, h + 3.1f, 1.95f, 0xF7F3E8, shade = false)
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val ar = (a shr 16) and 0xFF
        val ag = (a shr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b shr 16) and 0xFF
        val bg = (b shr 8) and 0xFF
        val bb = b and 0xFF
        val r = (ar + (br - ar) * t).toInt()
        val g = (ag + (bg - ag) * t).toInt()
        val bl = (ab + (bb - ab) * t).toInt()
        return (a and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or bl
    }
}
