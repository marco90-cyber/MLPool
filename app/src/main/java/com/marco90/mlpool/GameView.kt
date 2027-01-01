package com.marco90.mlpool

import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.concurrent.thread
import kotlin.math.*

/** La partita: tavolo, comandi e punteggio, tutto disegnato qui. */
class GameView(ctx: Context, private val store: Store, private val sfx: Sfx, start: Match, private val host: Host) : View(ctx) {
    interface Host {
        fun leave()
        fun options()
        fun spinPad()
        /** Fine partita: [stars] vale solo per le sfide. */
        fun over(win: Boolean, reason: String, stars: Int)
    }

    enum class Phase { AIM, THINK, TURN, HIT, MOVE, OVER }

    var match = start
        private set
    var phase = Phase.AIM
        private set
    /** Nei test il computer pensa subito, e il tempo avanza solo con [tick]. */
    var sync = false
    var ang = -PI / 2
    var pow = 0.0
    /** Effetto sulla bianca: di lato e in alto, da -1 a 1. */
    var spinX = 0.0
        private set
    var spinY = 0.0
        private set

    private var shot: Shot = Shot()
    private var legal: List<Int> = emptyList()
    private var clock = 0.0
    private var acc = 0.0
    private var run = 0
    private var hitFrom = 0.0
    private var plan: Plan? = null
    private var turnFrom = 0.0
    private var turnBy = 0.0
    private var gen = 0
    private var verdict: Verdict? = null
    private var wonStars = 0
    private val undo = ArrayList<String>()
    private class Fall(val b: Ball, val x: Double, val y: Double, val k: DoubleArray) { var t = 0.0 }
    private val falls = ArrayList<Fall>()

    private var toast = ""
    private var toastT = 0.0
    private var message = ""
    private val slots = arrayOf(emptyList<Int>(), emptyList())

    // misure
    private var u = 1f
    private var sc = 1f
    private var ox = 0f
    private var oy = 0f
    private var bg: Bitmap? = null
    private var painter: BallPainter? = null
    private var iconPainter: BallPainter? = null
    private val skins = arrayOfNulls<Bitmap>(16)
    private val stale = BooleanArray(16) { true }
    private val icons = arrayOfNulls<Bitmap>(16)
    private var shade: Bitmap? = null
    private val cues = arrayOfNulls<Bitmap>(2)
    private var cueShade: Bitmap? = null
    private var barCue: Bitmap? = null
    /** Rotelle di precisione: una di lato e una sotto il tavolo. */
    private val wheel = RectF()
    private val wheelLow = RectF()
    private val bar = RectF()
    private var wheelRoll = 0f
    private var lowRoll = 0f
    private var lowSign = 1

