package com.marco90.mlpool

import kotlin.math.*
import kotlin.random.Random

/*
 * Motore di gioco, senza nulla di Android: fisica, regole e computer.
 * Unità di misura: il piano di gioco è 100 x 200, in verticale.
 */

const val W = 100.0
const val H = 200.0
/** Raggio delle palle. */
const val R = 3.3
/** Spessore delle sponde di gomma. */
const val T = 4.6

class Ball(@JvmField val n: Int, @JvmField var x: Double, @JvmField var y: Double) {
    @JvmField var vx = 0.0
    @JvmField var vy = 0.0
    @JvmField var wx = 0.0
    @JvmField var wy = 0.0
    @JvmField var wz = 0.0
    @JvmField var on = true
    /** Orientamento, per disegnare la palla che rotola. All'inizio il numero guarda chi gioca. */
    @JvmField val m = doubleArrayOf(0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0)

    val moving get() = on && (vx != 0.0 || vy != 0.0 || wx != 0.0 || wy != 0.0)

    fun stop() { vx = 0.0; vy = 0.0; wx = 0.0; wy = 0.0; wz = 0.0 }

    fun bare() = Ball(n, x, y).also { it.on = on }

    fun spin(ax: Double, ay: Double, az: Double, dt: Double) {
        val w = sqrt(ax * ax + ay * ay + az * az)
        val a = w * dt
        if (a < 1e-5) return
        val kx = ax / w; val ky = ay / w; val kz = az / w
        val c = cos(a); val s = sin(a)
        for (i in 0..2) {
            val px = m[i]; val py = m[i + 3]; val pz = m[i + 6]
            val d = (kx * px + ky * py + kz * pz) * (1 - c)
            m[i] = px * c + (ky * pz - kz * py) * s + kx * d
            m[i + 3] = py * c + (kz * px - kx * pz) * s + ky * d
            m[i + 6] = pz * c + (kx * py - ky * px) * s + kz * d
        }
    }
}

/** Quello che succede durante un tiro. */
open class Shot {
    /** Prima palla toccata dalla bianca, -1 se nessuna. */
    @JvmField var first = -1
    /** Una palla ha toccato sponda dopo il primo contatto. */
    @JvmField var cush = false
    @JvmField val pots = ArrayList<Int>()
    open fun onBall(v: Double) {}
    open fun onCushion(v: Double) {}
    open fun onPot(b: Ball, pocket: DoubleArray) {}
}

/** Dove va la bianca lungo la linea di mira. */
class Trace(val kind: Int, val x: Double, val y: Double, val d: Double) {
    var n = 0
    var bx = 0.0; var by = 0.0
    var nx = 0.0; var ny = 0.0
    var tx = 0.0; var ty = 0.0
    var cut = 0.0
    companion object { const val NONE = 0; const val BALL = 1; const val WALL = 2; const val POCKET = 3 }
}

object Phys {
    private const val SLIDE = 150.0
    private const val ROLL = 18.0
    private const val VMAX = 980.0
    private const val CC = 9.4
    private const val CK = 5.9
    private const val SM = 7.4
    private const val SK = 1.15

    /** Le sei sponde: spigolo esterno, punta, punta, spigolo esterno. */
    val CUSHIONS: Array<DoubleArray> = arrayOf(
        doubleArrayOf(CC - CK, -T, CC, 0.0, W - CC, 0.0, W - CC + CK, -T),
        doubleArrayOf(W + T, CC - CK, W, CC, W, 100 - SM, W + T, 100 - SM + SK),
        doubleArrayOf(W + T, 100 + SM - SK, W, 100 + SM, W, H - CC, W + T, H - CC + CK),
        doubleArrayOf(W - CC + CK, H + T, W - CC, H, CC, H, CC - CK, H + T),
        doubleArrayOf(-T, H - CC + CK, 0.0, H - CC, 0.0, 100 + SM, -T, 100 + SM - SK),
        doubleArrayOf(-T, 100 - SM + SK, 0.0, 100 - SM, 0.0, CC, -T, CC - CK)
    )
    private val SEG: Array<DoubleArray> = CUSHIONS.flatMap { p -> (0..2).map { i -> p.copyOfRange(i * 2, i * 2 + 4) } }.toTypedArray()

