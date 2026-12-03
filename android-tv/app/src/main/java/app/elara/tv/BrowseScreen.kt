package app.elara.tv

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** A line in the category list. Remembers which category is open, and lights up when focused. */
class CatRow(a: android.content.Context) : TextView(a) {
    var open = false
        set(v) { field = v; paint(hasFocus()) }

    init {
        layoutParams = RecyclerView.LayoutParams(-1, u(56))
        setPadding(u(22), 0, u(22), 0)
        gravity = Gravity.CENTER_VERTICAL
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, u(19).toFloat())
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        isFocusable = true
        isClickable = true
        setOnFocusChangeListener { _, f -> paint(f) }
        paint(false)
    }

    fun paint(focused: Boolean) {
        when {
            focused -> { background = rr(C.FOCUS, 14); setTextColor(Color.BLACK); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            open -> { background = rr(0x2EFFFFFF, 14); setTextColor(C.TEXT); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            else -> { background = null; setTextColor(C.MUTED); typeface = Typeface.DEFAULT }
        }
    }
}

/** One channel in a list: number, logo, name, star. */
class ChannelRow(private val a: android.content.Context) : LinearLayout(a) {
    private val num = label(a, "", 16, C.MUTED)
    private val logo = ImageView(a)
    private val name = label(a, "", 20, C.TEXT)
    private val star = IconView(a, Icons.STAR_FILLED, 0xFFFFD60A.toInt())

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = RecyclerView.LayoutParams(-1, u(72))
        setPadding(u(18), u(6), u(18), u(6))
        num.gravity = Gravity.CENTER
        addView(num, lp(u(44), -2))
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logo.setPadding(u(4), u(4), u(4), u(4))
        logo.background = rr(0x1AFFFFFF, 10)
        addView(logo, lp(u(80), u(54)).m(6, 0, 16, 0))
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        addView(name, lp(0, -2).also { it.weight = 1f })
        addView(star, lp(u(24), u(24)).m(10, 0, 4, 0))
        isClickable = true
        isLongClickable = true
        liftOnFocus(1.02f) { paint(it) }
        paint(false)
    }

    private fun paint(focused: Boolean) {
        background = if (focused) rr(C.FOCUS, 14) else rr(0x14FFFFFF, 14)
        name.setTextColor(if (focused) Color.BLACK else C.TEXT)
        num.setTextColor(if (focused) 0xFF55555E.toInt() else C.MUTED)
    }

    fun bind(index: Int, item: Item, fav: Boolean) {
        num.text = (index + 1).toString()
        name.text = item.title
        Images.load(logo, item.img, u(80), u(54), null)
        star.visibility = if (fav) View.VISIBLE else View.INVISIBLE
    }

    fun setFav(f: Boolean) { star.visibility = if (f) View.VISIBLE else View.INVISIBLE }
}

class BrowseScreen(private val a: MainActivity, private val kind: Int) : Screen {
    private val root = LinearLayout(a)
    private val catRv = RecyclerView(a)
    private val right = LinearLayout(a)
    private val header = label(a, "", 26, C.TEXT, true)
    private val countText = label(a, "", 16, C.MUTED)
    private val contentRv = RecyclerView(a)
    private val message = label(a, "", 20, C.MUTED)
    private val cta = Pill(a, L.t("home.add"), true, 22)
    override val view: View get() = root

    private class Cat(val id: String, val name: String)

    private var cats: List<Cat> = emptyList()
    private var selected = 0
    private var shown: List<Item> = emptyList()
    private var token = 0
    private var loadedKey = ""
    private var plId = ""
    private var favs: HashSet<String> = HashSet()
    private var msgBoxRef: View? = null

    private val catAdapter = ListAdapter<Cat>(
        make = { CatRow(a) },
        bind = { v, c, pos ->
            val r = v as CatRow
            r.text = c.name
            r.open = pos == selected
            r.setOnFocusChangeListener { _, f ->
                r.paint(f)
                if (f) { pending.idx = pos; Bg.cancel(pending); Bg.later(260, pending) }
            }
            r.setOnClickListener {
                Bg.cancel(pending)
                select(pos)
                focusContent()
            }
        },
    )
    private val pending = object : Runnable {
        var idx = 0
        override fun run() = select(idx)
    }

    private val listAdapter = ListAdapter<Item>(
        make = { ChannelRow(a) },
        bind = { v, item, pos ->
            val r = v as ChannelRow
            r.bind(pos, item, favs.contains(item.id))
            r.setOnClickListener { play(item) }
            r.setOnLongClickListener { toggleFav(item, r); true }
        },
    )
    private val gridAdapter = ListAdapter<Item>(
        make = { Poster(a, 150, 225) },
        bind = { v, item, _ ->
            val p = v as Poster
            p.bind(item.title, item.img)
            p.setOnClickListener { play(item) }
            p.setOnLongClickListener { toggleFav(item, null); true }
        },
    )

