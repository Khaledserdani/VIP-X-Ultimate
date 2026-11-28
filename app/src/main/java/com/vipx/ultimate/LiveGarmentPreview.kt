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
import androidx.compose.ui.unit.dp

/** Live garment mesh preview; opaque lining with a subtle sheer-fabric texture. */
@Composable
internal fun LiveGarmentPreview(vertices: FloatArray?, colorHex: String, style: SheerGarmentStyle) {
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
            moveTo(p(0).x, p(0).y); lineTo(p(1).x, p(1).y)
            lineTo(p(7).x, p(7).y); lineTo(p(9).x, p(9).y)
            lineTo(p(8).x, p(8).y); lineTo(p(6).x, p(6).y); close()
        }
        drawPath(torso, base)
        drawPath(torso, outline, style = Stroke(width = 2.dp.toPx()))
        fun sleeve(a: Int, b: Int, c: Int) {
            val sh = p(a); val el = p(b); val wr = p(c)
            val dx = wr.x - sh.x; val dy = wr.y - sh.y
            val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val nx = -dy / len * 8.dp.toPx(); val ny = dx / len * 8.dp.toPx()
            val shape = Path().apply {
                moveTo(sh.x + nx, sh.y + ny); lineTo(el.x + nx, el.y + ny)
                lineTo(wr.x + nx * .55f, wr.y + ny * .55f)
                lineTo(wr.x - nx * .55f, wr.y - ny * .55f)
                lineTo(el.x - nx, el.y - ny); lineTo(sh.x - nx, sh.y - ny); close()
            }
            drawPath(shape, base)
            drawPath(shape, outline, style = Stroke(width = 1.5.dp.toPx()))
        }
        sleeve(0, 2, 4); sleeve(1, 3, 5)
        val alpha = when (style) {
            SheerGarmentStyle.LACE_OVERLAY -> .34f
            SheerGarmentStyle.MESH_PANEL -> .22f
            SheerGarmentStyle.TULLE_LAYERED -> .26f
            SheerGarmentStyle.CHIFFON_OVERLAY -> .16f
            SheerGarmentStyle.ORGANZA_LAYER -> .20f
        }
        for (step in 1..4) {
            val t = step / 5f
            val left = Offset(p(0).x + (p(8).x - p(0).x) * t, p(0).y + (p(8).y - p(0).y) * t)
            val right = Offset(p(1).x + (p(9).x - p(1).x) * t, p(1).y + (p(9).y - p(1).y) * t)
            drawLine(Color.White.copy(alpha = alpha), left, right, strokeWidth = 1.dp.toPx())
        }
    }
}
