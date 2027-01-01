package com.marco90.mlpool

import android.content.Context
import android.content.SharedPreferences

/** Monete, acquisti, impostazioni, statistiche e partita in sospeso. */
class Store(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("mlpool", Context.MODE_PRIVATE)
    private fun put(k: String, v: Int) = p.edit().putInt(k, v).apply()

    var coins get() = p.getInt("coins", 300); set(v) = put("coins", v)
    var table get() = p.getInt("table", 0).coerceIn(TABLES.indices); set(v) = put("table", v)
    var cue get() = p.getInt("cue", 0).coerceIn(CUES.indices); set(v) = put("cue", v)
    var diff get() = p.getInt("diff", 0).coerceIn(0, 2); set(v) = put("diff", v)
    /** Tiro a fionda al posto della barra. */
    var sling get() = p.getBoolean("sling", false); set(v) = p.edit().putBoolean("sling", v).apply()
    var sound get() = p.getBoolean("sound", true); set(v) = p.edit().putBoolean("sound", v).apply()
    var buzz get() = p.getBoolean("buzz", true); set(v) = p.edit().putBoolean("buzz", v).apply()
    var name: String get() = p.getString("name", null) ?: "Tu"; set(v) = p.edit().putString("name", v.trim().take(12).ifEmpty { "Tu" }).apply()
    var saved: String? get() = p.getString("saved", null); set(v) = p.edit().putString("saved", v).apply()

    fun ownsTable(i: Int) = TABLES[i].price == 0 || p.getBoolean("t$i", false)
    fun ownsCue(i: Int) = CUES[i].price == 0 || p.getBoolean("c$i", false)
    fun buyTable(i: Int): Boolean = buy("t$i", TABLES[i].price)
    fun buyCue(i: Int): Boolean = buy("c$i", CUES[i].price)
    private fun buy(k: String, price: Int): Boolean {
        if (coins < price) return false
        p.edit().putInt("coins", coins - price).putBoolean(k, true).apply()
        return true
    }

    /* ---- statistiche ---- */

    fun won(m: Mode, d: Int) = p.getInt("v_${m.name}_$d", 0)
    fun lost(m: Mode, d: Int) = p.getInt("p_${m.name}_$d", 0)
    val streak get() = p.getInt("streak", 0)
    val bestStreak get() = p.getInt("bestStreak", 0)
    val bestRun get() = p.getInt("bestRun", 0)
    val potted get() = p.getInt("potted", 0)

    /** Registra una partita finita e restituisce le monete vinte. */
    fun finish(m: Mode, d: Int, win: Boolean): Int {
        val k = "${if (win) "v" else "p"}_${m.name}_$d"
        val s = if (win) streak + 1 else 0
        val prize = if (win) PRIZE[d] else 0
        p.edit().putInt(k, p.getInt(k, 0) + 1).putInt("streak", s).putInt("bestStreak", maxOf(s, bestStreak))
            .putInt("coins", coins + prize).remove("saved").apply()
        return prize
    }

    /** Palle imbucate di fila nello stesso turno. */
    fun run(count: Int) { if (count > bestRun) put("bestRun", count) }
    fun pot(count: Int) { if (count > 0) put("potted", potted + count) }

    fun stars(level: Int) = p.getInt("s$level", 0)
    val allStars get() = LEVELS.indices.sumOf { stars(it) }
    fun open(level: Int) = level == 0 || stars(level - 1) > 0

    /** Registra una sfida superata: 25 monete per ogni stella nuova. */
    fun level(i: Int, stars: Int): Int {
        val old = stars(i)
        if (stars <= old) return 0
        val prize = (stars - old) * 25
        p.edit().putInt("s$i", stars).putInt("coins", coins + prize).apply()
        return prize
    }

    fun clearStats() {
        val e = p.edit()
        for (m in Mode.entries) for (d in 0..2) { e.remove("v_${m.name}_$d"); e.remove("p_${m.name}_$d") }
        for (k in listOf("streak", "bestStreak", "bestRun", "potted")) e.remove(k)
        e.apply()
    }

    companion object { val PRIZE = intArrayOf(100, 250, 500) }
}
