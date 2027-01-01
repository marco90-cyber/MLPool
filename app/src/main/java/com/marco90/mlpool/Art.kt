package com.marco90.mlpool

import android.content.Context
import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

class TableLook(val name: String, val price: Int, val light: Int, val dark: Int, val wood: Int, val woodDark: Int)
class CueLook(val name: String, val price: Int, val shaft: Int, val fore: Int, val ring: Int, val butt: Int)

private fun c(v: Long) = v.toInt()

val TABLES = listOf(
    TableLook("Rubino", 0, c(0xFFD31512), c(0xFF570405), c(0xFF4A2A20), c(0xFF1F1110)),
    TableLook("Classico", 400, c(0xFF219455), c(0xFF08351D), c(0xFF7A4524), c(0xFF3A1D0E)),
    TableLook("Oceano", 600, c(0xFF1F78CF), c(0xFF082348), c(0xFF3A3434), c(0xFF161313)),
    TableLook("Petrolio", 800, c(0xFF15969A), c(0xFF04363B), c(0xFF8A5630), c(0xFF42240F)),
    TableLook("Ametista", 1200, c(0xFF8743C4), c(0xFF2B0F48), c(0xFF3D2530), c(0xFF190E14)),
    TableLook("Grafite", 1500, c(0xFF777B82), c(0xFF212327), c(0xFF26221F), c(0xFF0C0A09))
)
val CUES = listOf(
    CueLook("Casa", 0, c(0xFFE3BD82), c(0xFF7A3F1C), c(0xFFF0DFC0), c(0xFF3B1D10)),
    CueLook("Ebano", 300, c(0xFFE9CB97), c(0xFF1D1716), c(0xFFD3D8DD), c(0xFF0D0A0A)),
    CueLook("Brace", 500, c(0xFFE6C48D), c(0xFF8F1414), c(0xFFFFB545), c(0xFF2B0808)),
    CueLook("Gesso", 700, c(0xFFEAD2A4), c(0xFF1F6FAE), c(0xFFEEF6FB), c(0xFF0C2C48)),
    CueLook("Bosco", 900, c(0xFFDCB980), c(0xFF1D5B3A), c(0xFFE2CC8F), c(0xFF0C2619)),
    CueLook("Carbonio", 1400, c(0xFF3A3D42), c(0xFF17181B), c(0xFF58B0E6), c(0xFF0A0B0C))
)

object Col {
    val GROUND = c(0xFF171012)
    val PANEL = c(0xFF261A1C)
    val PANEL2 = c(0xFF38272B)
    val LINE = c(0xFF4D3A40)
    val INK = c(0xFFF6ECDF)
    val SOFT = c(0xFFC3AFA8)
    val CHALK = c(0xFF58B0E6)
    val GOLD = c(0xFFE9BD62)
    val DARK = c(0xFF0D0809)
    val IVORY = c(0xFFF9F1E4)
    val IVORY2 = c(0xFFE7D9C5)
    val WINE = c(0xFF2A1315)

    fun mix(a: Int, b: Int, t: Float): Int {
        fun k(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * t).roundToInt().coerceIn(0, 255)
        return (255 shl 24) or (k(16) shl 16) or (k(8) shl 8) or k(0)
    }
}

object Fonts {
    lateinit var medium: Typeface
    lateinit var bold: Typeface
    lateinit var black: Typeface
    fun load(ctx: Context) {
        if (::medium.isInitialized) return
        medium = Typeface.createFromAsset(ctx.assets, "fonts/mlpool_medium.ttf")
        bold = Typeface.createFromAsset(ctx.assets, "fonts/mlpool_bold.ttf")
        black = Typeface.createFromAsset(ctx.assets, "fonts/mlpool_black.ttf")
    }
}