    /** Buche: x, y, raggio. */
    val POCKETS: Array<DoubleArray> = arrayOf(
        doubleArrayOf(-1.6, -1.6, 6.4), doubleArrayOf(101.6, -1.6, 6.4),
        doubleArrayOf(-3.9, 100.0, 5.7), doubleArrayOf(103.9, 100.0, 5.7),
        doubleArrayOf(-1.6, 201.6, 6.4), doubleArrayOf(101.6, 201.6, 6.4)
    )

    fun moving(b: List<Ball>): Boolean { for (p in b) if (p.moving) return true; return false }

    /** Passo di calcolo: mai più di un'unità di strada alla volta. */
    fun pace(b: List<Ball>): Double {
        var m = 1.0
        for (p in b) if (p.on) { val v = p.vx * p.vx + p.vy * p.vy; if (v > m) m = v }
        return min(1.0 / 200, 1 / sqrt(m))
    }

    fun step(b: List<Ball>, dt: Double, ev: Shot) {
        for (p in b) if (p.moving) roll(p, dt)
        for (i in b.indices) {
            val p = b[i]
            if (!p.on) continue
            for (j in i + 1 until b.size) {
                val q = b[j]
                if (!q.on) continue
                val dx = q.x - p.x; val dy = q.y - p.y
                val dd = dx * dx + dy * dy
                if (dd >= 4 * R * R) continue
                if (p.vx == 0.0 && p.vy == 0.0 && q.vx == 0.0 && q.vy == 0.0) continue
                collide(p, q, dx, dy, dd, dt, ev)
            }
        }
        for (p in b) if (p.on && !(p.x > R && p.x < W - R && p.y > R && p.y < H - R)) edge(p, ev)
    }

    /** Attrito: prima la palla striscia, poi rotola. */
    private fun roll(p: Ball, dt: Double) {
        val ux = p.vx - R * p.wy; val uy = p.vy + R * p.wx
        val u = hypot(ux, uy); val g = SLIDE * dt
        if (u > 3.5 * g) {
            val ax = -ux / u * g; val ay = -uy / u * g
            p.vx += ax; p.vy += ay
            p.wx += 2.5 / R * ay; p.wy -= 2.5 / R * ax
        } else {
            p.vx -= ux * 2 / 7; p.vy -= uy * 2 / 7
            val s = hypot(p.vx, p.vy); val d = ROLL * dt
            if (s <= d) { p.stop(); return }
            p.vx *= 1 - d / s; p.vy *= 1 - d / s
            p.wy = p.vx / R; p.wx = -p.vy / R
        }
        val z = 22 * dt
        p.wz = if (abs(p.wz) <= z) 0.0 else p.wz - sign(p.wz) * z
        p.x += p.vx * dt; p.y += p.vy * dt
    }

    private fun collide(p: Ball, q: Ball, dx0: Double, dy0: Double, dd: Double, dt: Double, ev: Shot) {
        val wx = q.vx - p.vx; val wy = q.vy - p.vy
        val bb = dx0 * wx + dy0 * wy
        if (bb < 0) {
            // si torna all'istante esatto del contatto, così il tiro segue la linea di mira
            val a = wx * wx + wy * wy
            val t = min(dt * 1.5, (bb + sqrt(max(0.0, bb * bb - a * (dd - 4 * R * R)))) / a)
            p.x -= p.vx * t; p.y -= p.vy * t; q.x -= q.vx * t; q.y -= q.vy * t
            val dx = q.x - p.x; val dy = q.y - p.y; val d = hypot(dx, dy)
            val nx = dx / d; val ny = dy / d
            val vn = wx * nx + wy * ny; val k = -.985 * vn
            p.vx -= k * nx; p.vy -= k * ny; q.vx += k * nx; q.vy += k * ny
            p.x += p.vx * t; p.y += p.vy * t; q.x += q.vx * t; q.y += q.vy * t
            if (ev.first < 0 && p.n == 0) ev.first = q.n
            ev.onBall(-vn)
        } else {
            val d = if (dd > 0) sqrt(dd) else 1.0
            val o = (2 * R - d) / 2 + 1e-4
            p.x -= dx0 / d * o; p.y -= dy0 / d * o; q.x += dx0 / d * o; q.y += dy0 / d * o
        }
    }

