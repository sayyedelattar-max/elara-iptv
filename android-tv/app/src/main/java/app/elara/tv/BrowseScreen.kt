package app.elara.tv

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** A line in the category list: name and how many items, lit up when focused. */
class CatRow(a: android.content.Context) : LinearLayout(a) {
    private val name = label(a, "", 19, C.MUTED)
    private val count = label(a, "", 14, C.MUTED)
    var open = false
        set(v) { field = v; paint(hasFocus()) }
    private var dim = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = RecyclerView.LayoutParams(-1, u(56))
        setPadding(u(20), 0, u(18), 0)
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        addView(name, lp(0, -2).also { it.weight = 1f })
        addView(count, lp(-2, -2).m(10, 0, 0, 0))
        isFocusable = true
        isClickable = true
        setOnFocusChangeListener { _, f -> paint(f) }
        paint(false)
    }

    fun bind(text: String, n: Int, hidden: Boolean) {
        name.text = if (hidden) text + "  (" + L.t("cat.hidden") + ")" else text
        count.text = if (n > 0) L.num(n) else ""
        dim = hidden
        paint(hasFocus())
    }

    fun paint(focused: Boolean) {
        alpha = if (dim && !focused) 0.5f else 1f
        when {
            focused -> { background = glassFocus(14); name.setTextColor(C.TEXT); name.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            open -> { background = glass(14, true); name.setTextColor(C.TEXT); name.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            else -> { background = null; name.setTextColor(C.MUTED); name.typeface = Typeface.DEFAULT }
        }
        count.setTextColor(C.MUTED)
    }
}

/** One channel in a list: number, logo, name, quality tag, star. */
class ChannelRow(private val a: android.content.Context) : LinearLayout(a) {
    private val num = label(a, "", 16, C.MUTED)
    private val logo = ImageView(a)
    private val mono = label(a, "", 20, C.MUTED, true)
    private val name = label(a, "", 20, C.TEXT)
    private val epg = label(a, "", 14, C.MUTED)
    private var boundId = ""
    private val epgAsk = Runnable { }
    private val tag = label(a, "", 12, C.TEXT, true)
    private val star = IconView(a, Icons.STAR_FILLED, 0xFFFFD60A.toInt())
    private var moving = false
    private var title = ""
    private var img = ""

    /** Called with true / false as the remote arrives on / leaves this row. */
    var focusCb: ((Boolean) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = RecyclerView.LayoutParams(-1, u(78))
        setPadding(u(18), u(6), u(18), u(6))
        num.gravity = Gravity.CENTER
        addView(num, lp(u(44), -2))
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logo.setPadding(u(4), u(4), u(4), u(4))
        val box = FrameLayout(a)
        box.background = rr(0x22FFFFFF, 10)
        mono.gravity = Gravity.CENTER
        box.addView(mono, FrameLayout.LayoutParams(-1, -1))
        box.addView(logo, FrameLayout.LayoutParams(-1, -1))
        addView(box, lp(u(80), u(54)).m(6, 0, 16, 0))
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        epg.maxLines = 1
        epg.ellipsize = android.text.TextUtils.TruncateAt.END
        val texts = LinearLayout(a)
        texts.orientation = VERTICAL
        texts.addView(name)
        texts.addView(epg, lp(-1, -2).m(0, 3, 0, 0))
        addView(texts, lp(0, -2).also { it.weight = 1f })
        tag.setPadding(u(9), u(3), u(9), u(3))
        tag.background = rr(0x33FFFFFF, 7, 1, C.STROKE)
        addView(tag, lp(-2, -2).m(10, 0, 0, 0))
        addView(star, lp(u(24), u(24)).m(12, 0, 4, 0))
        isClickable = true
        liftOnFocus(1.02f) { paint(it); if (it) Ambient.focus(title, img); focusCb?.invoke(it) }
        paint(false)
    }

    private fun paint(focused: Boolean) {
        background = when {
            moving -> rr((C.ACCENT and 0x00FFFFFF) or 0x40000000, 14, 3, C.ACCENT)
            focused -> glassFocus(14)
            else -> glass(14)
        }
    }

    fun bind(index: Int, row: Row, pl: Playlist, fav: Boolean) {
        val v = row.pick(pl.id)
        num.text = (index + 1).toString()
        name.text = row.name
        val t = row.bestTag()
        tag.text = if (row.multi) (if (t.isEmpty()) "×" + row.variants.size else t) else ""
        tag.visibility = if (row.multi) View.VISIBLE else View.GONE
        title = row.name
        img = v.item.img.ifBlank { row.variants[0].item.img }
        mono.text = initials(row.name)
        mono.visibility = View.VISIBLE
        Images.load(logo, img, u(80), u(54), null) { mono.visibility = View.GONE }
        // what is on now: asked for only once the row has rested on screen for a moment (so fast scrolling asks for nothing)
        boundId = v.item.id
        val id = boundId
        val shown = Epg.known(pl, id)
        epg.text = shown?.firstOrNull()?.title ?: ""
        if (shown == null) {
            epg.postDelayed({
                if (boundId == id) Epg.load(pl, id) { list -> if (boundId == id) epg.text = list.firstOrNull()?.title ?: "" }
            }, 300)
        }
        star.visibility = if (fav) View.VISIBLE else View.INVISIBLE
    }

    fun setFav(f: Boolean) { star.visibility = if (f) View.VISIBLE else View.INVISIBLE }

    fun setMoving(m: Boolean) { moving = m; paint(hasFocus()) }

    /** Marks the channel that is on screen right now. */
    fun setPlaying(on: Boolean) {
        name.setTextColor(if (on) C.ACCENT else C.TEXT)
        name.typeface = if (on) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
    }
}

class BrowseScreen(private val a: MainActivity, private val kind: Int) : Screen {
    private val root = LinearLayout(a)
    private val catRv = RecyclerView(a)
    private val right = LinearLayout(a)
    private val header = label(a, "", 26, C.TEXT, true)
    private val countText = label(a, "", 16, C.MUTED)
    private val sortPill = Pill(a, "", true, 16)
    private val viewPill = Pill(a, "", true, 16)
    private val editPill = Pill(a, L.t("cat.edit"), true, 16)
    private val contentRv = RecyclerView(a)
    private val message = label(a, "", 20, C.MUTED)
    private val cta = Pill(a, L.t("home.add"), true, 22)
    private var msgBox: View? = null
    override val view: View get() = root

    private class CatItem(val id: String, val name: String, val count: Int, val hidden: Boolean, val real: Boolean)

    private var pl: Playlist? = null
    private var cats: List<CatItem> = emptyList()
    private var selected = 0
    private var selectedId = Lists.ALL
    private var token = 0
    private var loadedKey = ""
    private var favs: HashSet<String> = HashSet()
    private var rows: List<Row> = emptyList()
    private var items: List<Item> = emptyList()
    private var moving = -1
    private val pane: LivePane? = if (kind == LIVE) LivePane(a) else null
    private var preview: LivePreview? = null
    private val paneRun = object : Runnable {
        var row: Row? = null
        override fun run() { showPane(row) }
    }
    private val previewRun = object : Runnable {
        var url = ""
        override fun run() { preview?.start(url) }
    }

    private val pending = object : Runnable {
        var idx = 0
        override fun run() = select(idx)
    }

    private val catAdapter = ListAdapter<CatItem>(
        make = { CatRow(a) },
        bind = { v, c, pos ->
            val r = v as CatRow
            r.bind(c.name, c.count, c.hidden)
            r.open = pos == selected
            r.setOnFocusChangeListener { _, f ->
                r.paint(f)
                if (f) { stopPreview(); pending.idx = pos; Bg.cancel(pending); Bg.later(260, pending) }
            }
            r.setOnClickListener { Bg.cancel(pending); select(pos); focusContent() }
        },
    )

    private val listAdapter = ListAdapter<Row>(
        make = { ChannelRow(a) },
        bind = { v, row, pos ->
            val r = v as ChannelRow
            val p = pl ?: return@ListAdapter
            r.bind(pos, row, p, Lists.isFav(row, favs))
            r.setMoving(pos == moving)
            r.focusCb = { f -> if (f) onRowFocus(row, pos) }
            r.setOnClickListener { if (moving >= 0) endMove(true) else playRow(row) }
        },
    )

    private val gridAdapter = ListAdapter<Item>(
        make = { Poster(a, 150, 225) },
        bind = { v, item, _ ->
            val p = v as Poster
            p.bind(item.title, item.img)
            p.setOnClickListener { open(item) }
            p.tag = item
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
        root.addView(catRv, lp(u(270), -1))

        right.orientation = LinearLayout.VERTICAL
        right.clipChildren = false
        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.clipChildren = false
        head.setPadding(u(24), u(4), u(24), u(4))
        head.addView(header, lp(0, -2).also { it.weight = 1f })
        head.addView(countText, lp(-2, -2).m(0, 0, 14, 0))
        editPill.setOnClickListener { cats.getOrNull(selected)?.let { catMenu(it) } }
        head.addView(editPill, lp(-2, -2).m(0, 0, 8, 0))
        if (kind == LIVE) {
            head.addView(sortPill, lp(-2, -2).m(0, 0, 8, 0))
            head.addView(viewPill, lp(-2, -2))
            sortPill.setOnClickListener {
                Prefs.sort = when (Prefs.sort) { "provider" -> "az"; "az" -> "mine"; else -> "provider" }
                updatePills()
                reloadAll()
            }
            viewPill.setOnClickListener {
                Prefs.mergeLines = !Prefs.mergeLines
                updatePills()
                reloadAll()
            }
        }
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
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        message.gravity = Gravity.CENTER
        box.addView(message)
        cta.setOnClickListener { a.openAddPlaylist() }
        box.addView(cta, lp(-2, -2).m(0, 22, 0, 0))
        frame.addView(box, FrameLayout.LayoutParams(-1, -1))
        box.visibility = View.GONE
        msgBox = box
        right.addView(frame, lp(-1, 0).also { it.weight = 1f })
        root.addView(right, lp(0, -1).also { it.weight = 1f })
        pane?.let { pn ->
            root.addView(pn, lp(u(400), -1).m(8, 0, 0, 0))
            pn.onPick = { row, v -> pickFromPane(row, v) }
            pn.onFav = { row -> toggleFav(row, null); showPane(row) }
            pn.onMore = { row -> rowMenu(row, focusedPos, null) }
            preview = LivePreview(a, pn.surface) { pn.previewShown() }
        }
        updatePills()
    }

    private fun updatePills() {
        sortPill.text = L.t("ord.sort") + ": " + L.t("ord." + Prefs.sort)
        viewPill.text = L.t(if (Prefs.mergeLines) "mrg.channels" else "mrg.provider")
    }

    private fun say(text: String?, withButton: Boolean = false) {
        msgBox?.visibility = if (text == null) View.GONE else View.VISIBLE
        message.text = text ?: ""
        cta.visibility = if (withButton) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ loading

    override fun onShow() {
        val p = Repo.active()
        pl = p
        if (p == null) {
            catAdapter.items = emptyList()
            contentRv.visibility = View.INVISIBLE
            header.text = ""
            countText.text = ""
            say(L.t("browse.nolist"), true)
            return
        }
        val key = p.id + ":" + p.synced
        if (key != loadedKey) reloadAll()
    }

    override fun onDataChanged() {
        loadedKey = ""
        onShow()
    }

    /** Re-reads categories and the open list (after a sort / view / hide / move change, or a library refresh). */
    private fun reloadAll() {
        val p = pl ?: return
        loadedKey = p.id + ":" + p.synced
        val hadFocus = catRv.hasFocus()
        contentRv.visibility = View.VISIBLE
        if (items.isEmpty() && rows.isEmpty()) say(L.t("browse.loading"))
        Bg.io {
            val list = ArrayList<CatItem>()
            val entries = Lists.entries(p, kind)
            val total = if (kind == LIVE) entries.sumOf { it.count } else Repo.store.count(p.id, kind)
            list.add(CatItem(Lists.ALL, L.t("browse.all"), total, false, false))
            list.add(CatItem(Lists.FAV, L.t("home.favorites"), 0, false, false))
            entries.forEach { list.add(CatItem(it.id, it.name, it.count, it.hidden, true)) }
            val f = Lists.favIds(p, kind)
            Bg.ui {
                favs = f
                cats = list
                selected = list.indexOfFirst { it.id == selectedId }.let { if (it < 0) 0 else it }
                selectedId = list[selected].id
                catAdapter.items = list
                catRv.refocus(hadFocus, selected)
                select(selected)
            }
        }
    }

    private fun select(idx: Int) {
        if (idx !in cats.indices) return
        val p = pl ?: return
        val old = selected
        selected = idx
        selectedId = cats[idx].id
        if (old != idx) {
            catAdapter.notifyItemChanged(old)
            catAdapter.notifyItemChanged(idx)
        }
        val cid = cats[idx].id
        val name = cats[idx].name
        val my = ++token
        val hadFocus = contentRv.hasFocus()
        Bg.io {
            val s = Repo.store
            if (kind == LIVE) {
                val list = Lists.live(p, cid)
                Bg.ui {
                    if (my != token) return@ui
                    rows = list
                    items = emptyList()
                    show(name, list.size, cid == Lists.FAV)
                    listAdapter.items = list
                    contentRv.scrollToPosition(0)
                    contentRv.refocus(hadFocus, 0)
                }
            } else {
                val list = when (cid) {
                    Lists.ALL -> {
                        val hidden = HashSet<String>()
                        if (!Prefs.showHidden) s.categories(p.id, kind).filter { it.hidden }.forEach { hidden.add(it.id) }
                        s.items(p.id, kind, null).let { if (hidden.isEmpty()) it else it.filter { i -> i.cid !in hidden } }
                    }
                    Lists.FAV -> s.favorites(p.id, kind)
                    else -> s.itemsIn(p.id, kind, Lists.members(p, kind, cid))
                }
                Bg.ui {
                    if (my != token) return@ui
                    items = list
                    rows = emptyList()
                    show(name, list.size, cid == Lists.FAV)
                    gridAdapter.items = list
                    contentRv.scrollToPosition(0)
                    contentRv.refocus(hadFocus, 0)
                }
            }
        }
    }

    private fun show(name: String, n: Int, fav: Boolean) {
        header.text = name
        countText.text = L.num(n)
        say(if (n == 0) L.t(if (fav) "fav.empty" else "browse.empty") else null)
    }

    // ------------------------------------------------------------------ side pane

    private var focusedRow: Row? = null
    private var focusedPos = -1

    private fun onRowFocus(row: Row, pos: Int) {
        focusedRow = row
        focusedPos = pos
        paneRun.row = row
        Bg.cancel(paneRun)
        Bg.later(120, paneRun)
    }

    private fun showPane(row: Row?) {
        val p = pl ?: return
        stopPreview()
        pane?.show(row, p)
        if (row != null && Prefs.livePreview) {
            val v = row.pick(p.id)
            previewRun.url = if (v.item.url.isEmpty()) p.liveUrl(v.item.id, Prefs.liveHls) else v.item.url
            Bg.cancel(previewRun)
            Bg.later(1300, previewRun) // only when the remote rests on the channel, so scrolling opens nothing
        }
    }

    private fun stopPreview() {
        Bg.cancel(previewRun)
        preview?.stop()
        pane?.previewHidden()
    }

    private fun pickFromPane(row: Row, v: Variant?) {
        val p = pl ?: return
        if (v == null) {
            Prefs.setQualityAuto(p.id, row.key, true)
            Prefs.setQuality(p.id, row.key, "")
        } else {
            Prefs.setQualityAuto(p.id, row.key, false)
            Prefs.setQuality(p.id, row.key, v.item.id)
        }
        playRow(row)
    }

    override fun onPause() {
        stopPreview()
    }

    override fun onHide() {
        stopPreview()
    }

    // ------------------------------------------------------------------ actions

    private fun playRow(row: Row) {
        val p = pl ?: return
        stopPreview()
        val v = row.pick(p.id)
        Play.live(a, p.id, cats.getOrNull(selected)?.id ?: Lists.ALL, v.item.id)
    }

    private fun open(item: Item) {
        val p = pl ?: return
        if (item.url.isNotEmpty()) Play.item(a, p, item) else a.push(DetailScreen(a, p, item))
    }

    private fun toggleFav(row: Row, r: ChannelRow?) {
        val p = pl ?: return
        val now = Lists.toggleFav(p, row, favs)
        r?.setFav(now)
        Sys.toast(a, L.t(if (now) "fav.added" else "fav.removed"))
        if (selectedId == Lists.FAV) select(selected)
    }

    private fun rowMenu(row: Row, pos: Int, r: ChannelRow?) {
        val p = pl ?: return
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        labels.add(L.t(if (Lists.isFav(row, favs)) "menu.unfav" else "menu.fav")); acts.add { toggleFav(row, r) }
        if (row.multi) { labels.add(L.t("quality.pick")); acts.add { Dialogs.quality(a, p, row) { listAdapter.notifyItemChanged(pos) } } }
        val canMove = Prefs.sort == "mine" && selectedId != Lists.ALL && selectedId != Lists.FAV
        if (canMove) { labels.add(L.t("menu.move")); acts.add { startMove(pos) } }
        if (Prefs.sort == "mine" && canMove) { labels.add(L.t("menu.resetOrder")); acts.add { Repo.store.clearOrder(p.id, selectedId); select(selected) } }
        Dialogs.list(a, row.name, labels) { acts[it]() }
    }

    private fun itemMenu(item: Item) {
        val p = pl ?: return
        val on = Repo.store.isFav(p.id, item.kind, item.id)
        Dialogs.list(a, item.title, listOf(L.t(if (on) "menu.unfav" else "menu.fav"))) {
            val now = Repo.store.toggleFav(p.id, item.kind, item.id)
            Sys.toast(a, L.t(if (now) "fav.added" else "fav.removed"))
            if (selectedId == Lists.FAV) select(selected)
        }
    }

    /** Menu key: actions for the category or channel the remote is on. */
    override fun onMenuKey(): Boolean {
        val f = a.currentFocus ?: return false
        if (catRv.hasFocus()) {
            var v: View? = f
            while (v != null && v.parent !== catRv) v = v.parent as? View
            val pos = if (v == null) -1 else catRv.getChildAdapterPosition(v)
            cats.getOrNull(pos)?.let { catMenu(it); return true }
        }
        if (contentRv.hasFocus() && kind == LIVE) {
            val row = focusedRow ?: return false
            rowMenu(row, focusedPos, contentRv.findViewHolderForAdapterPosition(focusedPos)?.itemView as? ChannelRow)
            return true
        }
        if (contentRv.hasFocus()) {
            var v: View? = f
            while (v != null && v.parent !== contentRv) v = v.parent as? View
            (v?.tag as? Item)?.let { itemMenu(it); return true }
        }
        return false
    }

    // ---- moving a channel inside the list (order "Mine")

    private fun startMove(pos: Int) {
        moving = pos
        listAdapter.notifyItemChanged(pos)
        Sys.toast(a, L.t("menu.moveHint"))
    }

    private fun endMove(save: Boolean) {
        val p = pl ?: return
        val was = moving
        moving = -1
        if (was in rows.indices) listAdapter.notifyItemChanged(was)
        if (save) {
            Repo.store.saveOrder(p.id, selectedId, listAdapter.items.map { it.key })
            Sys.toast(a, L.t("menu.saved"))
        }
    }

    override fun onKey(e: KeyEvent): Boolean {
        if (moving < 0) return false
        if (e.action != KeyEvent.ACTION_DOWN) return true
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (moving > 0) { listAdapter.move(moving, moving - 1); moving-- }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (moving < listAdapter.items.size - 1) { listAdapter.move(moving, moving + 1); moving++ }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> endMove(true)
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> endMove(true)
        }
        return true
    }

    // ---- categories: hide, show, move

    private fun catMenu(c: CatItem) {
        val p = pl ?: return
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        if (c.real) {
            labels.add(L.t(if (c.hidden) "cat.show" else "cat.hide")); acts.add { changeCats(c.id) { e, i -> e[i].hidden = !e[i].hidden } }
            labels.add(L.t("cat.top")); acts.add { changeCats(c.id) { e, i -> e.add(0, e.removeAt(i)) } }
            labels.add(L.t("cat.up")); acts.add { changeCats(c.id) { e, i -> if (i > 0) { val x = e.removeAt(i); e.add(i - 1, x) } } }
            labels.add(L.t("cat.down")); acts.add { changeCats(c.id) { e, i -> if (i < e.size - 1) { val x = e.removeAt(i); e.add(i + 1, x) } } }
        }
        labels.add(L.t(if (Prefs.showHidden) "cat.hideHidden" else "cat.showHidden")); acts.add { Prefs.showHidden = !Prefs.showHidden; reloadAll() }
        Dialogs.list(a, c.name, labels) { acts[it]() }
    }

    private class Ent(val id: String, val members: List<String>, var hidden: Boolean)

    /** Applies a change to one category entry, then saves the whole order and hidden flags. */
    private fun changeCats(id: String, change: (MutableList<Ent>, Int) -> Unit) {
        val p = pl ?: return
        Bg.io {
            val all = Lists.entries(p, kind, showHidden = true).map { Ent(it.id, it.members, it.hidden) }.toMutableList()
            val i = all.indexOfFirst { it.id == id }
            if (i >= 0) change(all, i)
            val order = all.flatMap { it.members }
            val hidden = all.filter { it.hidden }.flatMap { it.members }.toSet()
            Repo.store.saveCatPrefs(p.id, kind, order, hidden)
            Lists.version++
            Bg.ui { reloadAll() }
        }
    }

    // ------------------------------------------------------------------ focus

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