private fun smooth(a: Float, b: Float, v: Float): Float {
    val t = ((v - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/**
 * Dipinge le palle come sfere vere, punto per punto: ogni punto viene riportato sulla palla
 * non ruotata, così numero e fascia girano davvero mentre rotola.
 * La luce è precalcolata, quindi durante il gioco resta solo la rotazione.
 */
class BallPainter(private val r: Float, cloth: Int) {
    val size = ceil(r).toInt() * 2 + 2
    private val spots: IntArray
    private val nx: FloatArray
    private val ny: FloatArray
    private val nz: FloatArray
    private val cover: IntArray
    private val bounce: FloatArray
    private val cr = Color.red(cloth) * .8f
    private val cg = Color.green(cloth) * .8f
    private val cb = Color.blue(cloth) * .8f
    private val buf = IntArray(size * size)
    private class Light(val shade: FloatArray, val glow: FloatArray)
    private val lights = HashMap<Int, Light>()
    private val gs = (r * 1.3f).toInt().coerceIn(28, 200)
    private val glyphs = arrayOfNulls<FloatArray>(16)
    private val soft = 1.3f / r

    init {
        val half = size / 2f
        val id = ArrayList<Int>()
        val g = FloatArray(size * size * 5)
        for (j in 0 until size) for (i in 0 until size) {
            var x = (i + .5f - half) / r; var y = (j + .5f - half) / r
            var q = x * x + y * y
            val a = (1 - sqrt(q)) * r + .5f
            if (a <= 0) continue
            if (q > .999f) { val k = sqrt(.999f / q); x *= k; y *= k; q = .999f }
            val z = sqrt(1 - q); val o = id.size * 5
            g[o] = x; g[o + 1] = y; g[o + 2] = z; g[o + 3] = min(a, 1f); g[o + 4] = (1 - z).pow(1.6f) * .42f
            id.add(j * size + i)
        }
        val n = id.size
        spots = id.toIntArray()
        nx = FloatArray(n) { g[it * 5] }; ny = FloatArray(n) { g[it * 5 + 1] }; nz = FloatArray(n) { g[it * 5 + 2] }
        cover = IntArray(n) { (g[it * 5 + 3] * 255).toInt() shl 24 }
        bounce = FloatArray(n) { g[it * 5 + 4] }
    }

    private fun light(lx: Float, ly: Float): Light {
        val ix = (lx * 20).roundToInt(); val iy = (ly * 20).roundToInt()
        return lights.getOrPut(ix * 1000 + iy) {
            val x0 = ix / 20f; val y0 = iy / 20f; val l = sqrt(x0 * x0 + y0 * y0 + .7569f)
            val x = x0 / l; val y = y0 / l; val z = .87f / l
            val shade = FloatArray(nx.size); val glow = FloatArray(nx.size)
            for (i in nx.indices) {
                val a = nx[i]; val b = ny[i]; val c = nz[i]
                val nl = a * x + b * y + c * z
                shade[i] = (.3f + .82f * max(0f, nl)) * (1 - .45f * (1 - c).pow(2.2f))
                // riflesso della lampada sopra il tavolo e punto di luce
                val lamp = smooth(.3f, .2f, abs(2 * c * a - x * 1.55f)) * smooth(.21f, .13f, abs(2 * c * b - y * 1.55f)) * .78f
                glow[i] = (lamp + max(0f, 2 * nl * c - z).pow(26) * .28f) * 255
            }
            Light(shade, glow)
        }
    }

    private fun glyph(n: Int): FloatArray = glyphs[n] ?: run {
        val b = Bitmap.createBitmap(gs, gs, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.black; textAlign = Paint.Align.CENTER; color = Color.BLACK
            textSize = gs * if (n > 9) .74f else .84f
        }
        val box = Rect(); p.getTextBounds(n.toString(), 0, n.toString().length, box)
        cv.drawText(n.toString(), gs / 2f, gs / 2f - box.exactCenterY(), p)
        if (n == 6 || n == 9) cv.drawRect(gs * .33f, gs * .86f, gs * .67f, gs * .93f, p)
        val px = IntArray(gs * gs); b.getPixels(px, 0, gs, 0, 0, gs, gs); b.recycle()
        FloatArray(gs * gs) { (px[it] ushr 24) / 255f }.also { glyphs[n] = it }
    }

    fun blank(): Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)

    fun paint(out: Bitmap, n: Int, m: DoubleArray, lx: Float = -.22f, ly: Float = -.4f): Bitmap {
        val li = light(lx, ly)
        val m0 = m[0].toFloat(); val m1 = m[1].toFloat(); val m2 = m[2].toFloat()
        val m3 = m[3].toFloat(); val m4 = m[4].toFloat(); val m5 = m[5].toFloat()
        val m6 = m[6].toFloat(); val m7 = m[7].toFloat(); val m8 = m[8].toFloat()
        val col = COLORS[if (n > 8) n - 8 else n]
        val kr = Color.red(col).toFloat(); val kg = Color.green(col).toFloat(); val kb = Color.blue(col).toFloat()
        val g = if (n > 0) glyph(n) else null
        val striped = n > 8
        for (i in spots.indices) {
            val x = nx[i]; val y = ny[i]; val z = nz[i]
            val px = m0 * x + m3 * y + m6 * z
            val py = m1 * x + m4 * y + m7 * z
            val pz = m2 * x + m5 * y + m8 * z
            var a: Float; var b: Float; var c: Float
            if (g == null) {
                val t = smooth(.972f - soft * .3f, .972f + soft * .3f, max(abs(px), max(abs(py), abs(pz))))
                a = IR + (40 - IR) * t; b = IG + (128 - IG) * t; c = IB + (196 - IB) * t
            } else {
                val s = if (striped) smooth(.56f + soft, .56f - soft, abs(py)) else 1f
                a = IR + (kr - IR) * s; b = IG + (kg - IG) * s; c = IB + (kb - IB) * s
                val rr = py * py + pz * pz
                if (rr < .32f && abs(px) > .5f) {
                    val w = smooth(.47f + soft, .47f - soft, sqrt(rr))
                    val u = ((if (px > 0) py else -py) / .94f + .5f) * gs - .5f
                    val v = (pz / .94f + .5f) * gs - .5f
                    var k = 0f
                    if (u > 0 && v > 0 && u < gs - 1 && v < gs - 1) {
                        val ui = u.toInt(); val vi = v.toInt(); val f = u - ui; val h = v - vi; val o = vi * gs + ui
                        k = (g[o] * (1 - f) + g[o + 1] * f) * (1 - h) + (g[o + gs] * (1 - f) + g[o + gs + 1] * f) * h
                    }
                    a += (IR - a) * w; b += (IG - b) * w; c += (IB - c) * w
                    k *= w
                    a += (20 - a) * k; b += (16 - b) * k; c += (18 - c) * k
                }
            }
            val sh = li.shade[i]; val h = li.glow[i]; val bo = bounce[i]
            val ar = min(255, (a * sh + h + cr * bo).toInt())
            val ag = min(255, (b * sh + h + cg * bo).toInt())
            val ab = min(255, (c * sh + h + cb * bo).toInt())
            buf[spots[i]] = cover[i] or (ar shl 16) or (ag shl 8) or ab
        }
        out.setPixels(buf, 0, size, 0, 0, size, size)
        return out
    }

    companion object {
        private const val IR = 250f
        private const val IG = 244f
        private const val IB = 231f
        val COLORS = intArrayOf(c(0xFFFBF5E8), c(0xFFF2B705), c(0xFF1C4FC4), c(0xFFD9201C), c(0xFF5B2A91), c(0xFFEF6A12), c(0xFF0D7D45), c(0xFF8B1D22), c(0xFF17171A))
        val FRONT = doubleArrayOf(0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0)
    }
}

/** Tavolo e stecche, disegnati in unità di gioco. */
object TableArt {
    /** Cornice di legno attorno al piano. */
    const val MARGIN = 11f
    const val FW = 122f
    const val FH = 222f
    /** Lunghezza della stecca. */
    const val CUE = 132f
    private const val w = 100f
    private const val h = 200f
    private const val t = 4.6f

    private fun paint(col: Int = 0) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col }
    private fun line(col: Int, width: Float) = paint(col).apply { style = Paint.Style.STROKE; strokeWidth = width }
    private fun linear(x0: Float, y0: Float, x1: Float, y1: Float, cols: IntArray, pos: FloatArray?) =
        paint(Color.BLACK).apply { shader = LinearGradient(x0, y0, x1, y1, cols, pos, Shader.TileMode.CLAMP) }

    private fun grain(cv: Canvas, rnd: Random, x: Float, y: Float, ww: Float, hh: Float, look: TableLook, vert: Boolean) {
        cv.save(); cv.clipRect(x, y, x + ww, y + hh)
        val cols = intArrayOf(look.woodDark, look.wood, look.wood, look.woodDark); val pos = floatArrayOf(0f, .25f, .7f, 1f)
        cv.drawRect(x, y, x + ww, y + hh, if (vert) linear(x, 0f, x + ww, 0f, cols, pos) else linear(0f, y, 0f, y + hh, cols, pos))
        val len = if (vert) hh else ww; val dep = if (vert) ww else hh
        repeat(26) {
            val o = rnd.nextFloat() * dep; val a = .25f + rnd.nextFloat() * .7f; val f = .03f + rnd.nextFloat() * .05f; val ph = rnd.nextFloat() * 6
            val p = Path(); var s = 0f
            while (s <= len + 4) {
                val k = o + sin(s * f + ph) * a
                val px = if (vert) x + k else x + s; val py = if (vert) y + s else y + k
                if (s == 0f) p.moveTo(px, py) else p.lineTo(px, py)
                s += 4f
            }
            cv.drawPath(p, line(if (rnd.nextFloat() < .6f) 0x2E000000 else 0x1CFFD9A8, .15f + rnd.nextFloat() * .4f))
        }
        cv.restore()
    }

    /** Piastra di metallo attorno alla buca, con incisione a ventaglio. */
    private fun plate(cv: Canvas, side: Boolean) {
        val p = Path()
        if (side) {
            p.moveTo(-10.4f, 86f); p.lineTo(-8.6f, 86f); p.cubicTo(-6.2f, 87.5f, -t, 90f, -t, 93f); p.lineTo(-t, 107f)
            p.cubicTo(-t, 110f, -6.2f, 112.5f, -8.6f, 114f); p.lineTo(-10.4f, 114f)
        } else {
            p.moveTo(-10.4f, -2.8f); p.arcTo(RectF(-10.4f, -10.4f, 4.8f, 4.8f), 180f, 90f); p.lineTo(17f, -10.4f); p.lineTo(17f, -8.8f)
            p.cubicTo(14f, -6f, 10f, -t, 7f, -t); p.lineTo(3.4f, -t); p.lineTo(-t, 3.4f); p.lineTo(-t, 7f)
            p.cubicTo(-t, 10f, -6f, 14f, -8.8f, 17f); p.lineTo(-10.4f, 17f)
        }
        p.close()
        cv.drawPath(p, paint(0x99000000.toInt()).apply { maskFilter = BlurMaskFilter(1.2f, BlurMaskFilter.Blur.NORMAL) })
        val cols = intArrayOf(c(0xFFF1F3F5), c(0xFF9AA1A8), c(0xFFDFE3E7), c(0xFF747B83), c(0xFFC3C9CE)); val pos = floatArrayOf(0f, .28f, .45f, .7f, 1f)
        cv.drawPath(p, if (side) linear(-11f, 88f, -4f, 112f, cols, pos) else linear(-11f, -6f, 8f, 6f, cols, pos))
        cv.save(); cv.clipPath(p)
        val cx = if (side) -3.9f else -1.6f; val cy = if (side) 100f else -1.6f
        val dark = line(0x701D2227, .28f); val lite = line(0x66FFFFFF, .2f)
        for (i in 0 until 64) {
            val a = i / 64f * 2 * PI.toFloat(); val b = a + .03f
            cv.drawLine(cx + cos(a) * 7.4f, cy + sin(a) * 7.4f, cx + cos(a) * 30, cy + sin(a) * 30, dark)
            cv.drawLine(cx + cos(b) * 7.4f, cy + sin(b) * 7.4f, cx + cos(b) * 30, cy + sin(b) * 30, lite)
        }
        cv.drawCircle(cx, cy, 10.2f, line(0x8C2B3036.toInt(), .5f))
        cv.restore()
        cv.drawPath(p, line(0x8CFFFFFF.toInt(), .35f))
    }

    /** Disegna il tavolo; l'angolo della cornice è nell'origine, [s] sono i pixel per unità. */
    fun table(cv: Canvas, s: Float, look: TableLook) {
        val rnd = Random(90)
        val m = MARGIN
        cv.save(); cv.scale(s, s); cv.translate(m, m)
        val outer = RectF(-m, -m, w + m, h + m)
        cv.drawRoundRect(RectF(outer).apply { offset(0f, 2.5f) }, 9f, 9f, paint(0xB3000000.toInt()).apply { maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL) })
        cv.save(); cv.clipPath(Path().apply { addRoundRect(outer, 9f, 9f, Path.Direction.CW) })
        grain(cv, rnd, -m, -m, m, FH, look, true); grain(cv, rnd, w, -m, m, FH, look, true)
        grain(cv, rnd, -m, -m, FW, m, look, false); grain(cv, rnd, -m, h, FW, m, look, false)
        cv.restore()
        cv.drawRoundRect(RectF(outer).apply { inset(.5f, .5f) }, 8.5f, 8.5f, line(0x33FFE2B8, .5f))

        // panno illuminato dalla lampada
        val cloth = RectF(-t, -t, w + t, h + t)
        cv.drawRect(cloth, paint().apply {
            color = Color.BLACK
            shader = RadialGradient(50f, 99f, 128f, intArrayOf(look.light, look.light, Col.mix(look.light, look.dark, .3f), look.dark), floatArrayOf(0f, .06f, .45f, 1f), Shader.TileMode.CLAMP)
        })
        val fa = paint(0x12000000); val fb = paint(0x0EFFFFFF)
        repeat(5200) { val x = rnd.nextFloat() * w; val y = rnd.nextFloat() * h; cv.drawRect(x, y, x + .35f + rnd.nextFloat() * .8f, y + .3f, if (it % 2 == 0) fa else fb) }
        val mark = paint(0x30FFFFFF)
        cv.drawRect(0f, 149.85f, w, 150.15f, mark); cv.drawCircle(50f, 50f, .8f, mark); cv.drawCircle(50f, 150f, .8f, mark)
        val fade = intArrayOf(0x7A000000, 0)
        for (e in arrayOf(floatArrayOf(0f, 0f, 5f, 0f), floatArrayOf(w, 0f, w - 5, 0f), floatArrayOf(0f, 0f, 0f, 5f), floatArrayOf(0f, h, 0f, h - 5)))
            cv.drawRect(0f, 0f, w, h, linear(e[0], e[1], e[2], e[3], fade, null))

        // sponde
        val rub = intArrayOf(Col.mix(look.dark, Color.BLACK, .25f), Col.mix(look.light, look.dark, .45f), Col.mix(look.light, Color.WHITE, .1f), Col.mix(look.light, look.dark, .5f))
        val rp = floatArrayOf(0f, .55f, .88f, 1f)
        val dir = arrayOf(floatArrayOf(0f, -t, 0f, 0f), floatArrayOf(w + t, 0f, w, 0f), floatArrayOf(w + t, 0f, w, 0f), floatArrayOf(0f, h + t, 0f, h), floatArrayOf(-t, 0f, 0f, 0f), floatArrayOf(-t, 0f, 0f, 0f))
        Phys.CUSHIONS.forEachIndexed { i, q ->
            val p = Path(); p.moveTo(q[0].toFloat(), q[1].toFloat())
            for (k in 1..3) p.lineTo(q[k * 2].toFloat(), q[k * 2 + 1].toFloat())
            p.close()
            cv.drawPath(p, linear(dir[i][0], dir[i][1], dir[i][2], dir[i][3], rub, rp))
        }
        val seam = line(0x99000000.toInt(), .7f)
        for (e in arrayOf(floatArrayOf(-t, 9f, -t, 92f), floatArrayOf(-t, 108f, -t, h - 9), floatArrayOf(w + t, 9f, w + t, 92f), floatArrayOf(w + t, 108f, w + t, h - 9), floatArrayOf(9f, -t, w - 9, -t), floatArrayOf(9f, h + t, w - 9, h + t)))
            cv.drawLine(e[0], e[1], e[2], e[3], seam)

        // segni in madreperla
        val pearl = paint(c(0xFFEFE8DC))
        fun dia(x: Float, y: Float) = cv.drawPath(Path().apply { moveTo(x, y - 1.25f); lineTo(x + .85f, y); lineTo(x, y + 1.25f); lineTo(x - .85f, y); close() }, pearl)
        for (k in intArrayOf(25, 50, 75, 125, 150, 175)) { dia(-7.9f, k.toFloat()); dia(w + 7.9f, k.toFloat()) }
        for (k in intArrayOf(25, 50, 75)) { dia(k.toFloat(), -7.9f); dia(k.toFloat(), h + 7.9f) }

        for (fx in intArrayOf(1, -1)) {
            cv.save(); cv.scale(fx.toFloat(), 1f, 50f, 0f)
            plate(cv, false); plate(cv, true)
            cv.scale(1f, -1f, 0f, 100f); plate(cv, false)
            cv.restore()
        }
        for (k in Phys.POCKETS) {
            val x = k[0].toFloat(); val y = k[1].toFloat(); val r = k[2].toFloat()
            cv.drawCircle(x, y, r + .5f, paint(c(0xFF16100F))); cv.drawCircle(x, y, r + .5f, line(c(0xFF4B3A34), .5f))
            cv.drawCircle(x, y, r - .2f, paint().apply {
                color = Color.BLACK
                shader = RadialGradient(x, y + .8f, r, intArrayOf(Color.BLACK, c(0xFF050203), c(0xFF2A1B18)), floatArrayOf(.1f, .72f, 1f), Shader.TileMode.CLAMP)
            })
        }
        cv.restore()
    }

    /** Stecca orizzontale, punta a sinistra in x=0 e asse a y=0. [s] pixel per unità, [fat] quanto è larga. */
    private fun cue(cv: Canvas, look: CueLook) {
        fun half(x: Float) = .78f + x / CUE * 1.02f
        fun seg(a: Float, b: Float, col: Int) {
            val u = half(a); val v = half(b)
            val p = Path().apply { moveTo(a, -u); lineTo(b, -v); lineTo(b, v); lineTo(a, u); close() }
            cv.drawPath(p, paint(col))
            cv.drawPath(p, linear(0f, -v, 0f, v, intArrayOf(0x1FFFFFFF, 0x80FFFFFF.toInt(), 0x00FFFFFF, 0xA0000000.toInt()), floatArrayOf(0f, .28f, .5f, 1f)))
        }
        seg(0f, .9f, c(0xFF3F8FC4)); seg(.9f, 3.2f, c(0xFFF7F2E6)); seg(3.2f, 62f, look.shaft); seg(62f, 64f, look.ring); seg(64f, 96f, look.fore)
        for (k in intArrayOf(-1, 1, 0)) {
            val q = paint(if (k != 0) look.ring else look.shaft).apply { alpha = 224 }
            cv.drawPath(Path().apply { moveTo(68f, k * .8f); lineTo(95f, k * .9f - .42f); lineTo(95f, k * .9f + .42f); close() }, q)
        }
        seg(96f, 97.6f, look.ring); seg(97.6f, 114f, look.butt)
        val wrap = paint(0x24FFFFFF); var i = 98f
        while (i < 114) { cv.drawRect(i, -1.6f, i + .3f, 1.6f, wrap); i += .9f }
        seg(114f, 115.6f, look.ring); seg(115.6f, 128f, look.fore); seg(128f, 129.4f, look.ring); seg(129.4f, CUE, c(0xFF131112))
    }

    /** Stecca già pronta come immagine: alta 6 unità, con l'asse al centro. */
    fun cueBitmap(look: CueLook, sx: Float, sy: Float): Bitmap {
        val b = Bitmap.createBitmap(ceil((CUE + 2) * sx).toInt(), ceil(6 * sy).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(b).apply { scale(sx, sy); translate(1f, 3f); cue(this, look) }
        return b
    }
}