    private fun edge(p: Ball, ev: Shot) {
        var sunk: DoubleArray? = null
        for (k in POCKETS) if (hypot(p.x - k[0], p.y - k[1]) < k[2]) sunk = k
        if (sunk == null && (p.x < -T || p.x > W + T || p.y < -T || p.y > H + T))
            sunk = POCKETS.minByOrNull { hypot(p.x - it[0], p.y - it[1]) }
        if (sunk != null) {
            p.on = false
            ev.pots.add(p.n)
            ev.onPot(p, sunk)
            p.stop()
            return
        }
        for (s in SEG) {
            val ex = s[2] - s[0]; val ey = s[3] - s[1]
            val t = (((p.x - s[0]) * ex + (p.y - s[1]) * ey) / (ex * ex + ey * ey)).coerceIn(0.0, 1.0)
            val dx = p.x - s[0] - ex * t; val dy = p.y - s[1] - ey * t; val d = hypot(dx, dy)
            if (d >= R || d < 1e-6) continue
            val nx = dx / d; val ny = dy / d; val vn = p.vx * nx + p.vy * ny
            p.x += nx * (R - d); p.y += ny * (R - d)
            if (vn >= 0) continue
            val tx = -ny; val ty = nx; val e = .8
            val slip = p.vx * tx + p.vy * ty - R * p.wz; val lim = .2 * (1 + e) * -vn
            val dv = -(slip * 2 / 7).coerceIn(-lim, lim)
            p.vx += -(1 + e) * vn * nx + dv * tx; p.vy += -(1 + e) * vn * ny + dv * ty
            p.wz -= 2.5 / R * dv
            // il rotolamento verso la sponda in parte si inverte
            val rn = R * p.wy * nx - R * p.wx * ny
            p.wy += -1.55 * rn * nx / R; p.wx -= -1.55 * rn * ny / R
            if (ev.first >= 0) ev.cush = true
            ev.onCushion(-vn)
        }
    }

    fun strike(c: Ball, ang: Double, pow: Double, side: Double, top: Double) {
        val v = VMAX * (.035 + .965 * pow * pow)
        val f = 2.5 * top * .55
        c.vx = v * cos(ang); c.vy = v * sin(ang)
        c.wy = f * c.vx / R; c.wx = -f * c.vy / R
        c.wz = -2.5 * side * .5 * v / R
    }

    class Result(val balls: List<Ball>, val shot: Shot)

    /** Prova un tiro senza toccare il tavolo vero. */
    fun sim(b0: List<Ball>, ang: Double, pow: Double, side: Double, top: Double): Result {
        val b = b0.map { it.bare() }
        val ev = Shot()
        strike(b[0], ang, pow, side, top)
        var i = 0
        while (i++ < 9000 && moving(b)) step(b, pace(b), ev)
        return Result(b, ev)
    }

