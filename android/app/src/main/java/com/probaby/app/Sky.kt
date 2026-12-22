package com.probaby.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/* Bedtime sky. Home: dusk with clouds, a sleepy bear and a bunny. Other pages: quiet night with stars only. */
class Sky(c: Context, private val home: Boolean) : Drawable() {
    companion object { const val TOP = 0xFF1D2552.toInt(); const val CLOUD = 0xFFFFF1E6.toInt(); const val INK = 0xFF4A3F6B.toInt() }
    private val d = c.resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val sky = Paint()
    override fun onBoundsChange(b: android.graphics.Rect) {
        sky.shader = LinearGradient(0f, 0f, 0f, b.height().toFloat(),
            if (home) intArrayOf(TOP, 0xFF3F3F80.toInt(), 0xFF8A6FA8.toInt(), 0xFFF0AFA6.toInt()) else intArrayOf(0xFF131A2B.toInt(), 0xFF1B2242.toInt(), 0xFF2C2C5A.toInt()),
            if (home) floatArrayOf(0f, .42f, .74f, 1f) else null, Shader.TileMode.CLAMP)
    }
    private fun dot(g: Canvas, x: Float, y: Float, r: Float, col: Int) { p.style = Paint.Style.FILL; p.color = col; g.drawCircle(x, y, r, p) }
    private fun star(g: Canvas, x: Float, y: Float, r: Float, col: Int) { val k = r * .28f; p.style = Paint.Style.FILL; p.color = col
        g.drawPath(Path().apply { moveTo(x, y - r); quadTo(x + k * .4f, y - k * .4f, x + r, y); quadTo(x + k * .4f, y + k * .4f, x, y + r); quadTo(x - k * .4f, y + k * .4f, x - r, y); quadTo(x - k * .4f, y - k * .4f, x, y - r); close() }, p) }
    private fun line(g: Canvas, path: Path, w: Float, col: Int) { p.style = Paint.Style.STROKE; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND; p.color = col; g.drawPath(path, p) }
    /* closed eyes, nose, smile, pink cheeks */
    private fun face(g: Canvas, x: Float, y: Float, u: Float) {
        for (s in intArrayOf(-1, 1)) { line(g, Path().apply { moveTo(x + s * 11 * u - 4 * u, y - 2 * u); quadTo(x + s * 11 * u, y + 2 * u, x + s * 11 * u + 4 * u, y - 2 * u) }, 1.9f * u, INK); dot(g, x + s * 17 * u, y + 7 * u, 4 * u, 0xFFFFA9A3.toInt()) }
        dot(g, x, y + 5 * u, 2.6f * u, INK); line(g, Path().apply { moveTo(x - 4 * u, y + 10 * u); quadTo(x, y + 14 * u, x + 4 * u, y + 10 * u) }, 1.7f * u, INK)
    }
    override fun draw(g: Canvas) {
        val w = bounds.width().toFloat(); val h = bounds.height().toFloat(); g.drawRect(bounds, sky)
        val at = floatArrayOf(.08f, .10f, .22f, .05f, .40f, .13f, .62f, .06f, .90f, .16f, .14f, .24f, .84f, .29f, .06f, .38f, .94f, .41f, .72f, .20f, .30f, .19f, .52f, .03f)
        for (i in 0 until at.size / 2) { val x = at[i * 2] * w; val y = at[i * 2 + 1] * h; if (i % 3 == 0) star(g, x, y, 6.5f * d, if (home) 0xFFFFE3B8.toInt() else 0x88FFE3B8.toInt()) else dot(g, x, y, (1.3f + i % 2 * .6f) * d, if (home) 0xCCFFFFFF.toInt() else 0x66FFFFFF) }
        if (!home) return
        val top = h - 128 * d; val u = d * 1.25f
        // little clouds up in the sky
        for (q in listOf(floatArrayOf(.02f, .19f, 1f), floatArrayOf(.80f, .235f, .8f))) { val x = q[0] * w; val y = q[1] * h; val s = q[2] * d; val col = 0x33FFFFFF
            p.style = Paint.Style.FILL; p.color = col; g.drawPath(Path().apply { addCircle(x + 22 * s, y, 15 * s, Path.Direction.CW); op(Path().apply { addCircle(x + 44 * s, y - 8 * s, 20 * s, Path.Direction.CW) }, Path.Op.UNION); op(Path().apply { addCircle(x + 66 * s, y + 1 * s, 14 * s, Path.Direction.CW) }, Path.Op.UNION); op(Path().apply { addRoundRect(RectF(x + 8 * s, y, x + 80 * s, y + 15 * s), 8 * s, 8 * s, Path.Direction.CW) }, Path.Op.UNION) }, p) }
        // clouds behind
        for (i in 0..6) dot(g, w * i / 6f, top + 14 * d + (i % 2) * 10 * d, 44 * d, 0xFFF9D3CB.toInt())
        // bear
        val bx = w * .27f; val by = top - 22 * d
        for (s in intArrayOf(-1, 1)) { dot(g, bx + s * 21 * u, by - 20 * u, 10 * u, 0xFFC98F66.toInt()); dot(g, bx + s * 21 * u, by - 20 * u, 5.5f * u, 0xFFF2C6A5.toInt()) }
        dot(g, bx, by, 30 * u, 0xFFC98F66.toInt()); p.color = 0xFFF2D3B6.toInt(); g.drawOval(RectF(bx - 13 * u, by - 1 * u, bx + 13 * u, by + 19 * u), p); face(g, bx, by, u)
        // bunny
        val rx = w * .73f; val ry = top - 18 * d
        for (s in intArrayOf(-1, 1)) { g.save(); g.rotate(s * 10f, rx + s * 11 * u, ry - 20 * u); p.style = Paint.Style.FILL; p.color = 0xFFFFF7F0.toInt(); g.drawOval(RectF(rx + s * 11 * u - 8 * u, ry - 62 * u, rx + s * 11 * u + 8 * u, ry - 12 * u), p); p.color = 0xFFFFC2BC.toInt(); g.drawOval(RectF(rx + s * 11 * u - 4 * u, ry - 55 * u, rx + s * 11 * u + 4 * u, ry - 20 * u), p); g.restore() }
        dot(g, rx, ry, 27 * u, 0xFFFFF7F0.toInt()); face(g, rx, ry, u)
        // clouds in front
        for (i in 0..5) dot(g, w * (i + .5f) / 6f - 4 * d, top + 42 * d - (i % 2) * 8 * d, 40 * d, CLOUD)
        p.color = CLOUD; g.drawRect(0f, top + 46 * d, w, h, p)
    }
    override fun setAlpha(a: Int) {} ; override fun setColorFilter(f: ColorFilter?) {} ; @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
}
