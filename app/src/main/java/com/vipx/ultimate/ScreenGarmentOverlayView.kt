package com.vipx.ultimate

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Transparent, non-touchable garment-only overlay drawn above the user's current app. */
internal class ScreenGarmentOverlayView(context: Context) : View(context) {
    private var points: FloatArray? = null
    private var contourPoints: FloatArray? = null
    private var legContourPoints: List<FloatArray> = emptyList()
    private var garmentColor = Color.WHITE
    private var garmentStyle = SheerGarmentStyle.OPAQUE_SWIMWEAR

    fun clear() {
        points = null
        contourPoints = null
        legContourPoints = emptyList()
        postInvalidateOnAnimation()
    }

    fun update(
        vertices: FloatArray,
        colorHex: String,
        style: SheerGarmentStyle,
        contour: FloatArray? = null,
        legs: List<FloatArray> = emptyList()
    ) {
        points = vertices.copyOf()
        contourPoints = contour?.takeIf { it.size >= 24 }?.copyOf()
        legContourPoints = legs.filter { it.size >= 12 && it.size % 2 == 0 }.map { it.copyOf() }
        garmentColor = runCatching { Color.parseColor(colorHex) }.getOrDefault(Color.WHITE)
        garmentStyle = style
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val v = points ?: return
        if (v.size < 22 || width == 0 || height == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        fun x(i: Int) = v[i * 2].coerceIn(0f, 1f) * w
        fun y(i: Int) = v[i * 2 + 1].coerceIn(0f, 1f) * h
        fun fabric(alpha: Int, stroke: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(garmentColor), Color.green(garmentColor), Color.blue(garmentColor))
            style = if (stroke) Paint.Style.STROKE else Paint.Style.FILL
            strokeWidth = (w / 420f).coerceAtLeast(1.3f)
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val denseContour = contourPoints
        val torso = Path().apply {
            if (denseContour != null && denseContour.size >= 24) {
                moveTo(denseContour[0].coerceIn(0f, 1f) * w, denseContour[1].coerceIn(0f, 1f) * h)
                for (i in 2 until denseContour.size step 2) {
                    lineTo(denseContour[i].coerceIn(0f, 1f) * w, denseContour[i + 1].coerceIn(0f, 1f) * h)
                }
                close()
            } else {
                moveTo(x(0), y(0)); lineTo(x(1), y(1)); lineTo(x(7), y(7))
                lineTo(x(9), y(9)); lineTo(x(8), y(8)); lineTo(x(6), y(6)); close()
            }
        }
        val bodyFill = fabric(if (garmentStyle == SheerGarmentStyle.OPAQUE_SWIMWEAR) 250 else 226)
        val seam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = (w / 460f).coerceAtLeast(1.2f)
        }
        canvas.drawPath(torso, bodyFill)
        canvas.drawPath(torso, seam)
        // Subtle curved chest shaping seam follows the torso's lean and
        // stays attached to the shoulder/hip-derived garment anchors.
        if (v.size >= 34) {
            val shapingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(92, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = (w / 650f).coerceAtLeast(1f)
            }
            fun bodySection(left: Int, right: Int, curve: Float) {
                val dx = x(right) - x(left)
                val dy = y(right) - y(left)
                val length = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
                val bulge = minOf(w, h) * curve
                val controlX = (x(left) + x(right)) * 0.5f - dy / length * bulge
                val controlY = (y(left) + y(right)) * 0.5f + dx / length * bulge
                val section = Path().apply {
                    moveTo(x(left), y(left))
                    quadTo(controlX, controlY, x(right), y(right))
                }
                canvas.drawPath(section, shapingPaint)
            }
            // Distinct shaping guides follow chest, abdomen and seat/hip
            // anchors independently; none is fixed to horizontal screen axes.
            bodySection(11, 12, 0.012f)
            bodySection(13, 14, 0.006f)
            bodySection(15, 16, -0.004f)
        }
        fun sleeve(a: Int, b: Int, c: Int) {
            val sx=x(a); val sy=y(a); val ex=x(b); val ey=y(b); val wx=x(c); val wy=y(c)
            val shoulderSpan = kotlin.math.hypot((x(1)-x(0)).toDouble(), (y(1)-y(0)).toDouble()).toFloat()
            val upperHalf = (shoulderSpan * .105f).coerceIn(w * .0035f, w * .018f)
            val lowerHalf = (shoulderSpan * .075f).coerceIn(w * .0028f, w * .014f)
            fun normal(ax: Float, ay: Float, bx: Float, by: Float, half: Float): Pair<Float,Float> {
                val dx=bx-ax; val dy=by-ay
                val length=kotlin.math.hypot(dx.toDouble(),dy.toDouble()).toFloat().coerceAtLeast(1f)
                return Pair(-dy/length*half, dx/length*half)
            }
            val upper = normal(sx,sy,ex,ey,upperHalf)
            val lower = normal(ex,ey,wx,wy,lowerHalf)
            val arm=Path().apply {
                moveTo(sx+upper.first,sy+upper.second)
                lineTo(ex+upper.first,ey+upper.second)
                lineTo(wx+lower.first,wy+lower.second)
                lineTo(wx-lower.first,wy-lower.second)
                lineTo(ex-upper.first,ey-upper.second)
                lineTo(sx-upper.first,sy-upper.second)
                close()
            }
            canvas.drawPath(arm,bodyFill); canvas.drawPath(arm,seam)
        }
        sleeve(0,2,4); sleeve(1,3,5)
        val legPaths = legContourPoints.map { coords ->
            Path().apply {
                moveTo(coords[0].coerceIn(0f,1f)*w, coords[1].coerceIn(0f,1f)*h)
                for (i in 2 until coords.size step 2) {
                    lineTo(coords[i].coerceIn(0f,1f)*w, coords[i+1].coerceIn(0f,1f)*h)
                }
                close()
            }
        }
        legPaths.forEach { path ->
            canvas.drawPath(path, bodyFill)
            canvas.drawPath(path, seam)
        }
        val texture = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(if (garmentStyle == SheerGarmentStyle.LACE_OVERLAY) 135 else 78, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = (w / 950f).coerceAtLeast(.8f)
        }
        val save = canvas.save()
        canvas.clipPath(torso)
        when (garmentStyle) {
            SheerGarmentStyle.LACE_OVERLAY -> {
                for (row in 0..13) for (col in 0..11) {
                    val px=x(0)+(x(1)-x(0))*col/12f
                    val py=y(0)+(y(8)-y(0))*row/14f
                    canvas.drawCircle(px,py,(w/520f).coerceAtLeast(1f),texture)
                    if (col < 11 && row < 13) {
                        canvas.drawLine(px,py,px+(x(1)-x(0))/12f,py+(y(8)-y(0))/14f,texture)
                        canvas.drawLine(px+(x(1)-x(0))/12f,py,px,py+(y(8)-y(0))/14f,texture)
                    }
                }
            }
            SheerGarmentStyle.MESH_PANEL, SheerGarmentStyle.TULLE_LAYERED -> {
                val step=(w/24f).coerceAtLeast(3f)
                var offset=-w
                while(offset<w*2f) {
                    canvas.drawLine(x(0)+offset,y(0),x(0)+offset+w,y(8),texture)
                    canvas.drawLine(x(0)+offset+w,y(0),x(0)+offset,y(8),texture)
                    offset+=step
                }
            }
            else -> {
                for (fold in 1..7) {
                    val t=fold/8f
                    val path=Path().apply {
                        moveTo(x(0)+(x(1)-x(0))*t,y(0))
                        cubicTo(x(0)+w*.12f,y(0)+h*.12f,x(1)-w*.10f,y(7),x(8)+(x(9)-x(8))*t,y(8))
                    }
                    canvas.drawPath(path,texture)
                }
            }
        }
        canvas.restoreToCount(save)
        // Fabric detail is clipped independently to each leg panel.
        legPaths.forEach { path ->
            val legSave = canvas.save()
            canvas.clipPath(path)
            val bounds = android.graphics.RectF()
            path.computeBounds(bounds, true)
            val step = (w / 34f).coerceAtLeast(2.5f)
            val legHeight = bounds.height()
            var xPos = bounds.left - legHeight
            while (xPos < bounds.right + legHeight) {
                canvas.drawLine(xPos, bounds.bottom, xPos + legHeight, bounds.top, texture)
                xPos += step
            }
            canvas.restoreToCount(legSave)
        }
    }
}