    private val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF8FD0F7.toInt() }
    private val clip = Path()

    private enum class Act { LEAVE, OPTIONS, SPIN, UNDO, RACK }
    private class Button(val act: Act, val box: RectF)
    private val buttons = ArrayList<Button>()
    private var pressed: Button? = null

    init {
        keepScreenOn = true
        contentDescription = "Tavolo da biliardo"
        next(true)
    }

    private val cue get() = match.balls[0]
    private val mine get() = phase == Phase.AIM

    /* ---------- ciclo di gioco ---------- */

    private var running = false
    private var lastFrame = 0L
    private val loop = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!running) return
            val dt = if (lastFrame == 0L) 0.0 else ((now - lastFrame) / 1e9).coerceIn(0.0, .05)
            lastFrame = now
            if (tick(dt)) invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun resume() { if (running || sync) return; running = true; lastFrame = 0L; Choreographer.getInstance().postFrameCallback(loop) }
    fun pause() { running = false; Choreographer.getInstance().removeFrameCallback(loop) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); pause(); gen++ }

    /** Avanza di [dt] secondi; restituisce vero se c'è da ridisegnare. */
    fun tick(dt: Double): Boolean {
        var draw = false
        if (toastT > 0) { toastT -= dt; draw = true }
        if (falls.isNotEmpty()) { falls.forEach { it.t += dt }; falls.removeAll { it.t >= FALL }; draw = true }
        when (phase) {
            Phase.AIM -> {}
            Phase.THINK -> { clock += dt; val p = plan; if (p != null && clock > .55) lineUp(p); draw = true }
            Phase.TURN -> { clock += dt; cpuMove(); draw = true }
            Phase.HIT -> {
                clock += dt
                pow = hitFrom * (1 - min(1.0, clock / .07))
                if (clock >= .07) strike()
                draw = true
            }
            Phase.MOVE -> {
                clock += dt
                acc += dt * if (clock > 7) 2 else 1
                while (acc > 0 && Phys.moving(match.balls)) { val s = Phys.pace(match.balls); Phys.step(match.balls, s, shot); acc -= s }
                for (b in match.balls) if (b.on && (b.wx != 0.0 || b.wy != 0.0 || b.wz != 0.0)) { b.spin(b.wx, b.wy, b.wz, dt); stale[b.n] = true }
                if (!Phys.moving(match.balls) && falls.isEmpty()) settle()
                draw = true
            }
            Phase.OVER -> {
                val v = verdict
                if (v != null) { clock += dt; if (clock > .7) { verdict = null; host.over(if (match.solo) wonStars > 0 else v.winner == 0, v.text, wonStars) } }
            }
        }
        return draw
    }

    private fun say(t: String, seconds: Double = 1.5) { toast = t; toastT = seconds }

    private fun next(first: Boolean = false) {
        pow = 0.0; spinX = 0.0; spinY = 0.0
        val c = cue
        if (!c.on) {
            var x = 50.0; var y = 150.0; var i = 0
            while (!Phys.free(match.balls, x, y, 0) && i++ < 400) { x = 8 + Math.random() * 84; y = 8 + Math.random() * 184 }
            c.x = x; c.y = y; c.on = true
        }
        stale[0] = true
        if (!match.solo) store.saved = match.save()
        if (match.turn == 1 && !match.solo) {
            if (match.hand > 0 && !match.opening) { c.on = false; val p = Ai.place(match); c.x = p[0]; c.y = p[1]; c.on = true }
            match.hand = 0
            phase = Phase.THINK; clock = 0.0; plan = null
            val id = ++gen; val copy = match.copy()
            if (sync) plan = Ai.plan(copy) else thread(name = "computer") { val p = Ai.plan(copy); post { if (id == gen) plan = p } }
        } else {
            phase = Phase.AIM
            if (!match.opening) aimNearest()
            else if (first) ang = -PI / 2
        }
        refresh()
    }

    private fun aimNearest() {
        val l = match.legal(); val c = cue
        val b = match.balls.filter { it.on && it.n in l }.minByOrNull { hypot(it.x - c.x, it.y - c.y) } ?: return
        ang = atan2(b.y - c.y, b.x - c.x)
    }

    private fun lineUp(p: Plan) {
        turnFrom = ang; turnBy = wrap(p.ang - ang); spinY = p.top; spinX = 0.0
        phase = Phase.TURN; clock = 0.0
    }

    private fun cpuMove() {
        val p = plan ?: return
        val t1 = .45 + abs(turnBy) * .22; val k = min(1.0, clock / t1)
        ang = turnFrom + turnBy * k * k * (3 - 2 * k)
        if (clock > t1 + .12) pow = p.pow * min(1.0, (clock - t1 - .12) / .5)
        if (clock > t1 + .8) { ang = p.ang; pow = p.pow; plan = null; shoot() }
    }

    fun shoot() {
        if (match.mode == Mode.FREE) { undo.add(match.save()); if (undo.size > 40) undo.removeAt(0) }
        hitFrom = pow; phase = Phase.HIT; clock = 0.0; drag = Drag.NONE
        refresh()
    }

    private fun strike() {
        legal = match.legal()
        shot = object : Shot() {
            override fun onBall(v: Double) { sfx.play(Sfx.BALL, v); if (v > 260) sfx.buzz(10, 90) }
            override fun onCushion(v: Double) { if (v > 12) sfx.play(Sfx.CUSHION, v) }
            override fun onPot(b: Ball, pocket: DoubleArray) { falls.add(Fall(b, b.x, b.y, pocket)); sfx.play(Sfx.POCKET); sfx.buzz(28) }
        }
        Phys.strike(cue, ang, hitFrom, spinX, spinY)
        sfx.play(Sfx.CUE, 120 + hitFrom * 320)
        match.hand = 0; pow = 0.0; acc = 0.0; clock = 0.0
        phase = Phase.MOVE
        refresh()
    }

    /** Le palle si sono fermate: si applicano le regole. */
    private fun settle() {
        val me = match.turn
        val potted = shot.pots.count { it != 0 }
        val v = match.judge(shot, legal)
        if (me == 0) {
            store.pot(potted)
            if (!match.solo) { if (v.keep || v.winner == 0) run += potted; store.run(run); if (!v.keep) run = 0 }
        }
        when {
            match.mode == Mode.FREE -> { if (v.cleared) { say("Tavolo ripulito!"); match.rack(); stale.fill(true) } else if (v.text != "") say(v.text) }
            match.mode == Mode.LEVEL -> {
                val l = LEVELS[match.level]
                if (v.cleared) { wonStars = l.stars(match.shots); return finish(Verdict("Tiri usati: ${match.shots}")) }
                if (match.shots >= l.max) { wonStars = 0; return finish(Verdict("Tiri finiti")) }
                if (v.text != "") say(v.text)
            }
            v.winner >= 0 -> { match.turn = v.winner; return finish(v) }
            v.text != "" -> say(v.text, if (v.foul) 2.0 else 1.5)
            !v.keep -> say(if (match.turn == 1) "Tocca al computer" else "Tocca a te", 1.0)
        }
        next()
    }

    private fun finish(v: Verdict) { verdict = v; clock = 0.0; phase = Phase.OVER; if (!match.solo) store.saved = null; refresh() }

    fun setSpin(x: Double, y: Double) { spinX = x; spinY = y; invalidate() }

    /** Aggiorna messaggi e palle mostrate in alto. */
    fun refresh() {
        message = when {
            phase == Phase.OVER || phase == Phase.MOVE || phase == Phase.HIT -> ""
            phase != Phase.AIM -> "Tira il computer"
            match.hand > 0 -> "Sposta la bianca, mira e tira"
            store.sling -> "Mira, poi tira indietro la stecca"
            else -> "Mira, poi tira giù la barra"
        }
        for (i in 0..1) slots[i] = when (match.mode) {
            Mode.EIGHT -> {
                val g = match.group[i]
                if (g == 0) emptyList() else match.balls.filter { it.on && it.n != 0 && match.kind(it.n) == g }.map { it.n }.ifEmpty { listOf(8) }
            }
            Mode.NINE -> match.balls.filter { it.on && it.n != 0 }.map { it.n }.sorted().take(7)
            else -> match.balls.filter { !it.on }.map { it.n }.takeLast(7)
        }
        invalidate()
    }

    /* ---------- misure ---------- */

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { if (w > 0 && h > 0) arrange(w, h) }

    private fun arrange(w: Int, h: Int) {
        val d = resources.displayMetrics.density
        u = d * min(w / (412 * d), h / (840 * d)).coerceIn(.72f, 1.8f)
        val topH = 82 * u; val botH = 66 * u; val left = 36 * u; val right = 46 * u; val low = 42 * u
        sc = max(.5f, min((w - left - right - 6 * u) / TableArt.FW, (h - topH - botH - low) / TableArt.FH))
        val tw = TableArt.FW * sc; val th = TableArt.FH * sc
        ox = (w - tw + left - right) / 2; oy = topH + (h - topH - botH - low - th) / 2
        val look = TABLES[store.table]

        bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
            val cv = Canvas(b)
            cv.drawColor(Col.GROUND)
            cv.drawPaint(Paint().apply { shader = RadialGradient(w / 2f, h * .46f, h * .55f, 0xFF3A2428.toInt(), Col.GROUND, Shader.TileMode.CLAMP) })
            cv.translate(ox, oy); TableArt.table(cv, sc, look)
        }
        val r = (R * sc).toFloat()
        painter = BallPainter(r, look.light)
        for (i in skins.indices) { skins[i] = painter!!.blank(); stale[i] = true }
        iconPainter = BallPainter(8.3f * u, 0xFF402020.toInt())
        for (i in 1..15) icons[i] = iconPainter!!.let { it.paint(it.blank(), i, BallPainter.FRONT) }
        val n = ceil(r * 3.3f).toInt()
        shade = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawPaint(Paint().apply { shader = RadialGradient(n / 2f, n / 2f, r * 1.58f, intArrayOf(0xC0000000.toInt(), 0xB0000000.toInt(), 0x60000000, 0), floatArrayOf(0f, .36f, .68f, 1f), Shader.TileMode.CLAMP) })
        }
        cues[0] = TableArt.cueBitmap(CUES[store.cue], sc, sc)
        cues[1] = TableArt.cueBitmap(CUES[if (store.cue == 1) 0 else 1], sc, sc)
        cueShade = cues[0]!!.extractAlpha()
        wheel.set(ox - 32 * u, oy + th * .2f, ox - 6 * u, oy + th * .8f)
        wheelLow.set(ox + tw * .1f, oy + th + 10 * u, ox + tw * .9f, oy + th + 36 * u)
        bar.set(ox + tw + 6 * u, oy + th * .12f, ox + tw + 41 * u, oy + th * .88f)
        barCue = TableArt.cueBitmap(CUES[store.cue], bar.height() / TableArt.CUE, 3.3f * u)
        clip.reset(); clip.addRoundRect(bar, bar.width() / 2, bar.width() / 2, Path.Direction.CW)

        buttons.clear()
        val cy = h - 33 * u; val rr = 24 * u
        fun round(a: Act, cx: Float) = buttons.add(Button(a, RectF(cx - rr, cy - rr, cx + rr, cy + rr)))
        round(Act.LEAVE, 10 * u + rr); round(Act.SPIN, w - 10 * u - rr); round(Act.OPTIONS, w - 20 * u - rr * 3)
        if (match.mode == Mode.FREE) {
            val bw = 92 * u; val y0 = 16 * u; val y1 = 62 * u
            buttons.add(Button(Act.UNDO, RectF(w - 2 * bw - 16 * u, y0, w - bw - 16 * u, y1)))
            buttons.add(Button(Act.RACK, RectF(w - bw - 9 * u, y0, w - 9 * u, y1)))
        }
        if (Build.VERSION.SDK_INT >= 29) {
            // qui lo scorrimento dal bordo serve al gioco, non al tasto indietro
            fun near(b: RectF, l: Boolean) = Rect(if (l) 0 else b.left.toInt(), (b.centerY() - 100 * d).toInt(), if (l) b.right.toInt() else w, (b.centerY() + 100 * d).toInt())
            systemGestureExclusionRects = listOf(near(wheel, true), near(bar, false))
        }
    }

    private fun sx(x: Double) = ox + (x.toFloat() + TableArt.MARGIN) * sc
    private fun sy(y: Double) = oy + (y.toFloat() + TableArt.MARGIN) * sc

    /* ---------- disegno ---------- */

    override fun onDraw(cv: Canvas) {
        cv.drawBitmap(bg ?: return, 0f, 0f, null)
        val sh = shade!!; val half = sh.width / 2f
        for (b in match.balls) if (b.on) cv.drawBitmap(sh, sx(b.x + (b.x - 50) * .018) - half, sy(b.y + (b.y - 100) * .014 + 1) - half, null)
        for (f in falls) {
            val k = f.t / FALL; val m = min(1.0, k * 1.5)
            ball(cv, f.b, f.x + (f.k[0] - f.x) * m, f.y + (f.k[1] - f.y) * m, (1 - k * .35).toFloat(), ((1 - k * k) * 255).toInt())
        }
        for (b in match.balls) if (b.on) ball(cv, b, b.x, b.y, 1f, 255)
        if (cue.on && phase != Phase.MOVE && phase != Phase.OVER && phase != Phase.THINK) { if (phase != Phase.HIT) guide(cv); stick(cv) }
        if (mine && match.hand > 0 && drag != Drag.AIM && drag != Drag.PULL && drag != Drag.BAR) {
            dashed.strokeWidth = 2 * u; dashed.pathEffect = DashPathEffect(floatArrayOf(5 * u, 5 * u), 0f)
            cv.drawCircle(sx(cue.x), sy(cue.y), (R * sc * 1.9).toFloat(), dashed)
        }
        header(cv); wheel(cv, wheel, wheelRoll)
        cv.save(); cv.translate(wheelLow.left, wheelLow.bottom); cv.rotate(-90f)
        wheel(cv, RectF(0f, 0f, wheelLow.height(), wheelLow.width()), lowRoll); cv.restore()
        bar(cv); footer(cv)
        if (toastT > 0) bubble(cv)
    }

    private fun ball(cv: Canvas, b: Ball, x: Double, y: Double, k: Float, a: Int) {
        val s = skins[b.n]!!
        if (stale[b.n]) { painter!!.paint(s, b.n, b.m, ((50 - x) * .0075).toFloat(), ((92 - y) * .005 - .1).toFloat()); stale[b.n] = false }
        val w = s.width * k / 2; val cx = sx(x); val cy = sy(y)
        smooth.alpha = a
        cv.drawBitmap(s, null, RectF(cx - w, cy - w, cx + w, cy + w), smooth)
        smooth.alpha = 255
    }

    private fun guide(cv: Canvas) {
        val c = cue; val t = Phys.trace(match.balls, c.x, c.y, ang)
        val len = if (match.mode == Mode.FREE) 0 else if (match.mode == Mode.LEVEL) 1 else match.diff
        val obj = doubleArrayOf(62.0, 24.0, 0.0)[len]; val own = doubleArrayOf(34.0, 13.0, 0.0)[len]; val wall = doubleArrayOf(55.0, 22.0, 0.0)[len]
        val ca = cos(ang); val sa = sin(ang)
        cv.save(); cv.clipRect(sx(0.0), sy(0.0), sx(W), sy(H))
        val lw = max(1.4f * u, .55f * sc)
        fun ln(x0: Double, y0: Double, x1: Double, y1: Double, a: Int = 240) {
            stroke.strokeWidth = lw + 1.6f * u; stroke.color = (a * 64 / 255) shl 24
            cv.drawLine(sx(x0), sy(y0), sx(x1), sy(y1), stroke)
            stroke.strokeWidth = lw; stroke.color = (a shl 24) or 0xFFFFFF
            cv.drawLine(sx(x0), sy(y0), sx(x1), sy(y1), stroke)
        }
        if (t.d > 2 * R) ln(c.x + ca * (R + .6), c.y + sa * (R + .6), t.x - ca * R, t.y - sa * R)
        if (t.kind != Trace.NONE) { stroke.strokeWidth = lw; stroke.color = 0xF0FFFFFF.toInt(); cv.drawCircle(sx(t.x), sy(t.y), (R * sc).toFloat() - lw / 2, stroke) }
        if (t.kind == Trace.BALL) {
            if (t.n !in match.legal()) { val q = R * .55; ln(t.x - q, t.y - q, t.x + q, t.y + q); ln(t.x + q, t.y - q, t.x - q, t.y + q) }
            else if (obj > 0) {
                ln(t.bx + t.nx * (R + .4), t.by + t.ny * (R + .4), t.bx + t.nx * (R + obj * t.cut), t.by + t.ny * (R + obj * t.cut))
                val k = hypot(t.tx, t.ty)
                if (k > .05) ln(t.x + t.tx / k * R, t.y + t.ty / k * R, t.x + t.tx / k * (R + own * k), t.y + t.ty / k * (R + own * k))
            }
        } else if (t.kind == Trace.WALL && wall > 0) ln(t.x + t.tx * R, t.y + t.ty * R, t.x + t.tx * wall, t.y + t.ty * wall, 150)
        cv.restore()
    }

    private fun stick(cv: Canvas) {
        val back = ((R + 1.1 + pow * 25) * sc).toFloat() - sc
        val b = cues[if (match.turn == 1 && !match.solo) 1 else 0]!!
        for (shadow in 1 downTo 0) {
            cv.save()
            cv.translate(sx(cue.x) + shadow * 3 * u, sy(cue.y) + shadow * 5 * u)
            cv.rotate(Math.toDegrees(ang).toFloat() + 180)
            if (shadow == 1) { fill.color = 0x4D000000; cv.drawBitmap(cueShade!!, back, -3 * sc, fill) }
            else cv.drawBitmap(b, back, -b.height / 2f, smooth)
            cv.restore()
        }
    }

    private fun write(cv: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, face: Typeface = Fonts.bold, align: Paint.Align = Paint.Align.LEFT, max: Float = 0f) {
        text.typeface = face; text.textSize = size * u; text.color = col; text.textAlign = align
        if (max > 0) { val w = text.measureText(s); if (w > max) text.textSize *= max / w }
        cv.drawText(s, x, y - (text.ascent() + text.descent()) / 2, text)
    }

    private fun coin(cv: Canvas, x: Float, y: Float, r: Float) {
        gloss.shader = RadialGradient(x - r * .3f, y - r * .4f, r * 1.5f, intArrayOf(0xFFFFF0BD.toInt(), Col.GOLD, 0xFFA06F1D.toInt()), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r, gloss)
        stroke.color = 0x88F7D88A.toInt(); stroke.strokeWidth = r * .22f; cv.drawCircle(x, y, r * .76f, stroke)
    }

    private fun panel(cv: Canvas, box: RectF, on: Boolean) {
        fill.color = if (on) 0xF02A1C1F.toInt() else 0xB0231719.toInt()
        cv.drawRoundRect(box, 13 * u, 13 * u, fill)
        if (on) { stroke.color = Col.CHALK; stroke.strokeWidth = 2 * u; cv.drawRoundRect(box, 13 * u, 13 * u, stroke) }
    }

    private fun pips(cv: Canvas, box: RectF, l: List<Int>, mirror: Boolean, a: Int) {
        val w = min(18.5f * u, (box.width() - 16 * u) / 7); val y = box.bottom - 15 * u
        for (i in 0..6) {
            val x = if (mirror) box.right - 8 * u - w * (i + .5f) else box.left + 8 * u + w * (i + .5f)
            val n = l.getOrNull(i); val r = w * .46f
            if (n == null) { fill.color = Col.DARK; cv.drawCircle(x, y, r * .94f, fill) }
            else { smooth.alpha = a; cv.drawBitmap(icons[n]!!, null, RectF(x - r, y - r, x + r, y + r), smooth); smooth.alpha = 255 }
        }
    }

    private fun header(cv: Canvas) {
        val m = 9 * u; val y0 = m; val y1 = 74 * u; val mid = 82 * u; val w = width.toFloat()
        if (match.mode == Mode.FREE) {
            val box = RectF(m, y0, w - 2 * 92 * u - 26 * u, y1)
            panel(cv, box, true)
            write(cv, "Allenamento", box.left + 11 * u, box.top + 21 * u, 19f, Col.INK, max = box.width() - 20 * u)
            pips(cv, box, slots[0], false, 255)
            for (b in buttons) if (b.act == Act.UNDO || b.act == Act.RACK) {
                fill.color = if (b === pressed) Col.LINE else Col.PANEL2
                cv.drawRoundRect(b.box, 13 * u, 13 * u, fill)
                write(cv, if (b.act == Act.UNDO) "Annulla tiro" else "Ricomincia", b.box.centerX(), b.box.centerY(), 17f, if (b.act == Act.UNDO && undo.isEmpty()) 0x80C3AFA8.toInt() else Col.INK, align = Paint.Align.CENTER, max = b.box.width() - 12 * u)
            }
            return
        }
        val a = RectF(m, y0, (w - mid) / 2, y1); val b = RectF((w + mid) / 2, y0, w - m, y1)
        if (match.mode == Mode.LEVEL) {
            val l = LEVELS[match.level]; val box = RectF(m, y0, w * .6f, y1)
            panel(cv, box, true)
            write(cv, "${match.level + 1}. ${l.name}", box.left + 12 * u, box.top + 21 * u, 19f, Col.INK, max = box.width() - 22 * u)
            val s = l.stars(match.shots + 1)
            for (i in 0..2) star(cv, box.left + (22 + i * 24) * u, box.bottom - 18 * u, 10 * u, if (i < s) Col.GOLD else Col.DARK)
            val r = RectF(box.right + m, y0, w - m, y1)
            panel(cv, r, false)
            write(cv, "Tiri rimasti", r.centerX(), r.top + 17 * u, 15f, Col.SOFT, Fonts.medium, Paint.Align.CENTER, r.width() - 12 * u)
            write(cv, "${l.max - match.shots}", r.centerX(), r.top + 43 * u, 29f, Col.INK, Fonts.black, Paint.Align.CENTER)
            return
        }
        for (i in 0..1) {
            val box = if (i == 0) a else b; val on = match.turn == i; val name = if (i == 0) store.name else "Computer"
            panel(cv, box, on)
            val cx = if (i == 0) box.left + 21 * u else box.right - 21 * u; val cy = box.top + 21 * u
            fill.color = if (i == 0) Col.mix(TABLES[store.table].light, TABLES[store.table].dark, .1f) else 0xFF51606D.toInt()
            cv.drawCircle(cx, cy, 13 * u, fill)
            write(cv, if (i == 0) name.take(1).uppercase() else "PC", cx, cy, 15f, Color.WHITE, align = Paint.Align.CENTER)
            write(cv, name, if (i == 0) cx + 20 * u else cx - 20 * u, cy, 18f, if (on) Col.INK else Col.SOFT, align = if (i == 0) Paint.Align.LEFT else Paint.Align.RIGHT, max = box.width() - 48 * u)
            pips(cv, box, slots[i], i == 1, if (on) 255 else 170)
        }
        val p = Store.PRIZE[match.diff].toString()
        text.typeface = Fonts.bold; text.textSize = 19 * u
        val tw = text.measureText(p) + 24 * u; val x = (w - tw) / 2
        coin(cv, x + 9 * u, y0 + 24 * u, 9 * u)
        write(cv, p, x + 24 * u, y0 + 24 * u, 19f, Col.INK)
        write(cv, Ai.NAMES[match.diff], w / 2, y0 + 47 * u, 15f, Col.SOFT, Fonts.medium, Paint.Align.CENTER)
    }

    private fun star(cv: Canvas, x: Float, y: Float, r: Float, col: Int) { fill.color = col; cv.drawPath(Draw.star(x, y, r), fill) }

    private fun wheel(cv: Canvas, w: RectF, roll: Float) {
        val r = w.width() / 2
        cv.save(); clipWheel.reset(); clipWheel.addRoundRect(w, r, r, Path.Direction.CW); cv.clipPath(clipWheel)
        gloss.shader = LinearGradient(w.left, 0f, w.right, 0f, intArrayOf(0xFF4B5055.toInt(), 0xFFB9C0C6.toInt(), 0xFFD9DEE2.toInt(), 0xFF565B61.toInt()), floatArrayOf(0f, .45f, .55f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(w, gloss)
        val gap = 9 * u; var y = w.top + ((roll % gap) + gap) % gap - gap
        while (y < w.bottom) {
            fill.color = 0x78000000; cv.drawRect(w.left, y, w.right, y + 2.2f * u, fill)
            fill.color = 0x40FFFFFF; cv.drawRect(w.left, y + 2.2f * u, w.right, y + 3.2f * u, fill)
            y += gap
        }
        gloss.shader = LinearGradient(0f, w.top, 0f, w.bottom, intArrayOf(0xE0000000.toInt(), 0, 0, 0xE0000000.toInt()), floatArrayOf(0f, .2f, .8f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(w, gloss)
        cv.restore()
        stroke.color = Col.DARK; stroke.strokeWidth = 2 * u; cv.drawRoundRect(w, r, r, stroke)
    }
    private val clipWheel = Path()

    private fun bar(cv: Canvas) {
        val b = bar; val travel = b.height() * .82f; val k = (pow * travel).toFloat()
        cv.save(); cv.clipPath(clip)
        cv.drawColor(Col.DARK)
        if (pow > 0) {
            gloss.shader = LinearGradient(0f, b.top, 0f, b.top + travel, intArrayOf(Col.CHALK, 0xFFF0C33C.toInt(), 0xFFE0281C.toInt()), null, Shader.TileMode.CLAMP)
            cv.drawRect(b.left, b.top, b.right, b.top + k + 10 * u, gloss)
        }
        fill.color = 0x55FFFFFF
        for (i in 1..9) { val y = b.top + 10 * u + travel * i / 10; cv.drawRect(b.right - (if (i == 5) 12 else 7) * u, y, b.right, y + 1.5f * u, fill) }
        cv.save(); cv.translate(b.centerX() - u, b.top + 9 * u + k); cv.rotate(90f)
        cv.drawBitmap(barCue!!, 0f, -barCue!!.height / 2f, smooth); cv.restore()
        cv.restore()
        stroke.color = Col.LINE; stroke.strokeWidth = 1.5f * u; cv.drawRoundRect(b, b.width() / 2, b.width() / 2, stroke)
    }

    private fun footer(cv: Canvas) {
        var left = 0f; var right = width.toFloat()
        for (b in buttons) {
            val x = b.box.centerX(); val y = b.box.centerY(); val r = b.box.width() / 2
            when (b.act) {
                Act.SPIN -> {
                    gloss.shader = RadialGradient(x - r * .25f, y - r * .4f, r * 1.5f, intArrayOf(Color.WHITE, 0xFFEFE5D2.toInt(), 0xFFA99A84.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
                    cv.drawCircle(x, y, r, gloss)
                    fill.color = 0xFF1F7FC0.toInt(); cv.drawCircle(x + (spinX * r * .7).toFloat(), y - (spinY * r * .7).toFloat(), r * .2f, fill)
                }
                Act.LEAVE, Act.OPTIONS -> {
                    fill.color = if (b === pressed) Col.LINE else Col.PANEL; cv.drawCircle(x, y, r, fill)
                    stroke.color = Col.INK; stroke.strokeWidth = 2.2f * u
                    if (b.act == Act.LEAVE) { left = b.box.right; Draw.back(cv, x, y, u, stroke) } else { right = b.box.left; Draw.sliders(cv, x, y, u, stroke) }
                }
                else -> {}
            }
        }
        if (message != "") {
            text.typeface = Fonts.bold; text.textSize = 17 * u
            val room = right - left - 16 * u; val w = min(text.measureText(message) + 22 * u, room); val cx = (left + right) / 2; val cy = height - 33 * u
            fill.color = 0xD9171012.toInt(); cv.drawRoundRect(RectF(cx - w / 2, cy - 16 * u, cx + w / 2, cy + 16 * u), 12 * u, 12 * u, fill)
            write(cv, message, cx, cy, 17f, Col.INK, align = Paint.Align.CENTER, max = room - 18 * u)
        }
    }

    private fun bubble(cv: Canvas) {
        val a = min(1.0, toastT / .25).toFloat(); val cx = ox + TableArt.FW * sc / 2; val cy = oy + TableArt.FH * sc * .44f
        text.typeface = Fonts.bold; text.textSize = 23 * u
        val room = TableArt.FW * sc * .94f; val lines = ArrayList<String>()
        for (w in toast.split(' ')) { val l = lines.lastOrNull(); if (l != null && text.measureText("$l $w") < room - 36 * u) lines[lines.size - 1] = "$l $w" else lines.add(w) }
        val bw = lines.maxOf { text.measureText(it) } + 40 * u; val bh = (lines.size * 27 + 22) * u
        fill.color = Color.argb((240 * a).toInt(), 23, 13, 15)
        cv.drawRoundRect(RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2), 15 * u, 15 * u, fill)
        lines.forEachIndexed { i, s -> write(cv, s, cx, cy + (i - (lines.size - 1) / 2f) * 27 * u, 23f, Color.argb((255 * a).toInt(), 246, 236, 223), align = Paint.Align.CENTER) }
    }

    /* ---------- dita ---------- */

    private enum class Drag { NONE, AIM, HAND, PULL, WHEEL, LOW, BAR }
    private var drag = Drag.NONE
    private var finger = -1
    private var px = 0f
    private var py = 0f
    private var ref = 0.0
    private var hx = 0.0
    private var hy = 0.0
    private var moved = false

    private fun wrap(a: Double) = atan2(sin(a), cos(a))
    private fun wx(x: Float) = ((x - ox) / sc - TableArt.MARGIN).toDouble()
    private fun wy(y: Float) = ((y - oy) / sc - TableArt.MARGIN).toDouble()
    private fun along(x: Double, y: Double) = -((x - cue.x) * cos(ang) + (y - cue.y) * sin(ang))

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e)
            MotionEvent.ACTION_MOVE -> { val i = e.findPointerIndex(finger); if (i >= 0) move(e.getX(i), e.getY(i)) }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == finger) up(e.getX(e.actionIndex), e.getY(e.actionIndex), true)
            MotionEvent.ACTION_UP -> up(e.x, e.y, true)
            MotionEvent.ACTION_CANCEL -> up(e.x, e.y, false)
        }
        return true
    }

    private fun down(e: MotionEvent) {
        finger = e.getPointerId(0); px = e.x; py = e.y; moved = false; drag = Drag.NONE
        pressed = buttons.firstOrNull { it.box.contains(px, py) }
        if (pressed != null) { invalidate(); return }
        if (!mine) return
        val x = wx(px); val y = wy(py); val c = cue
        if (px < wheel.right + 4 * u && py > wheel.top - 20 * u && py < wheel.bottom + 20 * u) { drag = Drag.WHEEL; ref = py.toDouble() }
        else if (px > bar.left - 4 * u && py > bar.top - 24 * u && py < bar.bottom + 24 * u) { drag = Drag.BAR; ref = py.toDouble() }
        else if (py > wheelLow.top - 5 * u && py < wheelLow.bottom + 7 * u && px > wheelLow.left - 20 * u && px < wheelLow.right + 20 * u) {
            // la linea va sempre dalla parte del dito, sia mirando in su sia in giù
            drag = Drag.LOW; ref = px.toDouble(); lowSign = if (sin(ang) > 0) -1 else 1
        }
        else if (match.hand > 0 && hypot(x - c.x, y - c.y) < 10) { drag = Drag.HAND; hx = c.x - x; hy = c.y - y }
        else {
            val al = along(x, y); val off = abs((x - c.x) * sin(ang) - (y - c.y) * cos(ang))
            if (store.sling && al > -5 && al < 95 && off < 9) { drag = Drag.PULL; ref = al }
            else { drag = Drag.AIM; ref = atan2(y - c.y, x - c.x) }
        }
        invalidate()
    }

    private fun move(x: Float, y: Float) {
        if (drag == Drag.NONE || !mine) return
        val c = cue
        when (drag) {
            Drag.WHEEL -> { ang += (y - ref) / u * .0011; wheelRoll += (y - ref).toFloat(); ref = y.toDouble() }
            Drag.LOW -> { ang += lowSign * (x - ref) / u * .0011; lowRoll += (x - ref).toFloat(); ref = x.toDouble() }
            Drag.BAR -> pow = ((y - ref) / (bar.height() * .82)).coerceIn(0.0, 1.0)
            Drag.PULL -> pow = ((along(wx(x), wy(y)) - ref) / 42).coerceIn(0.0, 1.0)
            Drag.HAND -> {
                val nx = (wx(x) + hx).coerceIn(R, W - R); val ny = (wy(y) + hy).coerceIn(if (match.hand == 1) 150.0 else R, H - R)
                if (Phys.free(match.balls, nx, ny, 0)) { c.x = nx; c.y = ny; stale[0] = true; moved = true }
            }
            Drag.AIM -> {
                if (!moved && hypot(x - px, y - py) < 6 * u) return
                val a = atan2(wy(y) - c.y, wx(x) - c.x)
                if (moved) ang += wrap(a - ref)
                ref = a; moved = true
            }
            Drag.NONE -> {}
        }
        invalidate()
    }

    private fun up(x: Float, y: Float, ok: Boolean) {
        val b = pressed; pressed = null; val d = drag; drag = Drag.NONE; finger = -1
        invalidate()
        if (b != null) { if (ok && b.box.contains(x, y)) act(b.act); return }
        if (!mine) return
        when (d) {
            Drag.AIM -> if (!moved && ok) ang = atan2(wy(y) - cue.y, wx(x) - cue.x)
            Drag.HAND -> if (moved && !match.opening) aimNearest()
            Drag.BAR, Drag.PULL -> if (ok && pow > .04) shoot() else pow = 0.0
            else -> {}
        }
    }

    private fun act(a: Act) {
        when (a) {
            Act.LEAVE -> host.leave()
            Act.OPTIONS -> host.options()
            Act.SPIN -> if (mine) host.spinPad()
            Act.UNDO -> if (mine && undo.isNotEmpty()) { Match.load(undo.removeAt(undo.size - 1))?.let { match = it; stale.fill(true); next() } }
            Act.RACK -> if (mine) { undo.add(match.save()); match.rack(); stale.fill(true); next(true) }
        }
    }

    companion object { private const val FALL = .32 }
}

