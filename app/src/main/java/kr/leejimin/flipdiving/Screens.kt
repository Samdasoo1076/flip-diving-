package kr.leejimin.flipdiving

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kr.leejimin.flipdiving.core.DiverSpec
import kr.leejimin.flipdiving.core.Divers
import kr.leejimin.flipdiving.core.MapSpec
import kr.leejimin.flipdiving.core.Maps
import kr.leejimin.flipdiving.core.Prize
import kr.leejimin.flipdiving.core.SpinMachine
import kr.leejimin.flipdiving.core.Tricks
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// ---- shared chrome -------------------------------------------------------------------

internal fun GameView.drawHeader(canvas: Canvas, u: Ui, title: String, subtitle: String? = null) {
    val w = u.width
    val scrim = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, u.px(280f), 0x99000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, w, u.px(280f), scrim)
    u.arrowBack(canvas, u.pad + u.px(10f), u.px(78f), u.px(30f))
    u.text(canvas, title, w * 0.18f, u.px(94f), 46f, Palette.WHITE, Paint.Align.LEFT, u.titleFace, shadow = true)
    subtitle?.let { u.text(canvas, it, w * 0.18f, u.px(130f), 24f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace) }
    u.chip(canvas, w - u.pad, u.px(80f), formatCoins(progress.coins), "coin")
}

