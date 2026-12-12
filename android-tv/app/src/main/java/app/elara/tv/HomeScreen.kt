package app.elara.tv

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** A big colourful tile for a section. */
class Tile(a: MainActivity, c1: Int, c2: Int, iconKind: Int, title: String, sub: String, sub2: String) : FrameLayout(a) {
    init {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).also { it.cornerRadius = u(22).toFloat() }
        clipChildren = false
        addView(icon(a, iconKind, 42, Color.WHITE), LayoutParams(u(42), u(42), Gravity.TOP or Gravity.START).also { it.setMargins(u(22), u(18), u(22), 0) })
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.addView(label(a, title, 26, Color.WHITE, true))
        col.addView(label(a, sub, 15, 0xE6FFFFFF.toInt()), lp(-2, -2).m(0, 3, 0, 0))
        if (sub2.isNotEmpty()) col.addView(label(a, sub2, 13, 0xB3FFFFFF.toInt()), lp(-2, -2).m(0, 2, 0, 0))
        addView(col, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).also { it.setMargins(u(22), 0, u(22), u(16)) })
        isClickable = true
        liftOnFocus(1.07f) { foreground = if (it) rr(0x2EFFFFFF, 22, 2, 0x99FFFFFF.toInt()) else null }
    }
}

/** The home page: greeting, a big "pick up where you left off" card, then rows. Same structure as the Windows app. */
class HomeScreen(private val a: MainActivity) : Screen {
    private val scroll = ScrollView(a)
    private val col = LinearLayout(a)
    override val view: View get() = scroll
    private var heroPlay: View? = null

    init {
        scroll.isFillViewport = true
        scroll.clipChildren = false
        scroll.isVerticalScrollBarEnabled = false
        col.orientation = LinearLayout.VERTICAL
        col.clipChildren = false
        col.setPadding(0, u(4), 0, u(40))
        scroll.addView(col, ViewGroup.LayoutParams(-1, -2))
    }

    override fun onShow() = rebuild()
    override fun onDataChanged() = rebuild()

    /** Menu key on a "continue watching" card: take it off the list. */
    override fun onMenuKey(): Boolean {
        val h = a.currentFocus?.tag as? Hist ?: return false
        val pl = Repo.active() ?: return false
        Repo.store.removeHist(pl.id, h.key)
        Sys.toast(a, L.t("home.removed"))
        rebuild()
        return true
    }

    override fun focusFirst() {
        (heroPlay ?: firstFocusable(col))?.requestFocus()
    }