    init {
        root.orientation = LinearLayout.HORIZONTAL
        root.clipChildren = false
        root.setPadding(u(40), u(10), u(40), 0)

        catRv.layoutManager = LinearLayoutManager(a)
        catRv.adapter = catAdapter
        catRv.clipToPadding = false
        catRv.setPadding(u(4), u(6), u(12), u(30))
        catRv.itemAnimator = null
        catRv.overScrollMode = View.OVER_SCROLL_NEVER
        root.addView(catRv, lp(u(290), -1))

        right.orientation = LinearLayout.VERTICAL
        right.clipChildren = false
        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(u(24), u(8), u(24), u(4))
        head.addView(header, lp(0, -2).also { it.weight = 1f })
        head.addView(countText)
        right.addView(head, lp(-1, -2))

        contentRv.clipToPadding = false
        contentRv.clipChildren = false
        contentRv.setPadding(u(16), u(8), u(16), u(40))
        contentRv.itemAnimator = null
        contentRv.overScrollMode = View.OVER_SCROLL_NEVER
        if (kind == LIVE) {
            contentRv.layoutManager = LinearLayoutManager(a)
            contentRv.adapter = listAdapter
        } else {
            contentRv.layoutManager = GridLayoutManager(a, 5)
            contentRv.adapter = gridAdapter
        }
        val frame = FrameLayout(a)
        frame.clipChildren = false
        frame.addView(contentRv, FrameLayout.LayoutParams(-1, -1))
        val msgBox = LinearLayout(a)
        msgBox.orientation = LinearLayout.VERTICAL
        msgBox.gravity = Gravity.CENTER
        message.gravity = Gravity.CENTER
        msgBox.addView(message)
        cta.setOnClickListener { a.openAddPlaylist() }
        msgBox.addView(cta, lp(-2, -2).m(0, 22, 0, 0))
        frame.addView(msgBox, FrameLayout.LayoutParams(-1, -1))
        right.addView(frame, lp(-1, 0).also { it.weight = 1f })
        root.addView(right, lp(0, -1).also { it.weight = 1f })
        msgBox.visibility = View.GONE
        msgBoxRef = msgBox
    }

    private fun say(text: String?, withButton: Boolean = false) {
        msgBoxRef?.visibility = if (text == null) View.GONE else View.VISIBLE
        message.text = text ?: ""
        cta.visibility = if (withButton) View.VISIBLE else View.GONE
    }

    override fun onShow() {
        val pl = Repo.active()
        if (pl == null) {
            catAdapter.items = emptyList()
            contentRv.visibility = View.INVISIBLE
            header.text = ""
            countText.text = ""
            say(L.t("browse.nolist"), true)
            return
        }
        val key = pl.id + ":" + pl.synced
        if (key != loadedKey) loadCategories(pl, key)
    }

    override fun onDataChanged() {
        loadedKey = ""
        onShow()
    }

    private fun loadCategories(pl: Playlist, key: String) {
        loadedKey = key
        plId = pl.id
        contentRv.visibility = View.VISIBLE
        say(L.t("browse.loading"))
        Bg.io {
            val list = ArrayList<Cat>()
            list.add(Cat("*", L.t("browse.all")))
            list.add(Cat("#fav", L.t("home.favorites")))
            Repo.store.categories(pl.id, kind).forEach { list.add(Cat(it.id, it.name)) }
            val f = HashSet<String>()
            Repo.store.favorites(pl.id, kind).forEach { f.add(it.id) }
            Bg.ui {
                if (loadedKey != key) return@ui
                favs = f
                cats = list
                selected = 0
                catAdapter.items = list
                select(0)
            }
        }
    }

    private fun select(idx: Int) {
        if (idx !in cats.indices) return
        val old = selected
        selected = idx
        if (old != idx) {
            catAdapter.notifyItemChanged(old)
            catAdapter.notifyItemChanged(idx)
        }
        val cid = cats[idx].id
        val name = cats[idx].name
        val my = ++token
        val id = plId
        Bg.io {
            val s = Repo.store
            val list = when (cid) {
                "*" -> s.items(id, kind, null)
                "#fav" -> s.favorites(id, kind)
                else -> s.items(id, kind, cid)
            }
            Bg.ui {
                if (my != token) return@ui
                shown = list
                header.text = name
                countText.text = L.num(list.size)
                if (kind == LIVE) listAdapter.items = list else gridAdapter.items = list
                contentRv.scrollToPosition(0)
                say(if (list.isEmpty()) L.t(if (cid == "#fav") "fav.empty" else "browse.empty") else null)
            }
        }
    }

    private fun play(item: Item) {
        val pl = Repo.active() ?: return
        val cid = cats.getOrNull(selected)?.id ?: "*"
        if (item.kind == LIVE || item.url.isNotEmpty()) Play.item(a, pl, item, cid) else a.push(DetailScreen(a, pl, item))
    }

    private fun toggleFav(item: Item, row: ChannelRow?) {
        val now = Repo.store.toggleFav(plId, item.kind, item.id)
        if (now) favs.add(item.id) else favs.remove(item.id)
        row?.setFav(now)
        Sys.toast(a, L.t(if (now) "fav.added" else "fav.removed"))
        if (cats.getOrNull(selected)?.id == "#fav") select(selected)
    }

    private fun focusContent() {
        contentRv.post {
            val first = contentRv.findViewHolderForAdapterPosition(0)?.itemView
            if (first != null) first.requestFocus() else contentRv.requestFocus()
        }
    }

    override fun focusFirst() {
        if (cats.isEmpty()) {
            if (cta.visibility == View.VISIBLE) cta.requestFocus()
            return
        }
        catRv.post {
            val h = catRv.findViewHolderForAdapterPosition(selected)?.itemView ?: catRv.findViewHolderForAdapterPosition(0)?.itemView
            h?.requestFocus()
        }
    }

    override fun onBack(): Boolean {
        if (contentRv.hasFocus()) {
            focusFirst()
            return true
        }
        return false
    }
}