internal fun GameView.drawBackgroundWash(canvas: Canvas, u: Ui) {
    val paint = Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, u.height,
            intArrayOf(0xFF0B2036.toInt(), 0xFF071523.toInt()),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, u.width, u.height, paint)
    // soft glow blobs
    val glow = Paint().apply {
        shader = RadialGradient(
            u.width * 0.8f, u.height * 0.12f, u.width * 0.7f,
            intArrayOf(0x333FB8D0, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
    }
    canvas.drawCircle(u.width * 0.8f, u.height * 0.12f, u.width * 0.7f, glow)
}

// ---- menu ----------------------------------------------------------------------------

internal fun GameView.drawMenuScreen(canvas: Canvas, u: Ui) {
    val theme = Maps.of(progress.selectedMap).theme
    val w = u.width
    val h = u.height

    val sky = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, h * 0.8f, theme.skyTop, theme.skyBottom, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, w, h, sky)

    val sunX = w * 0.78f
    val sunY = h * 0.15f
    val glow = Paint().apply {
        shader = RadialGradient(
            sunX, sunY, w * 0.5f,
            intArrayOf(WorldRenderer.withAlpha(theme.sun, 120), WorldRenderer.withAlpha(theme.sun, 0)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
    }
    canvas.drawCircle(sunX, sunY, w * 0.5f, glow)
    val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.sun }
    canvas.drawCircle(sunX, sunY, w * 0.085f, sunPaint)

    // clouds
    val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt() }
    canvas.drawOval(RectF(w * 0.05f, h * 0.09f, w * 0.38f, h * 0.125f), cloud)
    canvas.drawOval(RectF(w * 0.14f, h * 0.065f, w * 0.45f, h * 0.105f), cloud)
    canvas.drawOval(RectF(w * 0.6f, h * 0.2f, w * 0.86f, h * 0.228f), cloud)

    // sea
    val waterTop = h * 0.62f
    val water = Paint().apply {
        shader = LinearGradient(0f, waterTop, 0f, h, theme.waterTop, theme.waterDeep, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, waterTop, w, h, water)
    val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = u.px(4f)
        color = WorldRenderer.withAlpha(theme.foam, 190)
    }
    for (band in 0 until 3) {
        val path = Path()
        val y = waterTop + u.px(10f) + band * u.px(26f)
        path.moveTo(0f, y)
        var x = 0f
        while (x <= w) {
            path.lineTo(x, y + sin(x / w * 8f + time * (1.2f + band * 0.3f) + band) * u.px(7f))
            x += w / 40f
        }
        wave.color = WorldRenderer.withAlpha(theme.foam, if (band == 0) 200 else 70)
        canvas.drawPath(path, wave)
    }

    // cliff silhouette on the left with a diver
    val cliff = Path()
    cliff.moveTo(0f, h * 0.55f)
    cliff.lineTo(w * 0.34f, h * 0.58f)
    cliff.lineTo(w * 0.30f, h * 0.66f)
    cliff.lineTo(w * 0.20f, h * 0.70f)
    cliff.lineTo(w * 0.12f, h * 0.80f)
    cliff.lineTo(0f, h * 0.86f)
    cliff.close()
    val rock = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WorldRenderer.shade(theme.rockDark, 0.85f) }
    canvas.drawPath(cliff, rock)
    val grass = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.foliage }
    canvas.drawRect(RectF(0f, h * 0.55f, w * 0.34f, h * 0.562f), grass)

    drawMenuDiver(canvas, u, w * 0.29f, h * 0.545f)

    // title
    u.text(canvas, "FLIP", u.pad, h * 0.185f, 138f, Palette.WHITE, Paint.Align.LEFT, u.titleFace, shadow = true, letterSpacing = 0.02f)
    u.text(canvas, "DIVING", u.pad, h * 0.30f, 138f, Palette.CORAL, Paint.Align.LEFT, u.titleFace, shadow = true, letterSpacing = 0.02f)
    u.text(canvas, "원터치 물리 다이빙", u.pad + u.px(4f), h * 0.365f, 34f, Palette.WHITE, Paint.Align.LEFT, u.bodyFace, shadow = true)

    // chips
    u.chip(canvas, w - u.pad, u.px(80f), formatCoins(progress.coins), "coin")
    val bestLabel = "최고 ${String.format("%,d", progress.bestScore)}"
    u.chip(canvas, u.pad + u.textWidth(bestLabel, 34f) + u.px(96f), u.px(80f), bestLabel, "star")

    // selection summary
    val summary = "${progress.diverSpec.name}  ·  ${progress.mapSpec.name}"
    u.text(canvas, summary, w / 2f, h * 0.462f, 30f, 0xE6FFFFFF.toInt(), Paint.Align.CENTER, u.bodyFace, shadow = true)

    // buttons
    for (hot in menuHots()) {
        when (hot.id) {
            "play" -> u.button(canvas, hot.rect, "다이빙 시작", Palette.CORAL, Palette.WHITE, 46f)
            "divers", "maps", "spin", "settings" -> {
                val label = when (hot.id) {
                    "divers" -> "다이버"
                    "maps" -> "맵"
                    "spin" -> "뽑기"
                    else -> "설정"
                }
                u.round(canvas, hot.rect, u.px(22f), 0xB3102030.toInt())
                u.roundStroke(canvas, hot.rect, u.px(22f), 0x40FFFFFF, 2f)
                menuIcon(canvas, u, hot.id, hot.rect.centerX(), hot.rect.top + hot.rect.height() * 0.36f)
                u.text(canvas, label, hot.rect.centerX(), hot.rect.bottom - u.px(20f), 27f, Palette.WHITE, Paint.Align.CENTER, u.boldFace)
            }
        }
    }
    u.text(canvas, "조작법 보기", w / 2f, h * 0.765f, 27f, 0xCCFFFFFF.toInt(), Paint.Align.CENTER, u.bodyFace)

    u.text(canvas, "v1.0.0 · 광고 없음 · 오프라인", w / 2f, h - u.px(30f), 22f, 0x88FFFFFF.toInt(), Paint.Align.CENTER, u.bodyFace)
    toast?.let { drawToast(canvas, u, it) }
}

private fun GameView.drawMenuDiver(canvas: Canvas, u: Ui, x: Float, y: Float) {
    val scale = u.px(2.0f)
    val skin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFCF9E.toInt() }
    val suit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.CORAL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = u.px(11f)
        color = 0xFF243447.toInt()
    }
    canvas.save()
    canvas.rotate(-8f, x, y)
    stroke.strokeWidth = u.px(13f)
    stroke.color = 0xFF243447.toInt()
    canvas.drawLine(x, y - 34f * scale, x, y - 30f * scale, stroke)
    canvas.drawLine(x, y - 10f * scale, x, y + 30f * scale, stroke)
    stroke.strokeWidth = u.px(10f)
    canvas.drawLine(x - 22f * scale, y + 2f * scale, x + 22f * scale, y + 10f * scale, stroke)
    canvas.drawLine(x + 12f * scale, y + 22f * scale, x + 22f * scale, y + 46f * scale, stroke)
    canvas.drawLine(x - 12f * scale, y + 22f * scale, x - 20f * scale, y + 46f * scale, stroke)
    suit.color = Palette.CORAL
    canvas.drawRoundRect(RectF(x - 13f * scale, y - 34f * scale, x + 13f * scale, y + 4f * scale), 10f * scale, 10f * scale, suit)
    canvas.drawCircle(x, y - 50f * scale, 10f * scale, skin)
    canvas.restore()
}

