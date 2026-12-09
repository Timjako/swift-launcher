package lu.swift.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

private fun parse(d: String): Path =
    try { PathParser().parsePathString(d).toPath() } catch (e: Throwable) { Path() }

/** Dessin provisoire de la voiture (vue de côté). Sera remplacé par un vrai modèle 3D. */
private class CarPaths {
    val body = parse("M 40 155 L 61 155 A 37 37 0 1 1 129 155 L 311 155 A 37 37 0 1 1 379 155 L 424 155 Q 433 153 433 142 L 432 112 Q 432 100 424 98 Q 380 84 338 73 L 270 21 Q 242 13 200 13 Q 150 13 108 19 L 64 68 L 46 74 Q 35 78 34 90 L 34 140 Q 34 152 40 155 Z")
    val glassFront = parse("M 330 71 L 272 25 Q 240 19 206 19 L 196 71 Z")
    val glassRear = parse("M 188 71 L 190 20 Q 150 17 112 22 L 86 68 Z")
    val pillars = parse("M 328 73 L 326 150 M 192 71 L 190 150")
    val handle = parse("M 204 86 L 224 86")
    val mirror = parse("M 318 78 L 334 76 L 334 85 L 322 86 Z")
    val beltline = parse("M 48 74 L 338 73")
    val sill = parse("M 134 150 L 306 150")
    val headlight = parse("M 388 94 L 424 98 Q 429 104 427 109 L 392 106 Z")
    val grille = parse("M 396 120 L 430 120 L 430 140 L 402 140 Z")
    val slats = parse("M 406 125 H 428 M 406 130 H 428 M 406 135 H 428")
    val taillight = parse("M 36 80 L 50 76 L 50 96 L 35 98 Z")
    val lip = parse("M 392 152 L 432 157 Q 441 158 439 162 L 392 160 Z")
    val spoiler = parse("M 118 15 Q 104 14 92 17 Q 86 19 88 23 L 93 25 L 114 22 Z")
    val diffuser = parse("M 42 154 L 80 154 L 80 160 L 34 161 Q 31 160 34 156 Z")
    val fins = parse("M 48 154 L 49 160 M 58 154 L 58 160 M 68 154 L 68 160")
}

private fun DrawScope.radialEllipse(cx: Float, cy: Float, rx: Float, ry: Float, colors: List<Color>) {
    withTransform({
        translate(cx, cy)
        scale(1f, ry / rx, Offset.Zero)
    }) {
        drawCircle(
            brush = Brush.radialGradient(colors = colors, center = Offset.Zero, radius = rx),
            radius = rx,
            center = Offset.Zero,
        )
    }
}

private fun DrawScope.wheel(cx: Float, cy: Float, pal: Pal) {
    val round = Stroke(1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawCircle(Color(0xFF0C0E14), radius = 31f, center = Offset(cx, cy))
    drawCircle(pal.ink.copy(alpha = 0.5f), radius = 31f, center = Offset(cx, cy), style = round)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFEEF1F7), Color(0xFF7D8598)),
            center = Offset(cx - 5f, cy - 7f),
            radius = 26f,
        ),
        radius = 22f,
        center = Offset(cx, cy),
    )
    drawCircle(pal.ink.copy(alpha = 0.45f), radius = 22f, center = Offset(cx, cy), style = Stroke(1.6f))
    val spokeEnds = listOf(
        Offset(cx, cy - 20f), Offset(cx + 19f, cy - 6f), Offset(cx + 12f, cy + 16f),
        Offset(cx - 12f, cy + 16f), Offset(cx - 19f, cy - 6f),
    )
    spokeEnds.forEach {
        drawLine(Color(0xFF4B5266), Offset(cx, cy), it, strokeWidth = 3f, cap = StrokeCap.Round)
    }
    val thinEnds = listOf(
        Offset(cx + 10f, cy - 17f), Offset(cx + 20f, cy), Offset(cx + 10f, cy + 17f),
        Offset(cx - 10f, cy + 17f), Offset(cx - 20f, cy), Offset(cx - 10f, cy - 17f),
    )
    thinEnds.forEach {
        drawLine(Color(0xFF4B5266).copy(alpha = 0.9f), Offset(cx, cy), it, strokeWidth = 1.6f, cap = StrokeCap.Round)
    }
    drawCircle(Color(0xFF2A3043), radius = 5f, center = Offset(cx, cy))
    drawCircle(Color(0xFFE9ECF5).copy(alpha = 0.6f), radius = 5f, center = Offset(cx, cy), style = Stroke(1f))
}