    fun trace(b: List<Ball>, x: Double, y: Double, ang: Double): Trace {
        val dx = cos(ang); val dy = sin(ang)
        var best = 1e9; var hit: Ball? = null
        for (p in b) {
            if (!p.on || p.n == 0) continue
            val rx = p.x - x; val ry = p.y - y; val t = rx * dx + ry * dy
            if (t <= 0) continue
            val h = rx * rx + ry * ry - t * t
            if (h >= 4 * R * R) continue
            val d = t - sqrt(4 * R * R - h)
            if (d < best && d > -R) { best = d; hit = p }
        }
        var t = 0.0
        val end = min(best, 330.0)
        while (t < end) {
            val px = x + dx * t; val py = y + dy * t
            if (!(px > R && px < W - R && py > R && py < H - R)) {
                for (k in POCKETS) if (hypot(px - k[0], py - k[1]) < k[2]) return Trace(Trace.POCKET, px, py, t)
                for (s in SEG) {
                    val ex = s[2] - s[0]; val ey = s[3] - s[1]
                    val q = (((px - s[0]) * ex + (py - s[1]) * ey) / (ex * ex + ey * ey)).coerceIn(0.0, 1.0)
                    val ox = px - s[0] - ex * q; val oy = py - s[1] - ey * q; val d = hypot(ox, oy)
                    val nx = ox / d; val ny = oy / d; val vn = dx * nx + dy * ny
                    if (d < R && vn < 0) return Trace(Trace.WALL, px, py, t).apply { tx = dx - 2 * vn * nx; ty = dy - 2 * vn * ny }
                }
            }
            t += .5
        }
        val p = hit ?: return Trace(Trace.NONE, x + dx * 300, y + dy * 300, 300.0)
        val gx = x + dx * best; val gy = y + dy * best
        return Trace(Trace.BALL, gx, gy, best).apply {
            n = p.n; bx = p.x; by = p.y
            nx = (p.x - gx) / (2 * R); ny = (p.y - gy) / (2 * R)
            cut = dx * nx + dy * ny
            tx = dx - cut * nx; ty = dy - cut * ny
        }
    }

    fun free(b: List<Ball>, x: Double, y: Double, skip: Int) =
        x >= R && x <= W - R && y >= R && y <= H - R &&
            b.none { it.on && it.n != skip && hypot(it.x - x, it.y - y) < 2 * R + .05 }
}

enum class Mode(val title: String) { EIGHT("Palla 8"), NINE("Palla 9"), FREE("Allenamento"), LEVEL("Sfide a colpi") }

/** Esito di un tiro secondo le regole. */
class Verdict(val text: String = "", val foul: Boolean = false, val keep: Boolean = false, val winner: Int = -1, val cleared: Boolean = false)

class Match(val mode: Mode, val diff: Int, val level: Int = 0) {
    var balls: List<Ball> = emptyList()
    /** 0 chi gioca, 1 il computer. */
    var turn = 0
    /** Gruppo di ciascuno: 0 da decidere, 1 piene, 2 spezzate. */
    val group = intArrayOf(0, 0)
    var opening = true
    /** Bianca in mano: 0 no, 1 dietro la linea di partenza, 2 dove si vuole. */
    var hand = 1
    var shots = 0

    val solo get() = mode == Mode.FREE || mode == Mode.LEVEL

    init { if (mode == Mode.LEVEL) setLevel() else rack() }

    fun copy(): Match = Match(mode, diff, level).also {
        it.balls = balls.map { b -> b.bare() }
        it.turn = turn; it.group[0] = group[0]; it.group[1] = group[1]
        it.opening = opening; it.hand = hand; it.shots = shots
    }

    private fun setLevel() {
        val l = LEVELS[level]
        balls = listOf(Ball(0, l.cueX, l.cueY)) + l.balls.indices.step(2).map { i -> Ball(i / 2 + 1, l.balls[i], l.balls[i + 1]) }
        tilt(); opening = false; hand = 0
    }

    fun rack(rnd: Random = Random.Default) {
        val out = arrayListOf(Ball(0, 50.0, 152.0))
        val g = 2 * R + .03
        fun put(n: Int, row: Int, j: Int, count: Int) {
            out.add(Ball(n, 50 + (j - (count - 1) / 2.0) * g + rnd.nextDouble(-.01, .01), 50 - row * g * .8661 + rnd.nextDouble(-.01, .01)))
        }
        if (mode == Mode.NINE) {
            val o = ArrayDeque((2..8).shuffled(rnd))
            listOf(1, 2, 3, 2, 1).forEachIndexed { r, c ->
                for (j in 0 until c) put(if (r == 0) 1 else if (r == 2 && j == 1) 9 else o.removeFirst(), r, j, c)
            }
        } else {
            val full = ArrayDeque((1..7).shuffled(rnd)); val half = ArrayDeque((9..15).shuffled(rnd))
            val ends = listOf(full.removeFirst(), half.removeFirst()).shuffled(rnd)
            val o = ArrayDeque((full + half).shuffled(rnd))
            for (r in 0..4) for (j in 0..r)
                put(if (r == 2 && j == 1) 8 else if (r == 4 && j == 0) ends[0] else if (r == 4 && j == 4) ends[1] else o.removeFirst(), r, j, r + 1)
        }
        balls = out
        tilt(rnd)
        opening = true; hand = 1
    }