private fun GameView.menuIcon(canvas: Canvas, u: Ui, id: String, cx: Float, cy: Float) {
    val r = u.px(19f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9FE3F0.toInt() }
    when (id) {
        "divers" -> {
            canvas.drawCircle(cx, cy - r * 0.4f, r * 0.42f, paint)
            val path = Path()
            path.moveTo(cx - r * 0.7f, cy + r * 0.8f)
            path.quadTo(cx, cy - r * 0.2f, cx + r * 0.7f, cy + r * 0.8f)
            path.close()
            canvas.drawPath(path, paint)
        }
        "maps" -> {
            val path = Path()
            path.moveTo(cx - r * 0.9f, cy + r * 0.6f)
            path.lineTo(cx - r * 0.2f, cy - r * 0.7f)
            path.lineTo(cx + r * 0.3f, cy + r * 0.5f)
            path.lineTo(cx + r * 0.9f, cy - r * 0.4f)
            canvas.drawPath(path, Paint(paint).apply { style = Paint.Style.STROKE; strokeWidth = u.px(4f) })
        }
        "spin" -> {
            canvas.drawCircle(cx, cy, r * 0.9f, Paint(paint).apply { style = Paint.Style.STROKE; strokeWidth = u.px(4f) })
            canvas.drawLine(cx, cy, cx + r * 0.55f, cy - r * 0.55f, Paint(paint).apply { strokeWidth = u.px(4f); strokeCap = Paint.Cap.ROUND })
            canvas.drawCircle(cx, cy, r * 0.16f, paint)
        }
        else -> {
            val wheel = Paint(paint).apply { style = Paint.Style.STROKE; strokeWidth = u.px(4f) }
            canvas.drawCircle(cx, cy, r * 0.55f, wheel)
            for (i in 0 until 8) {
                val a = i * PI.toFloat() / 4f
                canvas.drawLine(
                    cx + cos(a) * r * 0.55f, cy + sin(a) * r * 0.55f,
                    cx + cos(a) * r * 0.95f, cy + sin(a) * r * 0.95f, wheel,
                )
            }
        }
    }
}

// ---- divers shop ---------------------------------------------------------------------

