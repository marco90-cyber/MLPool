package com.marco90.mlpool

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class EngineTest {
    private fun play(m: Match, p: Plan): Verdict {
        val legal = m.legal(); val s = Shot()
        Phys.strike(m.balls[0], p.ang, p.pow, 0.0, p.top)
        var i = 0
        while (Phys.moving(m.balls)) { Phys.step(m.balls, Phys.pace(m.balls), s); assertTrue("le palle non si fermano", i++ < 20000) }
        for (b in m.balls) if (b.on) assertTrue("palla ${b.n} fuori dal tavolo", b.x in -T..W + T && b.y in -T..H + T)
        return m.judge(s, legal)
    }

    /** La palla colpita parte nella direzione mostrata dalla linea di mira. */
    @Test
    fun mira() {
        val rnd = Random(1)
        repeat(300) {
            val b = listOf(Ball(0, rnd.nextDouble(20.0, 80.0), rnd.nextDouble(120.0, 180.0)), Ball(1, rnd.nextDouble(20.0, 80.0), rnd.nextDouble(30.0, 90.0)))
            val a = atan2(b[1].y - b[0].y, b[1].x - b[0].x) + rnd.nextDouble(-.03, .03)
            val t = Phys.trace(b, b[0].x, b[0].y, a)
            if (t.kind != Trace.BALL || t.cut < .3) return@repeat
            Phys.strike(b[0], a, .5, 0.0, 0.0)
            while (!b[1].moving && Phys.moving(b)) Phys.step(b, Phys.pace(b), Shot())
            val e = atan2(b[1].vy, b[1].vx) - atan2(t.ny, t.nx)
            assertEquals(0.0, atan2(sin(e), cos(e)), .002)
        }
    }

    /** Il computer finisce tutte le partite, e salvare non cambia nulla. */
    @Test
    fun partite() {
        for (mode in listOf(Mode.EIGHT, Mode.NINE)) for (d in 0..2) repeat(6) { g ->
            val rnd = Random(g * 10 + d)
            var m = Match(mode, d); var n = 0
            while (true) {
                assertTrue("partita infinita", n++ < 400)
                if (m.hand > 0 && !m.opening) { m.balls[0].on = false; val p = Ai.place(m, rnd); m.balls[0].x = p[0]; m.balls[0].y = p[1]; m.balls[0].on = true }
                val s = m.save(); m = Match.load(s)!!; assertEquals(s, m.save())
                if (play(m, Ai.plan(m.copy(), rnd)).winner >= 0) break
            }
        }
    }

    /** Ogni sfida si può superare, e le palle non partono sovrapposte. */
    @Test
    fun sfide() {
        val rnd = Random(5)
        for (i in LEVELS.indices) {
            val m = Match(Mode.LEVEL, 2, i)
            for (b in m.balls) assertTrue("sfida ${i + 1}: palla ${b.n} sovrapposta", m.balls.none { it !== b && hypot(it.x - b.x, it.y - b.y) < 2 * R })
            assertTrue("sfida ${i + 1} mai superata", (0 until 60).any { solve(i, rnd) })
        }
    }

    private fun solve(level: Int, rnd: Random): Boolean {
        val m = Match(Mode.LEVEL, 2, level)
        while (m.shots < LEVELS[level].max) {
            var best: Plan? = null
            for (k in Ai.candidates(m.balls, m.legal()).take(8)) for (pow in doubleArrayOf(.3, .42, .55, .7)) for (top in doubleArrayOf(0.0, -.6, .6)) {
                val r = Phys.sim(m.balls, k.ang, pow, 0.0, top); val n = r.shot.pots.size
                if (n == 0 || 0 in r.shot.pots) continue
                val rest = r.balls.filter { it.on && it.n != 0 }.map { it.n }
                val s = n * 1.2 + (if (rest.isEmpty()) 2.0 else Ai.candidates(r.balls, rest).firstOrNull()?.s ?: -.4) + rnd.nextDouble(.4)
                if (best == null || s > best.score) best = Plan(k.ang, pow, top, s)
            }
            // nessuna palla da imbucare subito: un tiro per aprire il gioco
            if (best == null) for (i in 0 until 25) {
                val t = m.balls.filter { it.on && it.n != 0 }.let { it[i % it.size] }; val c = m.balls[0]
                val ang = atan2(t.y - c.y, t.x - c.x) + rnd.nextDouble(-.075, .075); val pow = rnd.nextDouble(.4, .9)
                val r = Phys.sim(m.balls, ang, pow, 0.0, 0.0)
                if (0 in r.shot.pots) continue
                val s = r.shot.pots.size * 2 + (Ai.candidates(r.balls, r.balls.filter { it.on && it.n != 0 }.map { it.n }).firstOrNull()?.s ?: 0.0)
                if (best == null || s > best.score) best = Plan(ang, pow, 0.0, s)
            }
            if (play(m, best ?: return false).cleared) return true
            if (!m.balls[0].on) return false
        }
        return false
    }

    @Test
    fun regole() {
        fun set(vararg on: Int) = Match(Mode.EIGHT, 1).apply { opening = false; group[0] = 1; group[1] = 2; balls.forEach { it.on = it.n in on } }
        fun shot(first: Int, cush: Boolean, vararg p: Int) = Shot().also { it.first = first; it.cush = cush; it.pots.addAll(p.toList()) }
        var m = set(0, 8, 9); assertEquals(listOf(8), m.legal()); assertEquals(0, m.judge(shot(8, true, 8), listOf(8)).winner)
        m = set(0, 8, 9); assertEquals(1, m.judge(shot(8, true, 8, 0), listOf(8)).winner)
        m = set(0, 1, 8, 9); assertEquals(1, m.judge(shot(1, true, 8), listOf(1)).winner)
        m = set(0, 1, 8, 9); assertTrue(m.judge(shot(9, true), listOf(1)).foul); assertEquals(1, m.turn); assertEquals(2, m.hand)
        m = set(0, 1, 8, 9); assertTrue(m.judge(shot(1, false), listOf(1)).foul)
        m = set(0, 1, 8, 9); val v = m.judge(shot(1, true), listOf(1)); assertFalse(v.foul); assertEquals(1, m.turn)
        m = set(0, 1, 2, 8, 9); assertTrue(m.judge(shot(1, false, 1), listOf(1, 2)).keep); assertEquals(0, m.turn)
    }

    /** La palla caduta con la spaccata assegna subito piene o spezzate. */
    @Test
    fun spaccata() {
        fun brk(who: Int, vararg p: Int): Pair<Match, Verdict> {
            val m = Match(Mode.EIGHT, 1); m.turn = who
            m.balls.forEach { if (it.n in p) it.on = false }
            val legal = m.legal()
            return m to m.judge(Shot().also { it.first = legal[0]; it.cush = true; it.pots.addAll(p.toList()) }, legal)
        }
        brk(0, 3).let { (m, v) -> assertEquals(1, m.group[0]); assertEquals(2, m.group[1]); assertEquals(0, m.turn); assertTrue(v.keep); assertEquals("A te le piene", v.text); assertTrue(m.legal().all { it < 8 }) }
        brk(0, 12).let { (m, v) -> assertEquals(2, m.group[0]); assertEquals(1, m.group[1]); assertEquals("A te le spezzate", v.text) }
        brk(0, 10, 4).let { (m, _) -> assertEquals(2, m.group[0]) }
        brk(1, 5).let { (m, v) -> assertEquals(1, m.group[1]); assertEquals(2, m.group[0]); assertEquals(1, m.turn); assertEquals("Al computer le piene", v.text) }
        // bianca in buca: fallo, nessuna assegnazione
        brk(0, 3, 0).let { (m, v) -> assertTrue(v.foul); assertEquals(0, m.group[0]); assertEquals(1, m.turn) }
        // solo la 8: torna sul tavolo e si continua
        brk(0, 8).let { (m, v) -> assertEquals(-1, v.winner); assertTrue(v.keep); assertEquals(0, m.turn); assertEquals(0, m.group[0]); assertTrue(m.balls.first { it.n == 8 }.on) }
        // nessuna palla: tavolo aperto e turno all'altro
        brk(0).let { (m, v) -> assertFalse(v.keep); assertEquals(1, m.turn); assertEquals(0, m.group[0]) }
    }
}