    private fun tilt(rnd: Random = Random.Default) {
        for (b in balls) b.spin(rnd.nextDouble(-1.0, 1.0), rnd.nextDouble(-1.0, 1.0), rnd.nextDouble(-1.5, 1.5), .75)
    }

    fun kind(n: Int) = if (n < 8) 1 else if (n > 8) 2 else 0

    /** Palle che si possono toccare per prime. */
    fun legal(who: Int = turn, b: List<Ball> = balls): List<Int> {
        val on = b.filter { it.on && it.n != 0 }.map { it.n }
        if (mode == Mode.NINE) return if (on.isEmpty()) on else listOf(on.min())
        if (solo || opening) return on
        val g = group[who]
        if (g == 0) return on.filter { it != 8 }.ifEmpty { on }
        return on.filter { kind(it) == g }.ifEmpty { listOf(8) }
    }

    private fun respot(n: Int) {
        val p = balls.first { it.n == n }
        p.on = false
        var y = 50.0
        while (!Phys.free(balls, 50.0, y, n) && y > R + 1) y -= .5
        p.x = 50.0; p.y = y; p.stop(); p.on = true
    }

    private fun lose(reason: String) = Verdict(reason, winner = 1 - turn)

    /** Applica le regole a fine tiro. [first] sono le palle che erano valide prima del tiro. */
    fun judge(ev: Shot, first: List<Int>): Verdict {
        val me = turn; val other = 1 - me
        val cue = 0 in ev.pots; val obj = ev.pots.filter { it != 0 }; val brk = opening
        opening = false
        hand = if (cue) 2 else 0
        shots++
        if (solo) return Verdict(if (cue) "Bianca in buca: rimettila dove vuoi" else "", keep = true, cleared = balls.none { it.on && it.n != 0 })
        val foul = when {
            cue -> "bianca in buca"
            ev.first < 0 -> "nessuna palla toccata"
            ev.first !in first -> "toccata prima la palla sbagliata"
            !ev.cush && obj.isEmpty() -> "nessuna sponda dopo il contatto"
            else -> ""
        }
        val key = if (mode == Mode.NINE) 9 else 8
        if (key in obj) {
            if (if (key == 8) brk else foul != "") respot(key)
            else if (key == 9) return Verdict("La 9 è in buca", winner = me)
            else if (foul != "") return lose("La 8 in buca con un fallo")
            else if (8 !in first) return lose("La 8 in buca troppo presto")
            else return Verdict("La 8 è in buca", winner = me)
        }
        if (foul != "") { turn = other; hand = 2; return Verdict("Fallo: $foul", foul = true) }
        val good = obj.filter { it != key }
        // vale anche per la spaccata: se cadono piene e spezzate insieme, decide la prima entrata
        if (mode == Mode.EIGHT && group[me] == 0 && good.isNotEmpty()) {
            group[me] = kind(good[0]); group[other] = 3 - group[me]
            return Verdict((if (me == 0) "A te le " else "Al computer le ") + if (group[me] == 1) "piene" else "spezzate", keep = true)
        }
        if (brk && key == 8 && 8 in obj) return Verdict("La 8 torna sul tavolo", keep = true)
        val keep = if (mode == Mode.NINE || group[me] == 0) good.isNotEmpty() else good.any { kind(it) == group[me] }
        if (!keep) turn = other
        return Verdict(keep = keep)
    }

    /* ---- salvataggio della partita ---- */

    fun save(): String = buildString {
        append(mode.name).append('|').append(diff).append('|').append(level).append('|').append(turn).append('|')
        append(group[0]).append('|').append(group[1]).append('|').append(if (opening) 1 else 0).append('|').append(hand).append('|').append(shots)
        for (b in balls) append('|').append(b.n).append(',').append(b.x).append(',').append(b.y).append(',').append(if (b.on) 1 else 0)
    }

