package com.vipx.ultimate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color as AndroidColor

/**
 * Conservative virtual-garment renderer.
 * The base garment remains opaque; only decorative fabric details use alpha.
 * This never removes or makes the wearer's existing clothing transparent.
 */
internal object GarmentOverlayRenderer {
    fun render(
        source: Bitmap,
        mesh: GarmentOverlayMesh,
        colorHex: String,
        style: SheerGarmentStyle
    ): Bitmap {
        require(mesh.valid && mesh.vertices.size >= 11) { "قالب الملابس غير صالح" }
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val sx = output.width.toFloat()
        val sy = output.height.toFloat()
        fun point(index: Int) = mesh.vertices[index].let {
            android.graphics.PointF(it.x * sx, it.y * sy)
        }
        val garmentColor = AndroidColor.parseColor(colorHex)
        val liningPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = garmentColor
            alpha = 238
            style = Paint.Style.FILL
        }
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            alpha = 190
            strokeWidth = (sx * 0.004f).coerceAtLeast(2f)
            style = Paint.Style.STROKE
        }
        val torso = Path().apply {
            moveTo(point(0).x, point(0).y)
            lineTo(point(1).x, point(1).y)
            lineTo(point(7).x, point(7).y)
            lineTo(point(9).x, point(9).y)
            lineTo(point(8).x, point(8).y)
            lineTo(point(6).x, point(6).y)
            close()
        }
        canvas.drawPath(torso, liningPaint)
        canvas.drawPath(torso, outlinePaint)

        // Sleeves follow shoulder-elbow-wrist anchors; kept as opaque lined fabric.
        fun sleeve(a: Int, b: Int, c: Int, side: Int) {
            val shoulder = point(a)
            val elbow = point(b)
            val wrist = point(c)
            val width = (sx * 0.025f).coerceAtLeast(7f)
            val dx = wrist.x - shoulder.x
            val dy = wrist.y - shoulder.y
            val length = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
            val nx = -dy / length * width
            val ny = dx / length * width
            val path = Path().apply {
                moveTo(shoulder.x + nx, shoulder.y + ny)
                lineTo(elbow.x + nx * 0.8f, elbow.y + ny * 0.8f)
                lineTo(wrist.x + nx * 0.55f, wrist.y + ny * 0.55f)
                lineTo(wrist.x - nx * 0.55f, wrist.y - ny * 0.55f)
                lineTo(elbow.x - nx * 0.8f, elbow.y - ny * 0.8f)
                lineTo(shoulder.x - nx, shoulder.y - ny)
                close()
            }
            canvas.drawPath(path, liningPaint)
            canvas.drawPath(path, outlinePaint)
        }
        sleeve(0, 2, 4, 0)
        sleeve(1, 3, 5, 1)

        // Sheer-look texture is decorative only; opaque lining stays underneath.
        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            alpha = when (style) {
                SheerGarmentStyle.LACE_OVERLAY -> 78
                SheerGarmentStyle.MESH_PANEL -> 48
                SheerGarmentStyle.TULLE_LAYERED -> 54
                SheerGarmentStyle.CHIFFON_OVERLAY -> 35
                SheerGarmentStyle.ORGANZA_LAYER -> 42
            }
            strokeWidth = (sx * 0.002f).coerceAtLeast(1f)
            style = Paint.Style.STROKE
        }
        val left = point(0)
        val right = point(1)
        val waistLeft = point(6)
        val waistRight = point(7)
        val hipLeft = point(8)
        val hipRight = point(9)
        when (style) {
            SheerGarmentStyle.LACE_OVERLAY, SheerGarmentStyle.MESH_PANEL,
            SheerGarmentStyle.TULLE_LAYERED -> {
                for (fraction in 1..5) {
                    val t = fraction / 6f
                    val lx = left.x + (hipLeft.x - left.x) * t
                    val ly = left.y + (hipLeft.y - left.y) * t
                    val rx = right.x + (hipRight.x - right.x) * t
                    val ry = right.y + (hipRight.y - right.y) * t
                    canvas.drawLine(lx, ly, rx, ry, detailPaint)
                }
            }
            else -> canvas.drawLine(
                (left.x + right.x) / 2f, left.y,
                (hipLeft.x + hipRight.x) / 2f, (hipLeft.y + hipRight.y) / 2f,
                detailPaint
            )
        }
        return output
    }
}
