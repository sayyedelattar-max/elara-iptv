package app.elara.tv

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** A big gradient tile for a section, in the style of the Apple TV home screen. */
class Tile(a: MainActivity, c1: Int, c2: Int, iconKind: Int, title: String, subtitle: String) : FrameLayout(a) {
    private val sub = label(a, subtitle, 15, 0xCCFFFFFF.toInt())

    init {
        layoutParams = LinearLayout.LayoutParams(u(272), u(150)).m(0, 0, 20, 0)
        background = gradient(c1, c2, 20)
        clipChildren = false
        val ic = icon(a, iconKind, 44, Color.WHITE)
        addView(ic, LayoutParams(u(44), u(44), Gravity.TOP or Gravity.START).also { it.setMargins(u(22), u(20), u(22), 0) })
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.addView(label(a, title, 26, Color.WHITE, true))
        col.addView(this.sub, lp(-2, -2).m(0, 4, 0, 0))
        addView(col, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).also { it.setMargins(u(22), 0, u(22), u(18)) })
        liftOnFocus(1.08f) { foreground = if (it) rr(Color.TRANSPARENT, 20, 3, C.FOCUS) else null }
        isClickable = true
    }

    fun setSub(s: String) { sub.text = s }
}

class HomeScreen(private val a: MainActivity) : Screen {
    private val scroll = ScrollView(a)
    private val col = LinearLayout(a)
    override val view: View get() = scroll

    init {
        scroll.isFillViewport = true
        scroll.clipChildren = false
        scroll.isVerticalScrollBarEnabled = false
        col.orientation = LinearLayout.VERTICAL
        col.clipChildren = false
        col.setPadding(0, u(6), 0, u(40))
        scroll.addView(col, ViewGroup.LayoutParams(-1, -2))
    }

    override fun onShow() = rebuild()
    override fun onDataChanged() = rebuild()

    override fun focusFirst() {
        val t = firstFocusable(col)
        t?.requestFocus()
    }