internal fun GameView.drawDiversScreen(canvas: Canvas, u: Ui) {
    drawBackgroundWash(canvas, u)
    drawHeader(canvas, u, "다이버", "무게·회전력이 실제로 달라요")

    val w = u.width
    val h = u.height
    var top = h * 0.15f
    val cardH = h * 0.185f
    val gap = h * 0.012f
    for (spec in Divers.all) {
        val card = RectF(w * 0.05f, top, w * 0.95f, top + cardH)
        val owned = spec.id in progress.unlockedDivers
        val selected = progress.selectedDiver == spec.id
        u.round(canvas, card, u.px(26f), if (selected) 0xF22A4A66.toInt() else Palette.PANEL)
        u.roundStroke(canvas, card, u.px(26f), if (selected) Palette.CORAL else 0x22FFFFFF, if (selected) 3f else 2f)

        drawAvatar(canvas, u, spec, card.left + u.px(78f), card.centerY() - u.px(10f), u.px(46f))

        val textLeft = card.left + u.px(150f)
        u.text(canvas, spec.name, textLeft, card.top + u.px(58f), 36f, Palette.WHITE, Paint.Align.LEFT, u.titleFace)
        u.text(canvas, spec.tagline, textLeft, card.top + u.px(92f), 24f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)

        val barLeft = textLeft
        val barWidth = card.width() * 0.44f
        val labels = listOf("파워" to ((spec.jumpFactor - 0.9f) / 0.25f), "회전" to ((spec.spinAccel - 14f) / 23f), "안정" to ((spec.stability - 0.8f) / 0.6f))
        var barY = card.top + u.px(118f)
        val barColors = listOf(Palette.CORAL, Palette.TEAL, Palette.GREEN)
        for ((i, pair) in labels.withIndex()) {
            u.text(canvas, pair.first, barLeft, barY + u.px(9f), 20f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
            val bar = RectF(barLeft + u.px(56f), barY, barLeft + u.px(56f) + barWidth, barY + u.px(8f))
            u.statBar(canvas, bar, pair.second.coerceIn(0.05f, 1f), barColors[i])
            barY += u.px(20f)
        }

        val button = RectF(card.right - w * 0.26f, card.centerY() - h * 0.032f, card.right - w * 0.035f, card.centerY() + h * 0.032f)
        when {
            selected -> {
                u.round(canvas, button, u.px(20f), 0x33FF6B57)
                u.text(canvas, "장착 중", button.centerX(), button.centerY() + u.px(10f), 26f, Palette.CORAL, Paint.Align.CENTER, u.titleFace)
            }
            owned -> u.button(canvas, button, "선택", Palette.TEAL, Palette.INK, 28f, 20f)
            else -> {
                u.button(canvas, button, "${formatCoins(spec.price)} C", Palette.GOLD, Palette.INK, 26f, 20f)
            }
        }
        if (!owned) {
            u.round(canvas, card, u.px(26f), 0x66000000)
            u.text(canvas, "LOCK", card.left + u.px(78f), card.centerY() + u.px(58f), 18f, 0x99FFFFFF.toInt(), Paint.Align.CENTER, u.titleFace, letterSpacing = 0.2f)
        }
        top += cardH + gap
    }
    toast?.let { drawToast(canvas, u, it) }
}

private fun GameView.drawAvatar(canvas: Canvas, u: Ui, spec: DiverSpec, cx: Float, cy: Float, r: Float) {
    val suit = when (spec.id) {
        kr.leejimin.flipdiving.core.DiverId.ROOKIE -> Palette.CORAL
        kr.leejimin.flipdiving.core.DiverId.BODYBUILDER -> 0xFFB33A3A.toInt()
        kr.leejimin.flipdiving.core.DiverId.NINJA -> 0xFF2E3B56.toInt()
        kr.leejimin.flipdiving.core.DiverId.PENGUIN -> 0xFF2A2F36.toInt()
    }
    u.circle(canvas, cx, cy, r, 0x33000000)
    val suitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = suit }
    val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFCF9E.toInt() }
    canvas.drawRoundRect(RectF(cx - r * 0.62f, cy + r * 0.05f, cx + r * 0.62f, cy + r * 0.95f), r * 0.3f, r * 0.3f, suitPaint)
    if (spec.id == kr.leejimin.flipdiving.core.DiverId.PENGUIN) {
        val belly = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        canvas.drawOval(RectF(cx - r * 0.34f, cy + r * 0.2f, cx + r * 0.34f, cy + r * 0.9f), belly)
    }
    if (spec.id == kr.leejimin.flipdiving.core.DiverId.ROOKIE || spec.id == kr.leejimin.flipdiving.core.DiverId.BODYBUILDER) {
        canvas.drawCircle(cx, cy - r * 0.3f, r * 0.42f, skinPaint)
        if (spec.id == kr.leejimin.flipdiving.core.DiverId.BODYBUILDER) {
            val arm = Paint(suitPaint).apply { strokeWidth = r * 0.24f; strokeCap = Paint.Cap.ROUND }
            canvas.drawLine(cx - r * 0.55f, cy + r * 0.25f, cx - r * 0.85f, cy + r * 0.75f, arm)
            canvas.drawLine(cx + r * 0.55f, cy + r * 0.25f, cx + r * 0.85f, cy + r * 0.75f, arm)
        }
    } else {
        canvas.drawCircle(cx, cy - r * 0.3f, r * 0.42f, if (spec.id == kr.leejimin.flipdiving.core.DiverId.PENGUIN) suitPaint else 0xFF1B2436.toInt().let { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it } })
        val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (spec.id == kr.leejimin.flipdiving.core.DiverId.PENGUIN) 0xFFFF9E2C.toInt() else Palette.CORAL }
        canvas.drawRect(RectF(cx - r * 0.42f, cy - r * 0.38f, cx + r * 0.42f, cy - r * 0.28f), band)
    }
}

