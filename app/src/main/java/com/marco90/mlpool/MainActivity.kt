package com.marco90.mlpool

import android.app.Activity
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.math.min

class MainActivity : Activity(), GameView.Host {
    enum class Screen { HOME, GAME, SHOP, LEVELS, STATS }

    lateinit var store: Store
        private set
    private lateinit var sfx: Sfx
    private lateinit var root: FrameLayout
    var screen = Screen.HOME
        private set
    var game: GameView? = null
        private set
    private var sheet: FrameLayout? = null
    /** Riquadro che si chiude solo con una scelta (fine partita). */
    private var fixed = false
    private var visible = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Fonts.load(this)
        store = Store(this)
        sfx = Sfx(this, store)
        root = FrameLayout(this).apply { setBackgroundColor(Col.GROUND) }
        setContentView(root)
        home()
    }

    override fun onResume() { super.onResume(); visible = true; if (sheet == null) game?.resume() }
    override fun onPause() { visible = false; game?.pause(); super.onPause() }
    override fun onDestroy() { sfx.release(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            sheet != null -> if (fixed) { closeSheet(); home() } else closeSheet()
            screen == Screen.GAME -> leave()
            screen != Screen.HOME -> home()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    /* ---------- passaggi ---------- */

    private fun show(s: Screen, v: View, bar: Int = Col.GROUND) {
        closeSheet(false)
        if (s != Screen.GAME) { game?.pause(); game = null }
        screen = s
        @Suppress("DEPRECATION")
        window.statusBarColor = bar
        root.removeAllViews()
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        fast(s == Screen.GAME)
        if (!SYNC) { v.alpha = 0f; v.animate().alpha(1f).setDuration(160).start() }
    }

    /** Durante la partita si chiede allo schermo la frequenza più alta. */
    private fun fast(on: Boolean) {
        @Suppress("DEPRECATION")
        val d = windowManager.defaultDisplay ?: return
        val now = d.mode
        val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate }
        window.attributes = window.attributes.apply { preferredDisplayModeId = if (on && best != null) best.modeId else 0 }
    }

    private fun openSheet(lock: Boolean = false, build: LinearLayout.() -> Unit): Unit {
        val fresh = sheet == null
        closeSheet(false)
        fixed = lock
        game?.pause()
        val body = Ui.column(this) { setPadding(dp(18), dp(20), dp(18), dp(20)); build() }
        val panel = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; isClickable = true
            background = android.graphics.drawable.GradientDrawable().apply { setColor(Col.PANEL); val r = dp(22).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
            addView(body)
        }
        val veil = FrameLayout(this).apply {
            setBackgroundColor(0xB80B0607.toInt()); isClickable = true
            setOnClickListener { if (!lock) closeSheet() }
            addView(panel, FrameLayout.LayoutParams(min(resources.displayMetrics.widthPixels, dp(560)), -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }
        sheet = veil
        root.addView(veil, FrameLayout.LayoutParams(-1, -1))
        if (fresh && !SYNC) {
            veil.alpha = 0f; veil.animate().alpha(1f).setDuration(140).start()
            panel.translationY = dp(200).toFloat(); panel.animate().translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    private fun closeSheet(resume: Boolean = true) {
        sheet?.let { root.removeView(it) }
        sheet = null; fixed = false
        if (resume && visible) game?.resume()
    }

    private fun LinearLayout.title(s: String) = line(Ui.text(context, s, 28f, face = Fonts.black))
    private fun LinearLayout.note(s: String, top: Int = dp(6)) = line(Ui.text(context, s, 16f, Col.SOFT, Fonts.medium), -2, top)
    private fun LinearLayout.main(s: String, top: Int = dp(16), go: () -> Unit) = line(Ui.button(context, s).apply { setOnClickListener { go() } }, dp(56), top)
    private fun LinearLayout.quiet(s: String, go: () -> Unit) = line(Ui.text(context, s, 18f, Col.SOFT).apply {
        gravity = Gravity.CENTER; contentDescription = s; background = Ui.cell(context, false); setOnClickListener { go() }
    }, dp(48), dp(6))

    /** Riga da toccare: titolo, spiegazione e qualcosa a destra. */
    private fun LinearLayout.choice(name: String, sub: String, chosen: Boolean, end: View?, go: () -> Unit) = line(Ui.row(context) {
        background = Ui.cell(context, chosen, Col.PANEL2); setPadding(dp(15), dp(10), dp(15), dp(10)); minimumHeight = dp(60)
        contentDescription = name
        side(Ui.column(context) {
            line(Ui.text(context, name, 20f)); if (sub != "") line(Ui.text(context, sub, 16f, Col.SOFT, Fonts.medium), -2, dp(4))
        })
        end?.let { side(it, -2, -2, dp(10)) }
        setOnClickListener { go() }
    }, -2, dp(9))

    private fun prize(n: Int, won: Boolean = false) = Ui.row(this) { side(CoinsView.coin(context), dp(18), dp(18)); side(Ui.text(context, if (won) "+$n monete" else n.toString(), 19f), -2, -2, dp(7)) }

    /* ---------- menu ---------- */

    private fun home() {
        val look = TABLES[store.table]
        val saved = Match.load(store.saved)
        val tall = resources.displayMetrics.run { heightPixels / density }
        val k = (tall / 800f).coerceIn(.78f, 1.06f)
        fun s(v: Int) = dp(v * k)
        fun LinearLayout.tile(ball: Int, name: String, sub: String, light: Boolean, end: View? = null, go: () -> Unit) = line(Ui.row(context) {
            background = Ui.key(context, light); setPadding(s(11), 0, s(15), dp(3)); contentDescription = name
            side(BallIcon(context, ball), s(42), s(42))
            side(Ui.column(context) {
                line(Ui.text(context, name, 22f * min(k, 1f), if (light) Col.WINE else Col.INK))
                line(Ui.text(context, sub, 16f * min(k, 1f), if (light) 0xFF6D4D49.toInt() else Col.SOFT, Fonts.medium), -2, dp(4))
            }, 0, -2, s(13))
            end?.let { side(it, -2, -2, dp(8)) }
            setOnClickListener { go() }
        }, s(if (light) 72 else 62), s(8))

        val hero = FrameLayout(this).apply {
            addView(HeroView(context, look, SYNC), FrameLayout.LayoutParams(-1, -1))
            addView(CoinsView(context, store, true), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(10); rightMargin = dp(14) })
            addView(Ui.text(context, "MLPool", 66f * k, face = Fonts.black).apply { setShadowLayer(dp(8).toFloat(), 0f, dp(3).toFloat(), 0x99000000.toInt()) },
                FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(18) + maxOf(0, (resources.displayMetrics.widthPixels - dp(560)) / 2); bottomMargin = dp(12) })
        }
        val menu = Ui.column(this) {
            setPadding(dp(16), 0, dp(16), dp(14))
            if (saved != null && !saved.solo) tile(saved.legal(0).firstOrNull() ?: 8, "Riprendi la partita", "${saved.mode.title}, ${Ai.NAMES[saved.diff].lowercase()}", true) { play(saved) }
            tile(8, "Palla 8", "Quello classico, contro il computer", saved == null) { pick(Mode.EIGHT) }
            tile(9, "Palla 9", "Sempre la palla più bassa, vince la 9", false) { pick(Mode.NINE) }
            tile(12, "Sfide a colpi", "Imbuca tutto con pochi tiri", false, Ui.row(context) {
                side(Ui.text(context, "${store.allStars}/${LEVELS.size * 3}", 18f, Col.GOLD), -2)
                side(object : View(context) {
                    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Col.GOLD }
                    override fun onDraw(cv: android.graphics.Canvas) = cv.drawPath(Draw.star(width / 2f, height / 2f, width / 2f), p)
                }, dp(18), dp(18), dp(5))
            }) { levels() }
            tile(3, "Allenamento", "Da solo, senza regole", false) { play(Match(Mode.FREE, 0)) }
            line(Ui.row(context) {
                listOf<Pair<String, () -> Unit>>("Negozio" to { shop() }, "Statistiche" to { stats() }, "Impostazioni" to { options() }).forEachIndexed { i, (n, go) ->
                    side(Ui.button(context, n, false, 18f * min(k, 1f)).apply { setOnClickListener { go() } }, 0, s(50), if (i == 0) 0 else dp(8))
                }
            }, -2, s(8))
        }
        show(Screen.HOME, Ui.column(this) {
            line(hero, 0, 0, 1f)
            val f = FrameLayout(context).apply {
                background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Col.mix(look.dark, Col.GROUND, .35f), Col.GROUND))
                addView(menu, FrameLayout.LayoutParams(min(resources.displayMetrics.widthPixels, dp(560)), -2, Gravity.CENTER_HORIZONTAL))
            }
            line(f)
        }, look.dark)
    }

    private fun pick(mode: Mode): Unit = openSheet {
        title("${mode.title}: quanto è bravo il computer?")
        val sub = listOf("Linea di mira lunga", "Linea di mira corta", "Solo il punto di contatto")
        for (d in 0..2) choice(Ai.NAMES[d], sub[d], d == store.diff, prize(Store.PRIZE[d])) { store.diff = d; play(Match(mode, d)) }
        if (store.saved != null) note("La partita in sospeso verrà persa.", dp(12))
        quiet("Annulla") { closeSheet() }
    }

    fun play(m: Match) {
        val g = GameView(this, store, sfx, m, this)
        g.sync = SYNC
        show(Screen.GAME, g)
        game = g
        if (visible) g.resume()
    }

    /* ---------- durante la partita ---------- */

    override fun leave() {
        val g = game ?: return
        if (g.match.mode == Mode.FREE) { home(); return }
        openSheet {
            title("Vuoi uscire?")
            note(if (g.match.solo) "I tiri fatti in questa sfida andranno persi." else "La partita resta salvata: la riprendi dal menu.")
            main("Continua a giocare") { closeSheet() }
            quiet("Esci") { closeSheet(false); if (g.match.solo) levels() else home() }
        }
    }

    override fun options(): Unit = openSheet {
        title("Impostazioni")
        fun change(s: String) = Ui.text(this@MainActivity, s, 17f, Col.CHALK)
        choice("Modo di tirare", if (store.sling) "Fionda: tiri indietro la stecca" else "Barra di lato", false, change("Cambia")) { store.sling = !store.sling; game?.refresh(); options() }
        choice("Suoni", if (store.sound) "Attivi" else "Spenti", false, change("Cambia")) { store.sound = !store.sound; sfx.play(Sfx.BALL, 300.0); options() }
        choice("Vibrazione", if (store.buzz) "Attiva" else "Spenta", false, change("Cambia")) { store.buzz = !store.buzz; sfx.buzz(40); options() }
        choice("Il tuo nome", store.name, false, change("Cambia")) { rename() }
        choice("Regole", "Come si vince e cosa è fallo", false, change("Leggi")) { rules() }
        main("Fatto") { closeSheet() }
        line(Ui.text(context, "MLPool ${packageManager.getPackageInfo(packageName, 0).versionName}", 15f, Col.SOFT, Fonts.medium).apply { gravity = Gravity.CENTER }, -2, dp(12))
    }

    private fun rename(): Unit = openSheet {
        title("Il tuo nome")
        val box = EditText(context).apply {
            setText(if (store.name == "Tu") "" else store.name); hint = "Tu"; textSize = 21f; typeface = Fonts.bold
            setTextColor(Col.INK); setHintTextColor(Col.SOFT); background = Ui.round(Col.DARK, dp(13)); setPadding(dp(15), 0, dp(15), 0)
            isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS; imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(12))
        }
        line(box, dp(54), dp(14))
        val ok = {
            store.name = box.text.toString(); (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(box.windowToken, 0)
            game?.refresh(); options()
        }
        box.setOnEditorActionListener { _, _, _ -> ok(); true }
        main("Salva") { ok() }
    }

    private fun rules(): Unit = openSheet {
        title("Regole")
        fun part(h: String, t: String) { line(Ui.text(context, h, 20f), -2, dp(14)); note(t, dp(3)) }
        part("Palla 8", "La prima palla imbucata, anche con la spaccata, decide chi ha le piene (1-7) e chi le spezzate (9-15). Finito il tuo gruppo, imbuca la 8 e vinci. Se la 8 entra prima, o insieme a un fallo, perdi; con la spaccata invece torna sul tavolo.")
        part("Palla 9", "La bianca deve toccare per prima la palla più bassa sul tavolo. Chi imbuca la 9 con un tiro regolare vince, anche di rimbalzo.")
        part("Falli", "Bianca in buca, nessuna palla toccata, prima palla sbagliata, oppure nessuna sponda e nessuna palla in buca dopo il contatto. Chi subisce il fallo mette la bianca dove vuole.")
        part("Sfide a colpi", "Imbuca tutte le palle, in qualsiasi ordine, prima di finire i tiri. Meno tiri usi, più stelle prendi.")
        main("Ho capito") { options() }
    }

    override fun spinPad() {
        val g = game ?: return
        openSheet {
            title("Dove colpisci la bianca?")
            val pad = SpinPad(context, g.spinX, g.spinY) { x, y -> g.setSpin(x, y) }
            addView(pad, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(14) })
            line(Ui.text(context, "In alto la bianca prosegue, in basso torna indietro, di lato cambia il rimbalzo.", 16f, Col.SOFT, Fonts.medium).apply { gravity = Gravity.CENTER }, -2, dp(12))
            main("Fatto") { closeSheet() }
            quiet("Rimetti al centro") { pad.center() }
        }
    }

    override fun over(win: Boolean, reason: String, stars: Int) {
        val m = game?.match ?: return
        sfx.play(if (win) Sfx.WIN else Sfx.LOSE)
        if (m.mode == Mode.LEVEL) {
            val got = if (win) store.level(m.level, stars) else 0
            openSheet(true) {
                title(if (win) "Sfida superata!" else "Tiri finiti")
                if (win) line(StarsView(context, stars), dp(58), dp(12)) else note("Le palle rimaste erano ${m.balls.count { it.on && it.n != 0 }}. Riprova con un altro ordine.")
                if (win) note("${reason}. ${if (stars == 3) "Meglio di così non si può." else "Con ${LEVELS[m.level].par} tiri prendi tre stelle."}", dp(10))
                if (got > 0) line(prize(got, true), -2, dp(10))
                val more = win && m.level + 1 < LEVELS.size
                main(if (more) "Prossima sfida" else "Riprova") { play(Match(Mode.LEVEL, 0, if (more) m.level + 1 else m.level)) }
                if (more) quiet("Riprova") { play(Match(Mode.LEVEL, 0, m.level)) }
                quiet("Tutte le sfide") { levels() }
            }
            return
        }
        val got = store.finish(m.mode, m.diff, win)
        if (win) sfx.buzz(90, 200)
        openSheet(true) {
            title(if (win) "Hai vinto!" else "Ha vinto il computer")
            note("$reason.")
            if (got > 0) line(prize(got, true), -2, dp(12))
            if (win && store.streak > 1) note("Vittorie di fila: ${store.streak}", dp(8))
            main("Rivincita") { play(Match(m.mode, m.diff)) }
            quiet("Torna al menu") { home() }
        }
    }

    /* ---------- negozio, sfide, statistiche ---------- */

    private fun LinearLayout.header(name: String, end: View?) = line(Ui.row(context) {
        side(IconView(context, 0, "Indietro").apply { setOnClickListener { home() } }, dp(48), dp(48))
        side(Ui.text(context, name, 31f, face = Fonts.black), 0, -2, dp(4))
        end?.let { side(it, -2, -2, dp(8)) }
    })

    private var scroll = 0

    private fun shop(keep: Boolean = false) {
        val coins = CoinsView(this, store, false)
        fun state(using: Boolean, own: Boolean, price: Int): View =
            if (using) Ui.text(this, "In uso", 16f, Col.CHALK) else if (own) Ui.text(this, "Tuo", 16f, Col.SOFT, Fonts.medium)
            else Ui.row(this) { side(CoinsView.coin(context), dp(14), dp(14)); side(Ui.text(context, price.toString(), 17f), -2, -2, dp(5)) }
        fun take(own: Boolean, name: String, price: Int, buy: () -> Boolean, use: () -> Unit) {
            if (own) { use(); reopen(); return }
            openSheet {
                if (store.coins < price) { title("Monete insufficienti"); note("$name costa $price monete, te ne mancano ${price - store.coins}. Le vinci battendo il computer e con le stelle delle sfide."); main("Ho capito") { closeSheet() } }
                else { title("Comprare $name?"); note("Costa $price monete, te ne restano ${store.coins - price}."); main("Compra") { if (buy()) { use(); sfx.play(Sfx.WIN) }; reopen() }; quiet("Annulla") { closeSheet() } }
            }
        }
        val p = page(this, Ui.column(this) {
            setPadding(dp(16), dp(6), dp(16), dp(30))
            header("Negozio", coins)
            line(Ui.text(context, "Tavoli", 23f), -2, dp(10))
            for (r in TABLES.indices.chunked(3)) line(Ui.row(context) {
                r.forEachIndexed { j, i ->
                    val t = TABLES[i]; val own = store.ownsTable(i)
                    side(Ui.column(context) {
                        background = Ui.cell(context, i == store.table); setPadding(dp(9), dp(9), dp(9), dp(10)); contentDescription = "Tavolo ${t.name}"
                        line(ArtView(context, 1.2f) { cv, w, h -> val c = android.graphics.Path(); c.addRoundRect(android.graphics.RectF(0f, 0f, w, h), dp(7).toFloat(), dp(7).toFloat(), android.graphics.Path.Direction.CW); cv.clipPath(c); TableArt.table(cv, w / TableArt.FW, t) })
                        line(Ui.text(context, t.name, 18f), -2, dp(8)); addView(state(i == store.table, own, t.price), LinearLayout.LayoutParams(-2, dp(20)).apply { topMargin = dp(3) })
                        setOnClickListener { take(own, t.name, t.price, { store.buyTable(i) }) { store.table = i } }
                    }, 0, -2, if (j == 0) 0 else dp(10))
                }
            }, -2, dp(10))
            line(Ui.text(context, "Stecche", 23f), -2, dp(20))
            for (i in CUES.indices) {
                val q = CUES[i]; val own = store.ownsCue(i)
                line(Ui.column(context) {
                    background = Ui.cell(context, i == store.cue); setPadding(dp(12), dp(12), dp(12), dp(12)); contentDescription = "Stecca ${q.name}"
                    line(ArtView(context) { cv, w, h -> val b = TableArt.cueBitmap(q, w / (TableArt.CUE + 2), h / 5f); cv.drawBitmap(b, 0f, (h - b.height) / 2, null) }, dp(24))
                    line(Ui.row(context) { side(Ui.text(context, q.name, 18f)); side(state(i == store.cue, own, q.price), -2) }, dp(24), dp(7))
                    setOnClickListener { take(own, q.name, q.price, { store.buyCue(i) }) { store.cue = i } }
                }, -2, dp(9))
            }
        })
        show(Screen.SHOP, p)
        if (keep) p.post { p.scrollTo(0, scroll) }
    }

    private fun reopen() { scroll = (root.getChildAt(0) as? ScrollView)?.scrollY ?: 0; shop(true) }

    private fun levels(): Unit = show(Screen.LEVELS, page(this, Ui.column(this) {
        setPadding(dp(16), dp(6), dp(16), dp(30))
        header("Sfide a colpi", Ui.text(context, "${store.allStars}/${LEVELS.size * 3}", 21f, Col.GOLD))
        note("Imbuca tutte le palle prima di finire i tiri. Ogni stella nuova vale 25 monete.", dp(4))
        for (r in LEVELS.indices.chunked(4)) line(Ui.row(context) {
            r.forEachIndexed { j, i ->
                val open = store.open(i); val n = store.stars(i)
                side(Ui.column(context) {
                    gravity = Gravity.CENTER; background = Ui.key(context, open && n == 0); alpha = if (open) 1f else .45f
                    contentDescription = "Sfida ${i + 1}, ${LEVELS[i].name}" + if (open) "" else ", bloccata"
                    line(Ui.text(context, "${i + 1}", 29f, if (open && n == 0) Col.WINE else Col.INK, Fonts.black).apply { gravity = Gravity.CENTER })
                    line(StarsView(context, n, off = if (open && n == 0) 0xFFBFAE98.toInt() else 0xFF120B0C.toInt()), dp(18), dp(5))
                    if (open) setOnClickListener { play(Match(Mode.LEVEL, 0, i)) }
                }, 0, dp(84), if (j == 0) 0 else dp(9))
            }
        }, -2, dp(if (r.first() == 0) 16 else 9))
    }))

    private fun stats(): Unit = show(Screen.STATS, page(this, Ui.column(this) {
        setPadding(dp(16), dp(6), dp(16), dp(30))
        header("Statistiche", null)
        val modes = listOf(Mode.EIGHT, Mode.NINE)
        val won = modes.sumOf { m -> (0..2).sumOf { store.won(m, it) } }; val lost = modes.sumOf { m -> (0..2).sumOf { store.lost(m, it) } }
        line(Ui.row(context) {
            listOf("Giocate" to "${won + lost}", "Vinte" to "$won", "Vittorie" to if (won + lost == 0) "0%" else "${won * 100 / (won + lost)}%").forEachIndexed { i, (n, v) ->
                side(Ui.column(context) {
                    gravity = Gravity.CENTER; background = Ui.cell(context, false); setPadding(0, dp(14), 0, dp(14))
                    line(Ui.text(context, v, 36f, if (i == 2) Col.CHALK else Col.INK, Fonts.black).apply { gravity = Gravity.CENTER })
                    line(Ui.text(context, n, 16f, Col.SOFT, Fonts.medium).apply { gravity = Gravity.CENTER }, -2, dp(2))
                }, 0, -2, if (i == 0) 0 else dp(9))
            }
        }, -2, dp(12))
        fun table(title: String, rows: List<Pair<String, String>>) {
            line(Ui.text(context, title, 23f), -2, dp(22))
            line(Ui.column(context) {
                background = Ui.round(Col.PANEL, dp(14)); setPadding(dp(15), dp(5), dp(15), dp(5))
                rows.forEachIndexed { i, (a, b) ->
                    if (i > 0) line(View(context).apply { setBackgroundColor(0xFF3A2A2E.toInt()) }, dp(1))
                    line(Ui.row(context) { side(Ui.text(context, a, 18f, face = Fonts.medium)); side(Ui.text(context, b, 19f), -2) }, dp(44))
                }
            }, -2, dp(9))
        }
        table("Record", listOf("Vittorie di fila" to "${store.bestStreak}", "Palle imbucate in un turno" to "${store.bestRun}", "Palle imbucate in tutto" to "${store.potted}", "Stelle nelle sfide" to "${store.allStars} su ${LEVELS.size * 3}"))
        for (m in modes) table(m.title, (0..2).map { Ai.NAMES[it] to "${store.won(m, it)} vinte, ${store.lost(m, it)} perse" })
        line(Ui.button(context, "Azzera statistiche", false, 18f).apply {
            setOnClickListener { openSheet { title("Azzerare le statistiche?"); note("Monete, acquisti e stelle delle sfide restano."); main("Azzera") { store.clearStats(); stats() }; quiet("Annulla") { closeSheet() } } }
        }, dp(52), dp(22))
    }))

    companion object {
        /** Attivo solo nei test: niente animazioni né lavoro in secondo piano. */
        var SYNC = false
    }
}