@Composable
fun CarView(
    pal: Pal,
    glowOn: Boolean,
    glowColor: Color,
    glowLevel: Int,
    modifier: Modifier = Modifier,
    showCar: Boolean = true,
) {
    val p = remember { CarPaths() }
    val b = if (glowOn) glowLevel / 100f else 0f

    Canvas(modifier) {
        val k = size.width / 460f
        scale(k, k, Offset.Zero) {
            val thin = Stroke(1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val dark = Color(0xFF12151F)

            // Ombre au sol, puis éclairage sous la voiture (derrière la carrosserie).
            radialEllipse(230f, 174f, 205f, 13f, listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))
            radialEllipse(
                230f, 173f, 228f, 24f,
                listOf(glowColor.copy(alpha = 0.75f * b), glowColor.copy(alpha = 0.3f * b), Color.Transparent),
            )
            radialEllipse(
                230f, 172f, 196f, 9f,
                listOf(glowColor.copy(alpha = 0.95f * b), glowColor.copy(alpha = 0.35f * b), Color.Transparent),
            )
            drawOval(
                color = (if (glowOn) glowColor else pal.ink).copy(alpha = if (glowOn) 0.35f + 0.4f * b else 0.2f),
                topLeft = Offset(230f - 212f, 174f - 15f),
                size = Size(424f, 30f),
                style = Stroke(1.2f),
            )

            if (!showCar) return@scale

            // Carrosserie
            drawPath(
                p.body,
                brush = Brush.verticalGradient(listOf(pal.bodyA, pal.bodyB, pal.bodyC), startY = 13f, endY = 155f),
            )
            drawPath(p.body, pal.ink.copy(alpha = 0.85f), style = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Vitres
            val glass = Brush.linearGradient(
                colors = listOf(pal.glassA.copy(alpha = 0.6f), pal.glassB.copy(alpha = 0.92f)),
                start = Offset(86f, 19f),
                end = Offset(330f, 71f),
            )
            drawPath(p.glassFront, brush = glass)
            drawPath(p.glassFront, pal.ink.copy(alpha = 0.7f), style = thin)
            drawPath(p.glassRear, brush = glass)
            drawPath(p.glassRear, pal.ink.copy(alpha = 0.7f), style = thin)

            // Détails
            drawPath(p.pillars, pal.ink.copy(alpha = 0.35f), style = thin)
            drawPath(p.handle, pal.ink.copy(alpha = 0.8f), style = Stroke(2.4f, cap = StrokeCap.Round))
            drawPath(p.mirror, Color(0xFF2A3043))
            drawPath(p.mirror, pal.ink.copy(alpha = 0.8f), style = thin)
            drawPath(p.beltline, pal.ink.copy(alpha = 0.22f), style = thin)
            drawPath(p.sill, pal.ink.copy(alpha = 0.3f), style = thin)
            drawPath(p.headlight, Color(0xFFF4F1E0).copy(alpha = 0.9f))
            drawPath(p.headlight, pal.ink.copy(alpha = 0.7f), style = Stroke(1f))
            drawPath(p.grille, dark)
            drawPath(p.grille, pal.ink.copy(alpha = 0.45f), style = Stroke(1f))
            drawPath(p.slats, Color(0xFFE9ECF5).copy(alpha = 0.25f), style = Stroke(1f))
            drawPath(p.taillight, Color(0xFFE8353F).copy(alpha = 0.9f))
            drawPath(p.taillight, pal.ink.copy(alpha = 0.6f), style = Stroke(1f))
            drawRect(Color(0xFFC9CFDD), topLeft = Offset(29f, 141f), size = Size(8f, 6f))

            // Lame avant, béquet, diffuseur
            listOf(p.lip, p.spoiler, p.diffuser).forEach {
                drawPath(it, dark)
                drawPath(it, pal.ink.copy(alpha = 0.55f), style = Stroke(1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            drawPath(p.fins, Color(0xFFE9ECF5).copy(alpha = 0.35f), style = Stroke(1f))

            // Roues
            wheel(95f, 141f, pal)
            wheel(345f, 141f, pal)
        }
    }
}