    companion object {
        fun load(s: String?): Match? = try {
            val p = s!!.split('|')
            Match(Mode.valueOf(p[0]), p[1].toInt(), p[2].toInt()).also { m ->
                m.turn = p[3].toInt(); m.group[0] = p[4].toInt(); m.group[1] = p[5].toInt()
                m.opening = p[6] == "1"; m.hand = p[7].toInt(); m.shots = p[8].toInt()
                m.balls = p.drop(9).map { t -> val v = t.split(','); Ball(v[0].toInt(), v[1].toDouble(), v[2].toDouble()).also { b -> b.on = v[3] == "1" } }
                check(m.balls.isNotEmpty() && m.balls[0].n == 0)
                m.tilt()
            }
        } catch (e: Exception) { null }
    }
}

class Plan(val ang: Double, val pow: Double, val top: Double, val score: Double = 0.0)

/** Il computer: prova i tiri con la stessa fisica del gioco, poi sbaglia un po' secondo la difficoltà. */
object Ai {
    val NAMES = listOf("Facile", "Medio", "Difficile")
    private val NOISE = doubleArrayOf(.029, .0085, .0018)

    class Cand(val n: Int, val ang: Double, val s: Double)

    private fun gauss(r: Random) = sqrt(-2 * ln(1 - r.nextDouble())) * cos(2 * PI * r.nextDouble())

    private fun blocked(b: List<Ball>, x0: Double, y0: Double, x1: Double, y1: Double, skip: Int): Boolean {
        val dx = x1 - x0; val dy = y1 - y0; val l = dx * dx + dy * dy
        for (p in b) {
            if (!p.on || p.n == skip || p.n == 0) continue
            val t = (((p.x - x0) * dx + (p.y - y0) * dy) / l).coerceIn(0.0, 1.0)
            if (hypot(p.x - x0 - dx * t, p.y - y0 - dy * t) < 2 * R - .05) return true
        }
        return false
    }

    /** Tiri diretti possibili, dal più facile al più difficile. */
    fun candidates(b: List<Ball>, legal: List<Int>): List<Cand> {
        val c = b[0]
        val out = ArrayList<Cand>()
        for (n in legal) {
            val t = b.firstOrNull { it.n == n && it.on } ?: continue
            for ((i, k) in Phys.POCKETS.withIndex()) {
                val side = i == 2 || i == 3; val left = k[0] < 50; val up = k[1] < 100
                val ax = if (side) (if (left) -.5 else 100.5) else if (left) (if (t.x < 12) 3.5 else 1.4) else if (t.x > 88) 96.5 else 98.6
                val ay = if (side) 100.0 else if (up) (if (t.y < 12) 3.5 else 1.4) else if (t.y > 188) 196.5 else 198.6
                val d = max(hypot(ax - t.x, ay - t.y), 1e-6)
                val dx = (ax - t.x) / d; val dy = (ay - t.y) / d
                if (side && abs(dx) < .52) continue
                val gx = t.x - dx * 2 * R; val gy = t.y - dy * 2 * R
                if (gx < R - .2 || gx > W - R + .2 || gy < R - .2 || gy > H - R + .2) continue
                val qx = gx - c.x; val qy = gy - c.y; val q = max(hypot(qx, qy), 1e-6)
                val cos = (qx * dx + qy * dy) / q
                if (cos < .22 || blocked(b, t.x, t.y, ax, ay, n) || blocked(b, c.x, c.y, gx, gy, n)) continue
                out.add(Cand(n, atan2(qy, qx), cos / (1 + d * (.5 + q / 90) / 75)))
            }
        }
        out.sortByDescending { it.s }
        return out
    }

