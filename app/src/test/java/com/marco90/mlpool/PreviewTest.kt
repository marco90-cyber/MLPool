package com.marco90.mlpool

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Apre l'app vera, la usa e salva le schermate come immagini. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h880dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreviewTest {
    private fun pass(ms: Long = 50) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun prefs() = RuntimeEnvironment.getApplication().getSharedPreferences("mlpool", 0)
    private fun app(): MainActivity { MainActivity.SYNC = true; return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { pass() } }
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun MainActivity.content() = findViewById<ViewGroup>(android.R.id.content)
    private fun MainActivity.tap(name: String) { all(content()).last { it.contentDescription?.toString() == name && it.hasOnClickListeners() }.performClick(); pass(); game?.pause() }
    private fun MainActivity.shot(): Bitmap { val v = content(); return Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) } }

    private fun sheet(shots: List<Bitmap>, name: String) {
        val k = .62f; val b = Bitmap.createBitmap(shots.sumOf { (it.width * k).toInt() + 8 }, (shots.maxOf { it.height } * k).toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); var x = 0f
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        for (s in shots) { cv.drawBitmap(s, null, RectF(x, 0f, x + s.width * k, s.height * k), p); x += (s.width * k).toInt() + 8 }
        File("build").mkdirs(); File("build/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun GameView.touch(x: Float, y: Float, x1: Float, y1: Float, lift: Boolean = true) {
        val t = SystemClock.uptimeMillis()
        fun send(a: Int, px: Float, py: Float) { val e = MotionEvent.obtain(t, t, a, px, py, 0); dispatchTouchEvent(e); e.recycle() }
        send(MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..5) send(MotionEvent.ACTION_MOVE, x + (x1 - x) * i / 5, y + (y1 - y) * i / 5)
        if (lift) send(MotionEvent.ACTION_UP, x1, y1)
    }
    private fun GameView.until(max: Int = 4000, stop: () -> Boolean) { var i = 0; while (!stop()) { tick(1 / 60.0); assertTrue("fermo in $phase", i++ < max) } }

    @Test
    fun menu() {
        prefs().edit().clear().putInt("coins", 1240).putBoolean("t2", true).putInt("s0", 3).putInt("s1", 2).putInt("s2", 1).putInt("v_EIGHT_0", 7).putInt("p_EIGHT_0", 3).putInt("bestStreak", 4).putInt("bestRun", 5).putInt("potted", 86).commit()
        val a = app(); val s = mutableListOf(a.shot())
        a.tap("Palla 8"); s += a.shot(); a.onBackPressed(); pass()
        a.tap("Sfide a colpi"); s += a.shot(); a.onBackPressed(); pass()
        a.tap("Negozio"); s += a.shot(); a.tap("Tavolo Ametista"); s += a.shot(); a.onBackPressed(); a.onBackPressed(); pass()
        sheet(s, "1_menu"); s.clear()
        a.tap("Statistiche"); s += a.shot(); a.onBackPressed(); pass()
        a.tap("Impostazioni"); s += a.shot(); a.tap("Regole"); s += a.shot(); a.tap("Ho capito"); a.tap("Il tuo nome"); s += a.shot(); a.onBackPressed(); pass()
        a.tap("Negozio"); a.tap("Tavolo Oceano"); assertEquals(2, a.store.table); a.onBackPressed(); pass(); s += a.shot()
        sheet(s, "2_menu")
    }

    /** Una partita vera col dito: spaccata con la barra, turno del computer, fionda. */
    @Test
    fun partita() {
        prefs().edit().clear().putString("name", "Marco").putInt("diff", 0).commit()
        val a = app(); val s = ArrayList<Bitmap>()
        a.tap("Palla 8"); a.tap("Facile")
        val g = a.game!!; g.pause(); val w = g.width.toFloat(); val h = g.height.toFloat()
        s += a.shot()
        g.touch(w * .955f, h * .4f, w * .955f, h * .8f, false); assertTrue("barra ferma", g.pow > .8); s += a.shot()
        g.touch(w * .955f, h * .4f, w * .955f, h * .85f); assertEquals(GameView.Phase.HIT, g.phase)
        repeat(45) { g.tick(1 / 60.0) }; s += a.shot()
        g.until { g.phase == GameView.Phase.AIM || g.phase == GameView.Phase.TURN && g.pow > .2 }; s += a.shot()
        g.until(60000) { g.phase == GameView.Phase.AIM || g.phase == GameView.Phase.OVER }; s += a.shot()
        sheet(s, "3_partita"); s.clear()
        assertNotNull(a.store.saved)
        // uscita e ripresa
        if (g.phase == GameView.Phase.AIM) {
            a.onBackPressed(); pass(); s += a.shot(); a.tap("Esci"); s += a.shot(); a.tap("Riprendi la partita"); assertNotNull(a.game)
        }
        val m = Match(Mode.EIGHT, 1); m.opening = false; m.hand = 0; m.group[0] = 1; m.group[1] = 2
        m.balls.forEach { it.on = it.n in listOf(0, 3, 5, 8, 9, 12) }
        listOf(0 to (60.0 to 140.0), 3 to (30.0 to 62.0), 5 to (88.0 to 40.0), 8 to (50.0 to 30.0), 9 to (20.0 to 120.0), 12 to (75.0 to 90.0)).forEach { (n, p) -> m.balls.first { it.n == n }.let { it.x = p.first; it.y = p.second } }
        a.store.sling = true; a.play(m); pass(); a.game!!.pause(); val f = a.game!!
        val c = { x: Double, y: Double -> val sc = f.javaClass.getDeclaredField("sc").apply { isAccessible = true }.getFloat(f); val ox = f.javaClass.getDeclaredField("ox").apply { isAccessible = true }.getFloat(f); val oy = f.javaClass.getDeclaredField("oy").apply { isAccessible = true }.getFloat(f); (ox + (x + 11) * sc).toFloat() to (oy + (y + 11) * sc).toFloat() }
        val ca = Math.cos(f.ang); val sa = Math.sin(f.ang); val p0 = c(60 - ca * 6, 140 - sa * 6); val p1 = c(60 - ca * 32, 140 - sa * 32)
        f.touch(p0.first, p0.second, p1.first, p1.second, false); assertTrue("fionda ferma ${f.pow}", f.pow > .4); s += a.shot()
        f.touch(p0.first, p0.second, p1.first, p1.second); assertEquals(GameView.Phase.HIT, f.phase)
        f.until(60000) { f.phase == GameView.Phase.AIM || f.phase == GameView.Phase.OVER }
        f.setSpin(.3, -.6)
        if (f.phase == GameView.Phase.AIM) { a.spinPad(); pass(); s += a.shot() }
        a.store.sling = false
        sheet(s, "4_partita")
    }

    @Test
    fun altre() {
        prefs().edit().clear().putInt("table", 2).putBoolean("t2", true).putBoolean("c5", true).putInt("cue", 5).putInt("s0", 3).commit()
        val a = app(); val s = ArrayList<Bitmap>()
        a.tap("Palla 9"); a.tap("Difficile"); s += a.shot()
        a.play(Match(Mode.LEVEL, 0, 12)); pass(); s += a.shot()
        a.play(Match(Mode.FREE, 0)); pass(); a.game!!.pause(); a.game!!.let { it.pow = .9; it.shoot(); it.until { it.phase == GameView.Phase.AIM } }; s += a.shot()
        a.play(Match(Mode.LEVEL, 0, 0)); pass(); a.game!!.pause(); a.over(true, "Tiri usati: 2", 3); pass(); s += a.shot()
        a.play(Match(Mode.EIGHT, 1)); pass(); a.game!!.pause(); a.over(true, "La 8 è in buca", 0); pass(); s += a.shot()
        sheet(s, "5_altre")
    }

    @Test
    fun icona() {
        val a = app(); val d = a.getDrawable(a.resources.getIdentifier("ic_launcher", "mipmap", a.packageName)) as android.graphics.drawable.AdaptiveIconDrawable
        val b = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(0xFFDDDDDD.toInt())
        cv.save(); cv.clipPath(android.graphics.Path().apply { addRoundRect(RectF(20f, 20f, 280f, 280f), 70f, 70f, android.graphics.Path.Direction.CW) })
        for (l in listOf(d.background, d.foreground)) { l.setBounds(-45, -45, 345, 345); l.draw(cv) }
        cv.restore(); cv.drawCircle(450f, 150f, 130f, android.graphics.Paint().apply { color = 0xFF333333.toInt() })
        a.getDrawable(a.resources.getIdentifier("ic_mono", "drawable", a.packageName))!!.let { it.setBounds(255, -45, 645, 345); it.draw(cv) }
        File("build").mkdirs(); File("build/8_icona.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** La rotella sotto il tavolo sposta la linea dalla parte del dito. */
    @Test
    fun rotella() {
        prefs().edit().clear().commit()
        val a = app(); a.play(Match(Mode.FREE, 0)); pass(); val g = a.game!!
        val r = g.javaClass.getDeclaredField("wheelLow").apply { isAccessible = true }.get(g) as RectF
        assertTrue("rotella fuori schermo $r", r.left > 0 && r.right < g.width && r.bottom < g.height)
        for (from in listOf(-Math.PI / 2, Math.PI / 2)) for (way in listOf(1, -1)) {
            g.ang = from; g.touch(r.centerX(), r.centerY(), r.centerX() + way * 100, r.centerY())
            assertEquals(way, Math.signum(Math.cos(g.ang)).toInt()); assertTrue(Math.abs(g.ang - from) in .01.. .1); assertEquals(0.0, g.pow, 0.0)
        }
    }

    /** Schermi diversi: telefono piccolo e tablet. */
    @Test
    @Config(qualifiers = "w360dp-h616dp-xhdpi")
    fun piccolo() { prefs().edit().clear().commit(); val a = app(); val s = mutableListOf(a.shot()); a.tap("Palla 8"); s += a.shot(); a.tap("Medio"); s += a.shot(); sheet(s, "6_piccolo") }

    @Test
    @Config(qualifiers = "w800dp-h1220dp-hdpi")
    fun tablet() { prefs().edit().clear().commit(); val a = app(); val s = mutableListOf(a.shot()); a.tap("Palla 8"); a.tap("Medio"); s += a.shot(); a.onBackPressed(); pass(); a.tap("Esci"); a.tap("Negozio"); s += a.shot(); sheet(s, "7_tablet") }
}