// ---- maps shop -----------------------------------------------------------------------

internal fun GameView.drawMapsScreen(canvas: Canvas, u: Ui) {
    drawBackgroundWash(canvas, u)
    drawHeader(canvas, u, "맵", "맵마다 절벽·물·분위기가 달라요")

    val w = u.width
    val h = u.height
    var top = h * 0.15f
    val cardH = h * 0.185f
    val gap = h * 0.012f
    for (map in Maps.all) {
        val card = RectF(w * 0.05f, top, w * 0.95f, top + cardH)
        val owned = map.id in progress.unlockedMaps
        val selected = progress.selectedMap == map.id
        u.round(canvas, card, u.px(26f), if (selected) 0xF22A4A66.toInt() else Palette.PANEL)
        u.roundStroke(canvas, card, u.px(26f), if (selected) Palette.CORAL else 0x22FFFFFF, if (selected) 3f else 2f)

        val preview = RectF(card.left + u.px(18f), card.top + u.px(20f), card.left + u.px(18f) + card.width() * 0.30f, card.bottom - u.px(20f))
        drawMapPreview(canvas, u, map, preview)

        val textLeft = preview.right + u.px(22f)
        u.text(canvas, map.name, textLeft, card.top + u.px(56f), 34f, Palette.WHITE, Paint.Align.LEFT, u.titleFace)
        u.text(canvas, map.tagline, textLeft, card.top + u.px(88f), 22f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
        val best = progress.bestScoreFor(map.id)
        u.text(
            canvas,
            if (best > 0) "최고 ${String.format("%,d", best)}" else "아직 기록 없음",
            textLeft, card.top + u.px(124f), 22f,
            if (best > 0) Palette.GOLD else 0x88FFFFFF.toInt(), Paint.Align.LEFT, u.bodyFace,
        )
        if (map.bounce > 1f) {
            u.text(canvas, "탄성 보너스 +${((map.bounce - 1f) * 100).toInt()}%", textLeft, card.top + u.px(154f), 21f, Palette.TEAL, Paint.Align.LEFT, u.boldFace)
        }

        val button = RectF(card.right - w * 0.26f, card.centerY() - h * 0.032f, card.right - w * 0.035f, card.centerY() + h * 0.032f)
        when {
            selected -> {
                u.round(canvas, button, u.px(20f), 0x33FF6B57)
                u.text(canvas, "플레이 중", button.centerX(), button.centerY() + u.px(9f), 25f, Palette.CORAL, Paint.Align.CENTER, u.titleFace)
            }
            owned -> u.button(canvas, button, "선택", Palette.TEAL, Palette.INK, 28f, 20f)
            else -> u.button(canvas, button, "${formatCoins(map.price)} C", Palette.GOLD, Palette.INK, 26f, 20f)
        }
        if (!owned) {
            u.round(canvas, card, u.px(26f), 0x55000000)
            u.text(canvas, "LOCK", preview.centerX(), preview.centerY() + u.px(6f), 22f, 0xCCFFFFFF.toInt(), Paint.Align.CENTER, u.titleFace, letterSpacing = 0.2f)
        }
        top += cardH + gap
    }
    toast?.let { drawToast(canvas, u, it) }
}

private fun GameView.drawMapPreview(canvas: Canvas, u: Ui, map: MapSpec, r: RectF) {
    canvas.save()
    val clip = Path().apply { addRoundRect(r, u.px(18f), u.px(18f), Path.Direction.CW) }
    canvas.clipPath(clip)
    val theme = map.theme
    canvas.drawRect(r, Paint().apply {
        shader = LinearGradient(r.left, r.top, r.left, r.bottom, theme.skyTop, theme.skyBottom, Shader.TileMode.CLAMP)
    })
    canvas.drawCircle(r.right - r.width() * 0.2f, r.top + r.height() * 0.22f, r.width() * 0.12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.sun })
    canvas.drawRect(RectF(r.left, r.top + r.height() * 0.62f, r.right, r.bottom), Paint().apply {
        shader = LinearGradient(r.left, r.top + r.height() * 0.62f, r.left, r.bottom, theme.waterTop, theme.waterDeep, Shader.TileMode.CLAMP)
    })
    val rock = Path()
    rock.moveTo(r.left, r.top + r.height() * 0.30f)
    rock.lineTo(r.left + r.width() * 0.6f, r.top + r.height() * 0.34f)
    rock.lineTo(r.left + r.width() * 0.55f, r.top + r.height() * 0.66f)
    rock.lineTo(r.left, r.top + r.height() * 0.72f)
    rock.close()
    canvas.drawPath(rock, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.rockMid })
    canvas.drawRect(RectF(r.left, r.top + r.height() * 0.62f, r.left + r.width() * 0.25f, r.top + r.height() * 0.66f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.foliage })
    if (map.id == kr.leejimin.flipdiving.core.MapId.TRAMPOLINE) {
        canvas.drawRect(RectF(r.left + r.width() * 0.55f, r.top + r.height() * 0.58f, r.right, r.top + r.height() * 0.66f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B5E8C.toInt() })
    }
    canvas.restore()
}