    /** Dove mettere la bianca quando è in mano al computer. */
    fun place(m: Match, rnd: Random = Random.Default): DoubleArray {
        var best: DoubleArray? = null; var bd = 1e9
        for (n in m.legal()) {
            val t = m.balls.first { it.n == n }
            for ((i, k) in Phys.POCKETS.withIndex()) {
                val side = i == 2 || i == 3
                val ax = if (k[0] < 50) (if (side) -.5 else 1.4) else if (side) 100.5 else 98.6
                val ay = if (side) 100.0 else if (k[1] < 100) 1.4 else 198.6
                val d = max(hypot(ax - t.x, ay - t.y), 1e-6); val dx = (ax - t.x) / d; val dy = (ay - t.y) / d
                if (d >= bd || (side && abs(dx) < .6) || blocked(m.balls, t.x, t.y, ax, ay, n)) continue
                search@ for (g in doubleArrayOf(20.0, 28.0, 14.0)) for (a in doubleArrayOf(.18, -.18, .45, -.45)) {
                    val x = t.x - (dx * cos(a) - dy * sin(a)) * g; val y = t.y - (dx * sin(a) + dy * cos(a)) * g
                    if (!Phys.free(m.balls, x, y, 0) || blocked(m.balls, x, y, t.x - dx * 2 * R, t.y - dy * 2 * R, n)) continue
                    best = doubleArrayOf(x, y); bd = d
                    break@search
                }
            }
        }
        best?.let { return it }
        repeat(400) {
            val x = rnd.nextDouble(R, W - R); val y = rnd.nextDouble(R, H - R)
            if (Phys.free(m.balls, x, y, 0)) return doubleArrayOf(x, y)
        }
        return doubleArrayOf(50.0, 150.0)
    }

    fun plan(m: Match, rnd: Random = Random.Default): Plan {
        if (m.opening) return Plan(-PI / 2 + rnd.nextDouble(-.02, .02), .96, 0.0)
        val p = think(m, rnd)
        return Plan(p.ang + gauss(rnd) * NOISE[m.diff], (p.pow * (1 + gauss(rnd) * .04)).coerceIn(.1, 1.0), p.top)
    }

    private fun tooSoon(m: Match, ev: Shot, legal: List<Int>) = m.mode == Mode.EIGHT && 8 in ev.pots && 8 !in legal

    private fun think(m: Match, rnd: Random): Plan {
        val legal = m.legal(); val b = m.balls; val c = b[0]
        var best: Plan? = null
        val hard = m.diff == 2
        for (k in candidates(b, legal).take(intArrayOf(3, 5, 8)[m.diff])) {
            for (pow in if (hard) doubleArrayOf(.3, .45, .62) else doubleArrayOf(.4, .58))
                for (top in if (hard) doubleArrayOf(0.0, -.5, .4) else doubleArrayOf(0.0)) {
                    val r = Phys.sim(b, k.ang, pow, 0.0, top); val ev = r.shot
                    if (k.n !in ev.pots || 0 in ev.pots || ev.first !in legal || tooSoon(m, ev, legal)) continue
                    var s = k.s
                    if (m.diff > 0) {
                        // quanto è comodo il tiro dopo
                        val g = if (m.mode == Mode.EIGHT && m.group[m.turn] == 0) r.balls.filter { it.on && m.kind(it.n) == m.kind(k.n) && it.n != 0 }.map { it.n }
                        else m.legal(m.turn, r.balls)
                        s += (candidates(r.balls, g).firstOrNull()?.s ?: 0.0) * .8
                    }
                    if (best == null || s > best.score) best = Plan(k.ang, pow, top, s)
                }
            if (best != null && !hard) break
        }
        best?.let { return it }
        // nessuna palla da imbucare: almeno un tiro regolare
        repeat(70) { i ->
            val n = legal[rnd.nextInt(legal.size)]; val t = b.first { it.n == n }
            val ang = if (i < 35) atan2(t.y - c.y, t.x - c.x) + gauss(rnd) * .05 else rnd.nextDouble(2 * PI)
            val pow = rnd.nextDouble(.35, .65)
            val ev = Phys.sim(b, ang, pow, 0.0, 0.0).shot
            if (ev.first in legal && 0 !in ev.pots && (ev.cush || ev.pots.isNotEmpty()) && !tooSoon(m, ev, legal)) return Plan(ang, pow, 0.0)
        }
        val t = b.first { it.n == legal[0] }
        return Plan(atan2(t.y - c.y, t.x - c.x), .45, 0.0)
    }
}