/** Piccole figure usate in più punti. */
object Draw {
    fun star(x: Float, y: Float, r: Float) = Path().apply {
        for (i in 0..9) { val a = -PI / 2 + i * PI / 5; val k = if (i % 2 == 0) r else r * .46f; val px = x + (cos(a) * k).toFloat(); val py = y + (sin(a) * k).toFloat(); if (i == 0) moveTo(px, py) else lineTo(px, py) }
        close()
    }
    fun back(cv: Canvas, x: Float, y: Float, u: Float, p: Paint) { cv.drawLine(x + 3 * u, y - 7 * u, x - 4 * u, y, p); cv.drawLine(x - 4 * u, y, x + 3 * u, y + 7 * u, p) }
    fun sliders(cv: Canvas, x: Float, y: Float, u: Float, p: Paint) {
        cv.drawLine(x - 9 * u, y - 5 * u, x + .5f * u, y - 5 * u, p); cv.drawLine(x + 7 * u, y - 5 * u, x + 9 * u, y - 5 * u, p); cv.drawCircle(x + 3.5f * u, y - 5 * u, 2.6f * u, p)
        cv.drawLine(x - 9 * u, y + 5 * u, x - 7 * u, y + 5 * u, p); cv.drawLine(x - .5f * u, y + 5 * u, x + 9 * u, y + 5 * u, p); cv.drawCircle(x - 3.5f * u, y + 5 * u, 2.6f * u, p)
    }
}