// ---- spin machine --------------------------------------------------------------------

internal fun GameView.drawSpinScreen(canvas: Canvas, u: Ui) {
    drawBackgroundWash(canvas, u)
    drawHeader(canvas, u, "스핀 머신", "코인으로 트릭·다이버·맵을 뽑아요")

    val w = u.width
    val h = u.height
    val cx = w / 2f
    val cy = h * 0.40f
    val radius = min(w * 0.40f, h * 0.205f)

    // glow
    val glowPaint = Paint().apply {
        shader = RadialGradient(cx, cy, radius * 1.8f, intArrayOf(0x5546E0F0, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
    }
    canvas.drawCircle(cx, cy, radius * 1.8f, glowPaint)

    // outer ring
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFC94D.toInt() }
    canvas.drawCircle(cx, cy, radius * 1.07f, ringPaint)
    val darkRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF10203A.toInt() }
    canvas.drawCircle(cx, cy, radius * 1.01f, darkRing)

    canvas.save()
    canvas.rotate(wheelAngle, cx, cy)
    val sliceColors = intArrayOf(
        0xFF1F4C63.toInt(), 0xFF256D7A.toInt(), 0xFFB33A4A.toInt(), 0xFF1F4C63.toInt(),
        0xFFFF6B57.toInt(), 0xFF1F4C63.toInt(), 0xFF2E7D5B.toInt(), 0xFFFFC94D.toInt(),
    )
    for (i in SpinMachine.slots.indices) {
        val start = -90f - 22.5f + i * 45f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sliceColors[i % sliceColors.size] }
        canvas.drawArc(RectF(cx - radius, cy - radius, cx + radius, cy + radius), start, 45f, true, paint)
        // label
        val mid = Math.toRadians((start + 22.5f).toDouble())
        val lx = cx + cos(mid).toFloat() * radius * 0.66f
        val ly = cy + sin(mid).toFloat() * radius * 0.66f
        canvas.save()
        canvas.rotate(start + 22.5f + 90f, lx, ly)
        u.text(
            canvas, SpinMachine.slots[i].label, lx, ly + u.px(10f), 30f,
            if (i == 7) Palette.INK else Palette.WHITE, Paint.Align.CENTER, u.titleFace,
        )
        canvas.restore()
    }
    canvas.restore()

    // hub
    val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B2036.toInt() }
    canvas.drawCircle(cx, cy, radius * 0.24f, hubPaint)
    val hubRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = u.px(4f)
        color = 0xFFFFC94D.toInt()
    }
    canvas.drawCircle(cx, cy, radius * 0.24f, hubRing)
    u.text(canvas, "FLIP", cx, cy + u.px(10f), 26f, Palette.WHITE, Paint.Align.CENTER, u.titleFace, letterSpacing = 0.1f)

    // pointer
    val pointer = Path()
    pointer.moveTo(cx, cy - radius * 1.16f)
    pointer.lineTo(cx - radius * 0.1f, cy - radius * 1.02f)
    pointer.lineTo(cx + radius * 0.1f, cy - radius * 1.02f)
    pointer.close()
    canvas.drawPath(pointer, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.CORAL })
    canvas.drawCircle(cx, cy - radius * 1.16f, u.px(9f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.CORAL })

    // spin button
    val canSpin = !wheelSpinning && progress.coins >= SpinMachine.COST
    for (hot in spinHots()) {
        if (hot.id != "spinGo") continue
        val color = if (canSpin) Palette.CORAL else 0xFF32455C.toInt()
        val label = if (wheelSpinning) "돌아가는 중..." else "뽑기  ·  ${SpinMachine.COST} 코인"
        u.button(canvas, hot.rect, label, color, if (canSpin) Palette.WHITE else 0x99FFFFFF.toInt(), 34f)
    }

    // result + odds
    val message = when {
        wheelSpinning -> "행운을 빌어요!"
        wheelPrize != null -> "결과: ${wheelPrize!!.label}"
        else -> "한 번에 ${SpinMachine.COST} 코인"
    }
    u.text(canvas, message, w / 2f, h * 0.645f, 31f, Palette.WHITE, Paint.Align.CENTER, u.boldFace, shadow = true)
    u.text(canvas, "미보유 트릭·다이버·맵만 나와요. 다 모으면 코인으로 대체!", w / 2f, h * 0.68f, 22f, Palette.MUTED, Paint.Align.CENTER, u.bodyFace)
    u.text(canvas, "보유 코인 ${formatCoins(progress.coins)}", w / 2f, h * 0.83f, 26f, Palette.GOLD, Paint.Align.CENTER, u.boldFace)
    toast?.let { drawToast(canvas, u, it) }
}