    private fun firstFocusable(v: View): View? {
        if (v.isFocusable && v.visibility == View.VISIBLE) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) firstFocusable(v.getChildAt(i))?.let { return it }
        return null
    }

    private class Data(val pl: Playlist?, val live: Int, val movies: Int, val series: Int, val favs: Int, val recent: List<Hist>, val favItems: List<Item>)

    private fun rebuild() {
        Bg.io {
            val pl = Repo.active()
            val d = if (pl == null) {
                Data(null, 0, 0, 0, 0, emptyList(), emptyList())
            } else {
                val s = Repo.store
                Data(pl, s.count(pl.id, LIVE), s.count(pl.id, MOVIE), s.count(pl.id, SERIES), s.favCount(pl.id), s.recent(pl.id, 24), s.favorites(pl.id, null).take(24))
            }
            Bg.ui { render(d) }
        }
    }

    private fun section(text: String): TextView {
        val t = label(a, text, 22, C.TEXT, true)
        t.setPadding(u(56), u(22), u(56), u(2))
        return t
    }

    private fun render(d: Data) {
        val hadFocus = scroll.hasFocus()
        col.removeAllViews()
        val pl = d.pl
        if (pl == null) {
            renderEmpty()
            return
        }
        col.addView(section(L.t("home.browse")))
        val tiles = LinearLayout(a)
        tiles.orientation = LinearLayout.HORIZONTAL
        tiles.clipChildren = false
        tiles.setPadding(u(56), u(14), u(56), u(14))
        val t1 = Tile(a, 0xFF5E5CE6.toInt(), 0xFF0A84FF.toInt(), Icons.LIVE, L.t("tab.live"), L.t("home.channels", L.num(d.live)))
        val t2 = Tile(a, 0xFFFF375F.toInt(), 0xFFFF9F0A.toInt(), Icons.MOVIE, L.t("tab.movies"), L.t("home.titles", L.num(d.movies)))
        val t3 = Tile(a, 0xFF30B0C7.toInt(), 0xFF32D74B.toInt(), Icons.SERIES, L.t("tab.series"), L.t("home.titles", L.num(d.series)))
        val t4 = Tile(a, 0xFFFF9F0A.toInt(), 0xFFFFD60A.toInt(), Icons.STAR, L.t("home.favorites"), L.t("home.items", L.num(d.favs)))
        t1.setOnClickListener { a.switchTab(1) }
        t2.setOnClickListener { a.switchTab(2) }
        t3.setOnClickListener { a.switchTab(3) }
        t4.setOnClickListener { a.push(FavoritesScreen(a)) }
        for (t in listOf(t1, t2, t3, t4)) tiles.addView(t)
        col.addView(tiles)

        if (d.live + d.movies + d.series == 0) {
            val msg = label(a, Repo.status ?: L.t("home.empty"), 18, C.MUTED)
            msg.setPadding(u(56), u(12), u(56), 0)
            col.addView(msg)
        }

        if (d.recent.isNotEmpty()) {
            col.addView(section(L.t("home.continue")))
            val rv = horizontalRow(a, 200)
            rv.adapter = ListAdapter<Hist>(
                make = { Poster(a, 250, 140, fitLogo = false) },
                bind = { v, h, _ ->
                    val p = v as Poster
                    val live = h.kind == LIVE
                    p.bind(h.title, h.img, if (!live && h.dur > 0) h.pos.toFloat() / h.dur else -1f)
                    p.setOnClickListener { Play.hist(a, pl, h) }
                    p.setOnLongClickListener {
                        Repo.store.removeHist(pl.id, h.key)
                        Sys.toast(a, L.t("home.removed"))
                        rebuild()
                        true
                    }
                },
            ).also { it.items = d.recent }
            col.addView(rv)
        }

        if (d.favItems.isNotEmpty()) {
            col.addView(section(L.t("home.favorites")))
            val rv = horizontalRow(a, 200)
            rv.adapter = ListAdapter<Item>(
                make = { Poster(a, 250, 140) },
                bind = { v, entry, _ ->
                    (v as Poster).bind(entry.title, entry.img)
                    v.setOnClickListener { openItem(pl, entry) }
                },
            ).also { it.items = d.favItems }
            col.addView(rv)
        }
        if (!hadFocus) return
        focusFirst()
    }

    private fun openItem(pl: Playlist, it: Item) {
        if (it.kind == LIVE || it.url.isNotEmpty()) Play.item(a, pl, it) else a.push(DetailScreen(a, pl, it))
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
        b.requestFocus()
    }
}

/** Everything the viewer starred, across live, movies and series. */
class FavoritesScreen(private val a: MainActivity) : Screen {
    private val box = LinearLayout(a)
    private val rv = RecyclerView(a)
    private val empty = label(a, L.t("fav.empty"), 20, C.MUTED)
    override val view: View get() = box
    private var pl: Playlist? = null

    init {
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(u(56), u(36), u(56), 0)
        box.addView(label(a, L.t("home.favorites"), 34, C.TEXT, true))
        rv.layoutManager = GridLayoutManager(a, 6)
        rv.clipToPadding = false
        rv.clipChildren = false
        rv.setPadding(0, u(20), 0, u(40))
        rv.itemAnimator = null
        box.addView(rv, lp(-1, 0).also { it.weight = 1f })
        box.addView(empty)
        empty.visibility = View.GONE
    }

    override fun onShow() {
        Bg.io {
            val p = Repo.active() ?: return@io
            val items = Repo.store.favorites(p.id, null)
            Bg.ui {
                pl = p
                rv.adapter = ListAdapter<Item>(
                    make = { Poster(a, 150, 225) },
                    bind = { v, entry, _ ->
                        (v as Poster).bind(entry.title, entry.img)
                        v.setOnClickListener { if (entry.kind == LIVE || entry.url.isNotEmpty()) Play.item(a, p, entry) else a.push(DetailScreen(a, p, entry)) }
                    },
                ).also { it.items = items }
                empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                focusFirst()
            }
        }
    }

    override fun focusFirst() {
        rv.post { rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
    }
}
