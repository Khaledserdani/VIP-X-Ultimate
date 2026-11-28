package com.vipx.ultimate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp

/** Live garment mesh preview; opaque lining with a subtle sheer-fabric texture. */
@Composable
internal fun LiveGarmentPreview(
    vertices: FloatArray?,
    colorHex: String,
    style: SheerGarmentStyle,
    contour: FloatArray? = null,
    legContours: List<FloatArray> = emptyList()
) {
    Canvas(Modifier.fillMaxWidth().height(220.dp)) {
        if (vertices == null || vertices.size < 22) return@Canvas
        fun p(i: Int): Offset = Offset(
            vertices[i * 2].coerceIn(0f, 1f) * size.width,
            vertices[i * 2 + 1].coerceIn(0f, 1f) * size.height
        )
        val base = runCatching { Color(android.graphics.Color.parseColor(colorHex)) }
            .getOrDefault(Color(0xFFE8D8C0)).copy(alpha = 0.94f)
        val outline = Color.White.copy(alpha = 0.86f)
        val torso = Path().apply {
            if (contour != null && contour.size >= 24 && contour.size % 2 == 0) {
                moveTo(contour[0].coerceIn(0f, 1f) * size.width, contour[1].coerceIn(0f, 1f) * size.height)
                for (i in 2 until contour.size step 2) {
                    lineTo(contour[i].coerceIn(0f, 1f) * size.width, contour[i + 1].coerceIn(0f, 1f) * size.height)
                }
                close()
            } else {
                moveTo(p(0).x, p(0).y); lineTo(p(1).x, p(1).y)
                lineTo(p(7).x, p(7).y); lineTo(p(9).x, p(9).y)
                lineTo(p(8).x, p(8).y); lineTo(p(6).x, p(6).y); close()
            }
        }
        drawPath(torso, base)
        drawPath(torso, outline, style = Stroke(width = 2.dp.toPx()))
        if (vertices.size >= 34) {
            fun bodySection(left: Int, right: Int, curve: Float) {
                val a = p(left)
                val b = p(right)
                val dx = b.x - a.x
                val dy = b.y - a.y
                val length = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                val bulge = minOf(size.width, size.height) * curve
                val control = Offset(
                    (a.x + b.x) * .5f - dy / length * bulge,
                    (a.y + b.y) * .5f + dx / length * bulge
                )
                val section = Path().apply {
                    moveTo(a.x, a.y)
                    quadraticTo(control.x, control.y, b.x, b.y)
                }
                drawPath(section, Color.White.copy(alpha = .38f), style = Stroke(width = 1.dp.toPx()))
            }
            bodySection(11, 12, .012f) // chest
            bodySection(13, 14, .006f) // abdomen
            bodySection(15, 16, -.004f) // seat / hips
        }
        fun sleeve(a: Int, b: Int, c: Int) {
            val sh = p(a); val el = p(b); val wr = p(c)
            val shoulderSpan = kotlin.math.sqrt(
                (p(1).x-p(0).x)*(p(1).x-p(0).x) + (p(1).y-p(0).y)*(p(1).y-p(0).y)
            )
            val upperHalf = (shoulderSpan * .105f).coerceIn(3.dp.toPx(), 14.dp.toPx())
            val lowerHalf = (shoulderSpan * .075f).coerceIn(2.dp.toPx(), 11.dp.toPx())
            fun normal(ax: Float, ay: Float, bx: Float, by: Float, half: Float): Offset {
                val dx=bx-ax; val dy=by-ay
                val len=kotlin.math.sqrt(dx*dx+dy*dy).coerceAtLeast(1f)
                return Offset(-dy/len*half, dx/len*half)
            }
            val upper=normal(sh.x,sh.y,el.x,el.y,upperHalf)
            val lower=normal(el.x,el.y,wr.x,wr.y,lowerHalf)
            val shape = Path().apply {
                moveTo(sh.x+upper.x,sh.y+upper.y)
                lineTo(el.x+upper.x,el.y+upper.y)
                lineTo(wr.x+lower.x,wr.y+lower.y)
                lineTo(wr.x-lower.x,wr.y-lower.y)
                lineTo(el.x-upper.x,el.y-upper.y)
                lineTo(sh.x-upper.x,sh.y-upper.y)
                close()
            }
            drawPath(shape, base)
            drawPath(shape, outline, style = Stroke(width = 1.5.dp.toPx()))
        }
        sleeve(0, 2, 4); sleeve(1, 3, 5)
        val legPaths = legContours.filter { it.size >= 12 && it.size % 2 == 0 }.map { coords ->
            Path().apply {
                moveTo(coords[0].coerceIn(0f,1f)*size.width, coords[1].coerceIn(0f,1f)*size.height)
                for (i in 2 until coords.size step 2) {
                    lineTo(coords[i].coerceIn(0f,1f)*size.width, coords[i+1].coerceIn(0f,1f)*size.height)
                }
                close()
            }
        }
        legPaths.forEach { path ->
            drawPath(path, base)
            drawPath(path, outline, style = Stroke(width = 1.5.dp.toPx()))
        }
        val alpha = when (style) {
            SheerGarmentStyle.LACE_OVERLAY -> .34f
            SheerGarmentStyle.MESH_PANEL -> .22f
            SheerGarmentStyle.TULLE_LAYERED -> .26f
            SheerGarmentStyle.CHIFFON_OVERLAY -> .16f
            SheerGarmentStyle.ORGANZA_LAYER -> .20f
            SheerGarmentStyle.OPAQUE_SWIMWEAR -> 0f
        }
        clipPath(torso) {
            when (style) {
                SheerGarmentStyle.CHIFFON_OVERLAY, SheerGarmentStyle.ORGANZA_LAYER -> {
                    for (fold in 1..8) {
                        val t = fold / 9f
                        val path = Path().apply {
                            moveTo(p(0).x + (p(1).x - p(0).x) * t, p(0).y)
                            cubicTo(
                                p(0).x + size.width * .10f, p(0).y + size.height * .24f,
                                p(1).x - size.width * .10f, p(7).y - size.height * .06f,
                                p(8).x + (p(9).x - p(8).x) * t, p(8).y
                            )
                        }
                        drawPath(path, Color.Black.copy(alpha = .10f), style = Stroke(width = 2.dp.toPx()))
                        drawPath(path, Color.White.copy(alpha = alpha), style = Stroke(width = 1.dp.toPx()))
                    }
                }
                SheerGarmentStyle.LACE_OVERLAY -> {
                    for (row in 0..10) {
                        val t = row / 11f
                        val y = p(0).y + (p(8).y - p(0).y) * t
                        for (col in 0..12) {
                            val x = p(0).x + (p(1).x - p(0).x) * (col / 13f)
                            drawCircle(Color.White.copy(alpha = alpha), radius = 1.4.dp.toPx(), center = Offset(x, y))
                        }
                    }
                    for (row in 0..8) {
                        val t = row / 9f
                        val y = p(0).y + (p(8).y - p(0).y) * t
                        drawLine(Color.White.copy(alpha = alpha * .8f), Offset(p(0).x, y), Offset(p(1).x, y), 1.dp.toPx())
                    }
                }
                SheerGarmentStyle.TULLE_LAYERED, SheerGarmentStyle.MESH_PANEL -> {
                    val step = 9.dp.toPx()
                    var offset = -size.width
                    while (offset < size.width * 2f) {
                        drawLine(Color.White.copy(alpha = alpha), Offset(p(0).x + offset, p(0).y), Offset(p(0).x + offset + size.width, p(8).y), 1.dp.toPx())
                        drawLine(Color.Black.copy(alpha = .08f), Offset(p(0).x + offset + size.width, p(0).y), Offset(p(0).x + offset, p(8).y), 1.dp.toPx())
                        offset += step
                    }
                }
                SheerGarmentStyle.OPAQUE_SWIMWEAR -> Unit
            }
        }
        // A restrained diagonal weave keeps fabric detail visible on trousers
        // and leg panels as well as on the torso.
        legPaths.forEach { path ->
            clipPath(path) {
                val step = 8.dp.toPx()
                var x = -size.height
                while (x < size.width * 2f) {
                    drawLine(Color.White.copy(alpha = alpha * .65f),
                        Offset(x, size.height), Offset(x + size.height, 0f), 1.dp.toPx())
                    x += step
                }
            }
        }
    }
}
