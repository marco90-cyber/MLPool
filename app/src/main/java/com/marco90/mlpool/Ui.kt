package com.marco90.mlpool

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import kotlin.concurrent.thread
import kotlin.math.*

fun View.dp(v: Number) = (v.toFloat() * resources.displayMetrics.density).roundToInt()
fun Context.dp(v: Number) = (v.toFloat() * resources.displayMetrics.density).roundToInt()

object Ui {
    fun text(ctx: Context, s: String, size: Float, color: Int = Col.INK, face: Typeface = Fonts.bold) = TextView(ctx).apply {
        text = s; textSize = size; setTextColor(color); typeface = face; includeFontPadding = false
        setLineSpacing(0f, 1.08f)
    }

    fun round(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = radius.toFloat() }

    private fun ripple(d: Drawable, light: Boolean = false) = RippleDrawable(ColorStateList.valueOf(if (light) 0x30000000 else 0x30FFFFFF), d, null)

    /** Tasto in rilievo: faccia chiara o scura con il bordo sotto. */
    fun key(ctx: Context, light: Boolean = false, radius: Int = 15): Drawable {
        val r = ctx.dp(radius)
        val face = if (light) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Col.IVORY, Col.IVORY2)).apply { cornerRadius = r.toFloat() } else round(Col.PANEL, r)
        val l = LayerDrawable(arrayOf(round(if (light) 0xFF8F7C68.toInt() else 0xFF0B0708.toInt(), r), face))
        l.setLayerInset(0, 0, ctx.dp(3), 0, 0); l.setLayerInset(1, 0, 0, 0, ctx.dp(3))
        return ripple(l, light)
    }

    /** Casella piatta, con il bordo azzurro se scelta. */
    fun cell(ctx: Context, chosen: Boolean, color: Int = Col.PANEL, radius: Int = 14): Drawable =
        ripple(round(color, ctx.dp(radius)).apply { if (chosen) setStroke(ctx.dp(2.5f), Col.CHALK) })

    fun button(ctx: Context, s: String, light: Boolean = true, size: Float = 20f) = text(ctx, s, size, if (light) Col.WINE else Col.INK).apply {
        gravity = Gravity.CENTER; background = key(ctx, light); isClickable = true; contentDescription = s
        setPadding(dp(8), 0, dp(8), dp(3))
    }

    fun column(ctx: Context, build: LinearLayout.() -> Unit) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; build() }
    fun row(ctx: Context, build: LinearLayout.() -> Unit) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; build() }
}

fun LinearLayout.line(v: View, height: Int = -2, top: Int = 0, weight: Float = 0f) =
    addView(v, LinearLayout.LayoutParams(-1, height, weight).apply { topMargin = top })

fun LinearLayout.side(v: View, width: Int = 0, height: Int = -2, left: Int = 0, weight: Float = if (width == 0) 1f else 0f) =
    addView(v, LinearLayout.LayoutParams(width, height, weight).apply { leftMargin = left })