// ---- settings ------------------------------------------------------------------------

internal fun GameView.drawSettingsScreen(canvas: Canvas, u: Ui) {
    drawBackgroundWash(canvas, u)
    drawHeader(canvas, u, "설정")

    val w = u.width
    val h = u.height
    val rows = listOf(
        Triple("sound", "사운드", if (progress.soundOn) "켜짐" else "꺼짐"),
        Triple("howto", "조작법", "보기"),
        Triple("reset", "진행 초기화", if (resetArmed) "한 번 더 누르기" else "코인·해금 삭제"),
    )
    for ((index, row) in rows.withIndex()) {
        val top = h * 0.2f + index * h * 0.1f
        val rect = RectF(w * 0.05f, top, w * 0.95f, top + h * 0.08f)
        u.round(canvas, rect, u.px(22f), Palette.PANEL)
        u.text(canvas, row.second, rect.left + u.px(32f), rect.centerY() + u.px(11f), 32f, Palette.WHITE, Paint.Align.LEFT, u.boldFace)
        when (row.first) {
            "sound" -> {
                val track = RectF(rect.right - u.px(130f), rect.centerY() - u.px(20f), rect.right - u.px(30f), rect.centerY() + u.px(20f))
                u.round(canvas, track, track.height() / 2, if (progress.soundOn) Palette.GREEN else 0xFF3A4A5C.toInt())
                val knobX = if (progress.soundOn) track.right - track.height() / 2 else track.left + track.height() / 2
                u.circle(canvas, knobX, track.centerY(), track.height() / 2 - u.px(4f), Palette.WHITE)
            }
            else -> {
                val color = if (row.first == "reset" && resetArmed) Palette.RED else Palette.MUTED
                u.text(canvas, row.third, rect.right - u.px(32f), rect.centerY() + u.px(10f), 26f, color, Paint.Align.RIGHT, u.bodyFace)
            }
        }
    }

    u.text(canvas, "진행 상황은 이 기기에만 저장돼요 (오프라인).", w * 0.08f, h * 0.55f, 24f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
    u.text(canvas, "인터넷 권한도 쓰지 않습니다. 광고·결제 없음.", w * 0.08f, h * 0.585f, 24f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)

    val stats = "총 ${progress.totalRuns}판 · 다이브 ${progress.totalDives}회 · 누적 ${formatCoins(progress.totalCoinsEarned)} 코인"
    u.text(canvas, stats, w * 0.08f, h * 0.64f, 24f, Palette.TEAL, Paint.Align.LEFT, u.bodyFace)

    u.text(canvas, "FLIP DIVING 1.0.0", w / 2f, h * 0.9f, 26f, 0x88FFFFFF.toInt(), Paint.Align.CENTER, u.titleFace, letterSpacing = 0.1f)
    u.text(canvas, "Kotlin · Canvas · 절차적 사운드", w / 2f, h * 0.925f, 22f, 0x66FFFFFF.toInt(), Paint.Align.CENTER, u.bodyFace)
    toast?.let { drawToast(canvas, u, it) }
}

// ---- how to play ---------------------------------------------------------------------

internal fun GameView.drawHowtoScreen(canvas: Canvas, u: Ui) {
    drawBackgroundWash(canvas, u)
    drawHeader(canvas, u, "조작법")

    val w = u.width
    val h = u.height
    val steps = listOf(
        "1" to ("파워 조절" to "다이빙대 위에서 화면을 꾹 누르면 파워가 차오릅니다. 점선 궤적을 보고 부표 사이에 떨어질 타이밍에 손을 떼세요."),
        "2" to ("공중 회전" to "도약한 뒤 다시 꾹 누르면 몸을 말아 빠르게 회전합니다. 화면 왼쪽을 누르면 뒤돌기(스핀 머신으로 해금)."),
        "3" to ("입수 각도" to "손을 떼면 몸이 펴지며 회전이 줄어듭니다. 물에 수직으로 들어갈수록 PERFECT 판정과 높은 배수를 받아요."),
        "4" to ("사이클" to "4개 높이를 모두 성공하면 다시 낮은 절벽부터, 부표 간격은 좁아지고 코인 배수는 커집니다. 실수하면 래그돌로 물장구!"),
    )
    var y = h * 0.17f
    for ((number, pair) in steps) {
        u.circle(canvas, w * 0.12f, y + u.px(10f), u.px(28f), 0x33FF6B57)
        u.text(canvas, number, w * 0.12f, y + u.px(22f), 34f, Palette.CORAL, Paint.Align.CENTER, u.titleFace)
        u.text(canvas, pair.first, w * 0.2f, y + u.px(4f), 34f, Palette.WHITE, Paint.Align.LEFT, u.titleFace)
        u.text(canvas, pair.second, w * 0.2f, y + u.px(52f), 24f, Palette.MUTED, Paint.Align.LEFT, u.bodyFace)
        y += h * 0.115f
    }

    val panel = RectF(w * 0.06f, h * 0.66f, w * 0.94f, h * 0.84f)
    u.panel(canvas, panel, 26f)
    u.text(canvas, "트릭 & 해금", panel.left + u.px(30f), panel.top + u.px(46f), 30f, Palette.GOLD, Paint.Align.LEFT, u.titleFace)
    val tricks = listOf(
        "앞돌기" to "기본",
        "뒤돌기" to "왼쪽 터치",
        "폭탄 입수" to "말아서 수직",
        "스트레이트" to "회전 0",
        "쿼드 스핀" to "4바퀴+",
        "블라인드" to "2바퀴+ 머리",
    )
    var tx = panel.left + u.px(30f)
    var ty = panel.top + u.px(96f)
    for ((index, pair) in tricks.withIndex()) {
        val unlocked = Tricks.all.any { it.name == pair.first && it.id in progress.unlockedTricks }
        u.text(canvas, "· ${pair.first}", tx, ty, 24f, if (unlocked) Palette.GREEN else 0x77FFFFFF, Paint.Align.LEFT, u.bodyFace)
        tx += panel.width() / 2f
        if (index % 2 == 1) {
            tx = panel.left + u.px(30f)
            ty += u.px(38f)
        }
    }
    toast?.let { drawToast(canvas, u, it) }
}