    private fun firstFocusable(v: View): View? {
        if (v.isFocusable && v.visibility == View.VISIBLE) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) firstFocusable(v.getChildAt(i))?.let { return it }
        return null
    }

    private class Hero(val title: String, val img: String, val sub: String, val play: () -> Unit)

    private class Data(
        val pl: Playlist?, val hero: Hero?, val favs: List<Row>, val recents: List<Hist>, val cont: List<Hist>,
        val newMovies: List<Item>, val newSeries: List<Item>,
        val counts: IntArray = IntArray(3), val synced: Long = 0, val expires: Long = 0,
    )

    private fun rebuild() {
        Bg.io {
            val pl = Repo.active()
            val d = if (pl == null) {
                Data(null, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
            } else {
                val s = Repo.store
                val recent = s.recent(pl.id, 80)
                val live = recent.filter { it.kind == LIVE }
                // one entry per channel: the same channel watched in two qualities counts once
                val seen = HashSet<String>()
                val recents = live.filter { seen.add(Quality.split(it.title).base.uppercase()) }.take(20)
                val cont = recent.filter { it.kind != LIVE && (it.dur <= 0 || it.pos < it.dur * 95 / 100) }.take(20)
                val favItems = s.favorites(pl.id, LIVE)
                val cats = HashMap<String, String>()
                s.categories(pl.id, LIVE).forEach { cats[it.id] = it.name }
                val favRows = (if (Prefs.mergeLines) Quality.merge(favItems, Prefs.foldGroups) { cats[it.cid] ?: "" } else Quality.plain(favItems)).take(24)
                val hero: Hero? = when {
                    recents.isNotEmpty() -> {
                        val h = recents[0]
                        Hero(h.title, h.img, L.t("hm.resume"), { Play.hist(a, pl, h) })
                    }
                    favRows.isNotEmpty() -> {
                        val r = favRows[0]
                        val v = r.pick(pl.id)
                        Hero(r.name, v.item.img, L.t("hm.favHero"), { Play.live(a, pl.id, Lists.FAV, v.item.id) })
                    }
                    else -> null
                }
                Data(pl, hero, favRows, recents, cont, s.latest(pl.id, MOVIE, 20), s.latest(pl.id, SERIES, 20),
                    intArrayOf(s.count(pl.id, LIVE), s.count(pl.id, MOVIE), s.count(pl.id, SERIES)), pl.synced, Prefs.expiry(pl.id))
            }
            Bg.ui { render(d) }
        }
    }

    private fun greeting(): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return L.t(if (h < 5) "home.greet.night" else if (h < 12) "home.greet.morning" else if (h < 18) "home.greet.afternoon" else "home.greet.evening")
    }

    private fun section(text: String): TextView {
        val t = label(a, text, 22, C.TEXT, true)
        t.setPadding(u(56), u(20), u(56), u(0))
        return t
    }

    private fun note(text: String): TextView {
        val t = label(a, text, 17, C.MUTED)
        t.setPadding(u(56), u(16), u(56), u(4))
        return t
    }

    private fun render(d: Data) {
        val hadFocus = scroll.hasFocus()
        col.removeAllViews()
        heroPlay = null
        val pl = d.pl
        if (pl == null) {
            renderEmpty()
            return
        }
        col.addView(label(a, greeting(), 17, C.MUTED).also { it.setPadding(u(56), u(4), u(56), u(10)) })
        col.addView(heroCard(d.hero))
        d.hero?.let { Ambient.focus(it.title, it.img) }
        col.addView(tilesRow(d))

        if (d.cont.isNotEmpty()) {
            col.addView(section(L.t("hm.continue")))
            val rv = horizontalRow(a, 216)
            rv.adapter = ListAdapter<Hist>(
                make = { Poster(a, 250, 140) },
                bind = { v, h, _ ->
                    val p = v as Poster
                    p.bind(h.title, h.img, if (h.dur > 0) h.pos.toFloat() / h.dur else -1f)
                    p.tag = h
                    p.setOnClickListener { Play.hist(a, pl, h) }
                },
            ).also { it.items = d.cont }
            col.addView(rv)
        }

        if (d.favs.isNotEmpty()) {
            col.addView(section(L.t("hm.favs")))
            col.addView(channelRow(pl, d.favs.map { r -> val v = r.pick(pl.id); Triple(r.name, v.item.img, { Play.live(a, pl.id, Lists.FAV, v.item.id) }) }))
        } else {
            col.addView(note(L.t("hm.noFavs")))
        }

        if (d.recents.isNotEmpty()) {
            col.addView(section(L.t("hm.recent")))
            col.addView(channelRow(pl, d.recents.map { h -> Triple(h.title, h.img, { Play.hist(a, pl, h) }) }))
        }

        if (d.newMovies.isNotEmpty()) {
            col.addView(section(L.t("hm.newMovies")))
            col.addView(titleRow(pl, d.newMovies))
        }
        if (d.newSeries.isNotEmpty()) {
            col.addView(section(L.t("hm.newSeries")))
            col.addView(titleRow(pl, d.newSeries))
        }
        if (d.newMovies.isEmpty() && d.newSeries.isEmpty() && d.favs.isEmpty() && d.recents.isEmpty()) {
            col.addView(note(Repo.status ?: L.t("hm.empty")))
        }
        if (d.expires > 0) {
            val f = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(d.expires))
            val t = label(a, L.t("hm.expires", f), 15, C.MUTED)
            t.gravity = Gravity.CENTER
            t.setPadding(0, u(26), 0, 0)
            col.addView(t, LinearLayout.LayoutParams(-1, -2))
        }
        // the rows rise in one after another (only when the page is first drawn, not on every refresh)
        if (firstDraw) {
            for (i in 0 until col.childCount) {
                val c = col.getChildAt(i)
                c.alpha = 0f
                c.translationY = u(22).toFloat()
                c.animate().alpha(1f).translationY(0f).setStartDelay(60L * i).setDuration(360)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start()
            }
            firstDraw = false
        }
        if (hadFocus) focusFirst()
    }

    private var firstDraw = true

    private fun tilesRow(d: Data): View {
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.clipChildren = false
        row.layoutParams = LinearLayout.LayoutParams(-1, u(150)).m(56, 14, 56, 6)
        val updated = if (d.synced > 0) L.t("set.updated", android.text.format.DateUtils.getRelativeTimeSpanString(d.synced, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)) else ""
        val live = Tile(a, 0xFF14B8C6.toInt(), 0xFF2563EB.toInt(), Icons.LIVE, L.t("tab.live"), L.t("home.channels", L.num(d.counts[0])), updated)
        val movies = Tile(a, 0xFF8B5CF6.toInt(), 0xFFD946EF.toInt(), Icons.MOVIE, L.t("tab.movies"), L.t("home.titles", L.num(d.counts[1])), "")
        val series = Tile(a, 0xFFF59E0B.toInt(), 0xFFEF4444.toInt(), Icons.SERIES, L.t("tab.series"), L.t("home.titles", L.num(d.counts[2])), "")
        live.setOnClickListener { a.switchTab(1) }
        movies.setOnClickListener { a.switchTab(2) }
        series.setOnClickListener { a.switchTab(3) }
        row.addView(live, LinearLayout.LayoutParams(0, -1, 1.3f).m(0, 0, 14, 0))
        row.addView(movies, LinearLayout.LayoutParams(0, -1, 1f).m(0, 0, 14, 0))
        row.addView(series, LinearLayout.LayoutParams(0, -1, 1f))
        return row
    }

    private fun channelRow(pl: Playlist, entries: List<Triple<String, String, () -> Unit>>): View {
        val rv = horizontalRow(a, 200)
        rv.adapter = ListAdapter<Triple<String, String, () -> Unit>>(
            make = { Poster(a, 200, 118, fitLogo = true) },
            bind = { v, e, _ ->
                (v as Poster).bind(e.first, e.second)
                v.setOnClickListener { e.third() }
            },
        ).also { it.items = entries }
        return rv
    }

    private fun titleRow(pl: Playlist, items: List<Item>): View {
        val rv = horizontalRow(a, 296)
        rv.adapter = ListAdapter<Item>(
            make = { Poster(a, 140, 210) },
            bind = { v, item, _ ->
                (v as Poster).bind(item.title, item.img)
                v.setOnClickListener { if (item.url.isNotEmpty()) Play.item(a, pl, item) else a.push(DetailScreen(a, pl, item)) }
            },
        ).also { it.items = items }
        return rv
    }

    // ------------------------------------------------------------------ hero

    private val heroColors = intArrayOf(0xFF26324A.toInt(), 0xFF1D3A35.toInt(), 0xFF3A2A3F.toInt(), 0xFF40322A.toInt(), 0xFF22303C.toInt(), 0xFF3B2430.toInt(), 0xFF2C3A2B.toInt(), 0xFF2B2B3D.toInt())

    private fun hash(s: String): Int {
        var h = -2128831035
        for (ch in s) { h = h xor ch.code; h *= 16777619 }
        return h
    }

    private fun heroCard(hero: Hero?): View {
        val card = LinearLayout(a)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.clipChildren = false
        card.setPadding(u(36), u(26), u(36), u(26))
        val tint = if (hero == null) C.SURFACE2 else heroColors[Math.abs(hash(hero.title)) % heroColors.size]
        val bg = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf((tint and 0x00FFFFFF) or 0xB8000000.toInt(), C.SURFACE))
        bg.cornerRadius = u(26).toFloat()
        bg.setStroke(maxOf(1, u(1)), C.STROKE)
        card.background = bg
        card.layoutParams = LinearLayout.LayoutParams(-1, u(228)).m(56, 0, 56, 6)

        if (hero == null) {
            val col2 = LinearLayout(a)
            col2.orientation = LinearLayout.VERTICAL
            col2.addView(label(a, L.t("hm.noLast"), 22, C.TEXT, true))
            val b = Pill(a, L.t("tab.live"), true, 22)
            b.setOnClickListener { a.switchTab(1) }
            col2.addView(b, lp(-2, -2).m(0, 18, 0, 0))
            card.addView(col2)
            heroPlay = b
            return card
        }

        val logoBox = FrameLayout(a)
        logoBox.background = glass(18, true)
        logoBox.roundClip(18)
        val logo = ImageView(a)
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logo.setPadding(u(14), u(12), u(14), u(12))
        logoBox.addView(logo, FrameLayout.LayoutParams(-1, -1))
        val ini = label(a, hero.title.filter { it.isLetterOrDigit() || it == ' ' }.trim().split(" ").take(2).joinToString("") { it.take(1) }.uppercase(), 34, C.MUTED, true)
        ini.gravity = Gravity.CENTER
        logoBox.addView(ini, FrameLayout.LayoutParams(-1, -1))
        Images.load(logo, hero.img, u(260), u(162), null)
        card.addView(logoBox, lp(u(260), u(162)))

        val text = LinearLayout(a)
        text.orientation = LinearLayout.VERTICAL
        text.clipChildren = false
        val tagline = LinearLayout(a)
        tagline.gravity = Gravity.CENTER_VERTICAL
        val dot = View(a)
        dot.background = rr(C.ACCENT, 8)
        tagline.addView(dot, lp(u(9), u(9)).m(0, 0, 10, 0))
        tagline.addView(label(a, hero.sub, 15, C.MUTED, true))
        text.addView(tagline)
        val title = label(a, hero.title, 40, C.TEXT, true)
        title.maxLines = 2
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        text.addView(title, lp(-2, -2).m(0, 8, 0, 0))
        val play = Pill(a, L.t("hm.play"), false, 22)
        play.selectedLook = true
        play.setOnClickListener { hero.play() }
        text.addView(play, lp(-2, -2).m(0, 18, 0, 0))
        heroPlay = play
        card.addView(text, lp(0, -2).also { it.weight = 1f; it.setMargins(u(34), 0, 0, 0) })
        return card
    }

    private fun renderEmpty() {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(u(120), u(60), u(120), u(60))
        box.addView(label(a, L.t("home.welcome"), 40, C.TEXT, true))
        val sub = label(a, L.t("home.welcomeSub"), 20, C.MUTED)
        sub.gravity = Gravity.CENTER
        box.addView(sub, lp(-2, -2).m(0, 14, 0, 28))
        val b = Pill(a, L.t("home.add"), true, 24)
        b.setOnClickListener { a.openAddPlaylist() }
        box.addView(b)
        col.addView(box, LinearLayout.LayoutParams(-1, u(480)))
        heroPlay = b
        b.requestFocus()
    }
}