/** Immagine disegnata una volta sola alla misura giusta. */
open class ArtView(ctx: Context, private val ratio: Float = 0f, private val art: (Canvas, Float, Float) -> Unit) : View(ctx) {
    private var b: Bitmap? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    override fun onMeasure(w: Int, h: Int) {
        if (ratio > 0) { val ww = MeasureSpec.getSize(w); setMeasuredDimension(ww, (ww * ratio).toInt()) } else super.onMeasure(w, h)
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { b = null }
    override fun onDraw(cv: Canvas) {
        if (width == 0 || height == 0) return
        val k = b ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { art(Canvas(it), width.toFloat(), height.toFloat()); b = it }
        cv.drawBitmap(k, 0f, 0f, p)
    }
}

/** Palla ferma, per menu ed elenchi. */
class BallIcon(ctx: Context, n: Int) : ArtView(ctx, 0f, { cv, w, h ->
    val r = min(w, h) / 2 - 1
    val p = BallPainter(r, 0xFF402020.toInt()); val b = p.paint(p.blank(), n, BallPainter.FRONT)
    cv.drawBitmap(b, (w - b.width) / 2, (h - b.height) / 2, null)
})

class CoinsView(ctx: Context, private val store: Store, chip: Boolean) : LinearLayout(ctx) {
    private val label = Ui.text(ctx, "", 19f)
    init {
        gravity = Gravity.CENTER_VERTICAL
        addView(coin(ctx), LayoutParams(dp(19), dp(19)))
        addView(label, LayoutParams(-2, -2).apply { leftMargin = dp(7) })
        if (chip) { background = Ui.round(0xD91A0E10.toInt(), dp(20)); setPadding(dp(12), dp(7), dp(13), dp(7)) }
        refresh()
    }
    fun refresh() { label.text = store.coins.toString(); contentDescription = "${store.coins} monete" }
    companion object {
        fun coin(ctx: Context): View = ArtView(ctx) { cv, w, _ ->
            val r = w / 2; val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(r * .7f, r * .6f, r * 1.5f, intArrayOf(0xFFFFF0BD.toInt(), Col.GOLD, 0xFFA06F1D.toInt()), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            cv.drawCircle(r, r, r - .5f, p)
            cv.drawCircle(r, r, r * .76f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = r * .22f; color = 0x88F7D88A.toInt() })
        }
    }
}

class IconView(ctx: Context, private val kind: Int, label: String) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = dp(2.3f).toFloat(); color = Col.INK }
    init { contentDescription = label; isClickable = true; background = RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), null, Ui.round(-1, dp(24))) }
    override fun onDraw(cv: Canvas) { val u = resources.displayMetrics.density * 1.1f; if (kind == 0) Draw.back(cv, width / 2f, height / 2f, u, p) else Draw.sliders(cv, width / 2f, height / 2f, u, p) }
}

class StarsView(ctx: Context, private val n: Int, private val on: Int = Col.GOLD, private val off: Int = Col.DARK) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { contentDescription = "$n stelle su 3" }
    override fun onDraw(cv: Canvas) {
        val r = min(height / 2f, width / 6.6f)
        for (i in 0..2) { p.color = if (i < n) on else off; cv.drawPath(Draw.star(width / 2f + (i - 1) * r * 2.15f, height / 2f + r * .06f, r * .98f), p) }
    }
}

/** Il quadro del menu: palle grandi sul panno del tavolo scelto. */
class HeroView(ctx: Context, private val look: TableLook, private val sync: Boolean) : View(ctx) {
    private var b: Bitmap? = null
    private var ticket = 0
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private var born = 0L

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        val id = ++ticket
        if (sync) { b = make(w, h); return }
        thread(name = "menu") { val k = make(w, h); post { if (id == ticket) { b = k; born = System.nanoTime(); invalidate() } } }
    }

    override fun onDraw(cv: Canvas) {
        cv.drawColor(look.dark)
        val k = b ?: return
        val a = if (sync) 1f else ((System.nanoTime() - born) / 2.5e8f).coerceIn(0f, 1f)
        p.alpha = (a * 255).toInt(); cv.drawBitmap(k, 0f, 0f, p)
        if (a < 1) postInvalidateOnAnimation()
    }

    private fun make(w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val cv = Canvas(out); val big = max(w, h) * .8f
        cv.drawPaint(Paint().apply { shader = RadialGradient(w * .58f, h * .36f, big, intArrayOf(Col.mix(look.light, Color.WHITE, .08f), look.light, look.dark), floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP) })
        val rnd = kotlin.random.Random(4); val d = resources.displayMetrics.density; val q = Paint()
        repeat(2600) { q.color = if (it % 2 == 0) 0x0F000000 else 0x0CFFFFFF; val x = rnd.nextFloat() * w; val y = rnd.nextFloat() * h; cv.drawRect(x, y, x + (1 + rnd.nextFloat() * 3) * d, y + d, q) }
        val r = min(w * .205f, h * .25f); val step = r * 2.03f; val cx = w * .58f; val cy = h * .42f; val tilt = .3f
        val painter = BallPainter(r, look.light)
        val set = listOf(Triple(8, 0f, 0f), Triple(3, -1f, 0f), Triple(13, 1f, 0f), Triple(1, -.5f, -.866f), Triple(10, .5f, -.866f), Triple(5, .5f, .866f), Triple(2, 1.5f, .866f), Triple(11, 1.5f, -.866f), Triple(7, -2f, 0f), Triple(12, -.5f, -1.732f), Triple(4, .5f, -1.732f))
            .map { (n, a, b) -> Triple(n, cx + (a * cos(tilt) - b * sin(tilt)) * step, cy + (a * sin(tilt) + b * cos(tilt)) * step) }
        for ((_, x, y) in set) cv.drawCircle(x + r * .1f, y + r * .22f, r * 1.3f, Paint().apply { shader = RadialGradient(x + r * .1f, y + r * .22f, r * 1.28f, intArrayOf(0xD0000000.toInt(), 0xD0000000.toInt(), 0), floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP) })
        val bmp = painter.blank()
        for ((n, x, y) in set) {
            val k = Ball(n, 0.0, 0.0)
            if (n == 8) k.spin(.3, .25, -.5, .55) else k.spin(sin(n * 2.1), cos(n * 1.7), sin(n.toDouble()) * .8, .75)
            painter.paint(bmp, n, k.m, -.2f, -.42f)
            cv.drawBitmap(bmp, x - bmp.width / 2f, y - bmp.height / 2f, null)
        }
        fun veil(y0: Float, y1: Float, c0: Int, c1: Int) = cv.drawRect(0f, min(y0, y1), w.toFloat(), max(y0, y1), Paint().apply { shader = LinearGradient(0f, y0, 0f, y1, c0, c1, Shader.TileMode.CLAMP) })
        veil(0f, 46 * d, look.dark, look.dark and 0xFFFFFF)
        val base = Col.mix(look.dark, Col.GROUND, .35f)
        veil(h * .55f, h.toFloat(), base and 0xFFFFFF, base)
        return out
    }
}

/** La bianca ingrandita, per scegliere dove colpirla. */
class SpinPad(ctx: Context, private var sx: Double, private var sy: Double, private val onChange: (Double, Double) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFA08F78.toInt(); strokeWidth = dp(1.5f).toFloat(); pathEffect = DashPathEffect(floatArrayOf(dp(5).toFloat(), dp(4).toFloat()), 0f) }
    init { contentDescription = "Punto in cui colpire la bianca" }
    fun center() { sx = 0.0; sy = 0.0; onChange(0.0, 0.0); invalidate() }
    override fun onMeasure(w: Int, h: Int) { val s = min(MeasureSpec.getSize(w), dp(240)); setMeasuredDimension(s, s) }
    override fun onDraw(cv: Canvas) {
        val r = width / 2f - dp(4)
        val c = width / 2f
        p.shader = RadialGradient(c - r * .28f, c - r * .44f, r * 1.7f, intArrayOf(Color.WHITE, 0xFFF1E8D7.toInt(), 0xFFB5A68F.toInt(), 0xFF85775F.toInt()), floatArrayOf(0f, .5f, .88f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(c, c, r, p); p.shader = null
        cv.drawCircle(c, c, r * .72f, dash)
        p.color = 0xFF1F7FC0.toInt(); cv.drawCircle(c + (sx * r * .72).toFloat(), c - (sy * r * .72).toFloat(), r * .13f, p)
    }
    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
            val r = (width / 2f - dp(4)) * .72
            var x = (e.x - width / 2f) / r; var y = -(e.y - height / 2f) / r
            val l = hypot(x, y); if (l > 1) { x /= l; y /= l }
            sx = x; sy = y; onChange(x, y); invalidate()
        }
        return true
    }
}

/** Pagina che scorre, con la colonna al centro sui tablet. */
fun page(ctx: Context, content: View): ScrollView = ScrollView(ctx).apply {
    isVerticalScrollBarEnabled = false; isFillViewport = true; clipToPadding = false
    val f = FrameLayout(ctx); val w = resources.displayMetrics.widthPixels
    f.addView(content, FrameLayout.LayoutParams(min(w, dp(560)), -2, Gravity.CENTER_HORIZONTAL))
    addView(f, ViewGroup.LayoutParams(-1, -2))
}
