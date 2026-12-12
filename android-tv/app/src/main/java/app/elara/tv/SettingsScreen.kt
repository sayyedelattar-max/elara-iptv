package app.elara.tv

import android.app.AlertDialog
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/** A settings line: title on one side, current value on the other. */
class SettingRow(a: android.content.Context, title: String, value: String, badge: String = "") : LinearLayout(a) {
    private val t = label(a, title, 20, C.TEXT)
    private val v = label(a, value, 18, C.MUTED)
    private val b = label(a, badge, 14, Color.BLACK, true)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(u(24), u(16), u(24), u(16))
        addView(t, lp(0, -2).also { it.weight = 1f })
        if (badge.isNotEmpty()) {
            b.setPadding(u(12), u(4), u(12), u(4))
            b.background = rr(C.GREEN, 20)
            addView(b, lp(-2, -2).m(0, 0, 16, 0))
        }
        v.maxLines = 1
        v.ellipsize = android.text.TextUtils.TruncateAt.END
        addView(v, lp(-2, -2))
        isClickable = true
        liftOnFocus(1.02f) { paint(it) }
        paint(false)
    }

    private fun paint(f: Boolean) {
        background = if (f) glassFocus(16) else glass(16)
    }

    fun setValue(s: String) { v.text = s }

    /** Left / right on the remote change the value by one step (the OK key goes to the next value). */
    fun onAdjust(step: (Int) -> Unit) {
        setOnKeyListener { _, code, e ->
            if (e.action == android.view.KeyEvent.ACTION_DOWN && (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT || code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) {
                step(if (code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
                true
            } else {
                false
            }
        }
    }
}

/** A row of colour dots; a dot with two colours shows a small gradient. */
class SwatchRow(private val a: android.content.Context, title: String, private val fills: List<IntArray>, private var selected: Int, private val onPick: (Int) -> Unit) : LinearLayout(a) {
    private val dots = ArrayList<View>()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(u(24), u(12), u(24), u(12))
        background = glass(16)
        addView(label(a, title, 20, C.TEXT), lp(0, -2).also { it.weight = 1f })
        val wrap = LinearLayout(a)
        wrap.clipChildren = false
        for (i in fills.indices) {
            val d = View(a)
            d.isClickable = true
            d.liftOnFocus(1.25f) { paintDot(i) }
            d.setOnClickListener { selected = i; dots.indices.forEach { paintDot(it) }; onPick(i) }
            dots.add(d)
            paintDot(i)
            wrap.addView(d, lp(u(34), u(34)).m(7, 0, 7, 0))
        }
        addView(wrap)
    }

    private fun paintDot(i: Int) {
        val c = fills[i]
        val on = i == selected
        val focused = dots[i].hasFocus()
        val g = if (c.size > 1) android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, c)
        else android.graphics.drawable.GradientDrawable().also { it.setColor(c[0]) }
        g.shape = android.graphics.drawable.GradientDrawable.OVAL
        g.setStroke(u(if (focused) 4 else 3), if (focused) C.FOCUS else if (on) C.TEXT else android.graphics.Color.TRANSPARENT)
        dots[i].background = g
    }

    fun focusSelected() { dots.getOrNull(selected)?.requestFocus() }
}

class SettingsScreen(private val a: MainActivity) : Screen {
    private val scroll = ScrollView(a)
    private val col = LinearLayout(a)
    override val view: View get() = scroll
    private var account: String = ""

    init {
        scroll.isVerticalScrollBarEnabled = false
        scroll.clipChildren = false
        col.orientation = LinearLayout.VERTICAL
        col.clipChildren = false
        col.setPadding(u(180), u(6), u(180), u(50))
        scroll.addView(col, ViewGroup.LayoutParams(-1, -2))
    }

    override fun onShow() = rebuild()
    override fun onDataChanged() = rebuild()

    override fun focusFirst() {
        for (i in 0 until col.childCount) {
            val c = col.getChildAt(i)
            if (c.isFocusable) { c.requestFocus(); return }
        }
    }

    private fun title(text: String) {
        val t = label(a, text, 22, C.TEXT, true)
        t.setPadding(u(8), u(26), 0, u(10))
        col.addView(t)
    }

    private fun add(v: View) {
        col.addView(v, lp(-1, -2).m(0, 0, 0, 8))
    }

    private fun rebuild() {
        val focusedIndex = (0 until col.childCount).firstOrNull { col.getChildAt(it).hasFocus() } ?: -1
        col.removeAllViews()
        val active = Repo.active()
        val all = Repo.playlists()

        title(L.t("set.playlists"))
        for (p in all) {
            val sub = if (p.type == SRC_XTREAM) p.server.removePrefix("http://").removePrefix("https://") else "M3U"
            val r = SettingRow(a, p.name, sub, if (p.id == active?.id) L.t("set.active") else "")
            r.setOnClickListener { playlistMenu(p) }
            add(r)
        }
        val addRow = SettingRow(a, L.t("home.add"), "+")
        addRow.setOnClickListener { a.openAddPlaylist() }
        add(addRow)

        if (active != null) {
            title(L.t("set.library"))
            val busy = Repo.status
            val synced = if (active.synced == 0L) L.t("set.never") else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(active.synced))
            val refresh = SettingRow(a, L.t("set.refresh"), busy ?: L.t("set.updated", synced))
            refresh.setOnClickListener {
                Repo.sync(active) { err -> if (err != null) Sys.toast(a, err) else rebuild() }
            }
            add(refresh)
            if (active.type == SRC_XTREAM) {
                val acc = SettingRow(a, L.t("set.account"), account.ifEmpty { "…" })
                add(acc)
                if (account.isEmpty()) loadAccount(active, acc)
            }
        }

        title(L.t("set.general"))
        val lang = SettingRow(a, L.t("set.language"), L.t("lang." + Prefs.lang))
        lang.setOnClickListener {
            Prefs.lang = when (Prefs.lang) { "auto" -> "ar"; "ar" -> "en"; else -> "auto" }
            a.recreate()
        }
        add(lang)
        val keys = listOf("left", "right", "ok")
        val listKey = SettingRow(a, L.t("set.listKey"), L.t("key." + Prefs.listKey))
        val stepKey = { d: Int ->
            Prefs.listKey = keys[(keys.indexOf(Prefs.listKey) + d + keys.size) % keys.size]
            listKey.setValue(L.t("key." + Prefs.listKey))
        }
        listKey.setOnClickListener { stepKey(1) }
        listKey.onAdjust(stepKey)
        add(listKey)
        val fmt = SettingRow(a, L.t("set.liveFormat"), if (Prefs.liveHls) "HLS (m3u8)" else "TS")
        fmt.setOnClickListener { Prefs.liveHls = !Prefs.liveHls; fmt.setValue(if (Prefs.liveHls) "HLS (m3u8)" else "TS") }
        add(fmt)
        val buf = SettingRow(a, L.t("set.buffer"), L.t(if (Prefs.largeBuffer) "set.large" else "set.normal"))
        buf.setOnClickListener { Prefs.largeBuffer = !Prefs.largeBuffer; buf.setValue(L.t(if (Prefs.largeBuffer) "set.large" else "set.normal")) }
        add(buf)
        val asp = SettingRow(a, L.t("set.aspect"), L.t("aspect." + Prefs.aspect))
        asp.setOnClickListener { Prefs.aspect = (Prefs.aspect + 1) % 3; asp.setValue(L.t("aspect." + Prefs.aspect)) }
        add(asp)

        title(L.t("set.list"))
        val onOff = { b: Boolean -> L.t(if (b) "common.on" else "common.off") }
        val merge = SettingRow(a, L.t("set.mergeLines"), onOff(Prefs.mergeLines))
        merge.setOnClickListener { Prefs.mergeLines = !Prefs.mergeLines; merge.setValue(onOff(Prefs.mergeLines)); listChanged() }
        add(merge)
        val fold = SettingRow(a, L.t("set.foldGroups"), onOff(Prefs.foldGroups))
        fold.setOnClickListener { Prefs.foldGroups = !Prefs.foldGroups; fold.setValue(onOff(Prefs.foldGroups)); listChanged() }
        add(fold)
        val sorts = listOf("provider", "az", "mine")
        val sort = SettingRow(a, L.t("ord.sort"), L.t("ord." + Prefs.sort))
        val stepSort = { d: Int ->
            Prefs.sort = sorts[(sorts.indexOf(Prefs.sort) + d + sorts.size) % sorts.size]
            sort.setValue(L.t("ord." + Prefs.sort)); listChanged()
        }
        sort.setOnClickListener { stepSort(1) }
        sort.onAdjust(stepSort)
        add(sort)
        val hid = SettingRow(a, L.t("set.showHidden"), onOff(Prefs.showHidden))
        hid.setOnClickListener { Prefs.showHidden = !Prefs.showHidden; hid.setValue(onOff(Prefs.showHidden)); listChanged() }
        add(hid)

        val prev = SettingRow(a, L.t("set.livePreview"), onOff(Prefs.livePreview))
        prev.setOnClickListener { Prefs.livePreview = !Prefs.livePreview; prev.setValue(onOff(Prefs.livePreview)) }
        add(prev)

        title(L.t("set.appearance"))
        lateinit var styleRow: SettingRow
        styleRow = SettingRow(a, L.t("set.style"), L.t(if (Prefs.style == 1) "style.apple" else "style.vivid"))
        styleRow.setOnClickListener {
            if (Prefs.style == 0) {
                Prefs.style = 1
                Prefs.themePreset = Theme.APPLE
            } else {
                Prefs.style = 0
                if (Prefs.themePreset == Theme.APPLE) Prefs.themePreset = 0
            }
            restyleKeepingPlace(styleRow)
        }
        add(styleRow)
        lateinit var themes: SwatchRow
        val presetFills = Theme.PRESETS.map { intArrayOf(it.top, it.bottom) } + listOf(intArrayOf(0xFF76767E.toInt(), 0xFF26262A.toInt()))
        themes = SwatchRow(a, L.t("theme.preset"), presetFills, Prefs.themePreset.coerceIn(0, Theme.PRESETS.size)) { i ->
            Prefs.themePreset = i
            restyleKeepingPlace(themes)
        }
        add(themes)
        if (Prefs.themePreset >= Theme.PRESETS.size) {
            // Graphite: pick the tint yourself
            lateinit var swatches: SwatchRow
            val hueFills = Theme.HUES.map { h -> intArrayOf(if (h < 0) 0xFF8A8A92.toInt() else android.graphics.Color.HSVToColor(floatArrayOf(h.toFloat(), 0.55f, 0.92f))) }
            swatches = SwatchRow(a, L.t("theme.tint"), hueFills, Theme.HUES.indexOf(Prefs.themeHue).coerceAtLeast(0)) { i ->
                Prefs.themeHue = Theme.HUES[i]
                restyleKeepingPlace(swatches)
            }
            add(swatches)
        }
        fun stepper(titleKey: String, names: List<String>, get: () -> Int, set: (Int) -> Unit) {
            lateinit var row: SettingRow
            val step = { d: Int ->
                set((get() + d + names.size) % names.size)
                restyleKeepingPlace(row)
            }
            row = SettingRow(a, L.t(titleKey), L.t(names[get().coerceIn(0, names.size - 1)]))
            row.setOnClickListener { step(1) }
            row.onAdjust(step)
            add(row)
        }
        if (Prefs.themePreset >= Theme.PRESETS.size) stepper("theme.strength", (0..3).map { "theme.t$it" }, { Prefs.themeTint }, { Prefs.themeTint = it })
        stepper("theme.brightness", (0..4).map { "theme.l$it" }, { Prefs.themeLevel }, { Prefs.themeLevel = it })
        stepper("theme.glass", (0..2).map { "theme.g$it" }, { Prefs.themeGlass }, { Prefs.themeGlass = it })

        title(L.t("set.remote"))
        val remote = SettingRow(a, L.t("set.remoteUse"), onOff(Prefs.remoteOn))
        remote.setOnClickListener {
            Prefs.remoteOn = !Prefs.remoteOn
            if (Prefs.remoteOn) RemoteBridge.start(a) else RemoteBridge.stop()
            rebuild()
        }
        add(remote)
        if (Prefs.remoteOn) {
            add(SettingRow(a, L.t("set.remoteAddress"), RemoteBridge.address() ?: "—"))
            val pinRow = SettingRow(a, L.t("set.remotePin"), RemoteBridge.pin())
            pinRow.setOnClickListener { Prefs.newRemotePin(); rebuild() }
            add(pinRow)
            val hint = label(a, L.t("set.remoteHint"), 14, C.MUTED)
            hint.setLineSpacing(0f, 1.15f)
            hint.setPadding(u(8), u(4), u(8), 0)
            col.addView(hint)
        }

        title(L.t("set.about"))
        val ver = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName } catch (e: Exception) { "" }
        val mem = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        val abi = if (Build.VERSION.SDK_INT >= 21) Build.SUPPORTED_ABIS.firstOrNull() ?: "" else ""
        val info = label(a, "Elara IPTV $ver\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MODEL} · $abi · ${mem}MB", 15, C.MUTED)
        info.setLineSpacing(0f, 1.2f)
        info.setPadding(u(8), 0, 0, 0)
        col.addView(info)
        val pics = label(a, L.t("set.images", Images.loaded, Images.failedCount) + (if (Images.lastError.isNotEmpty()) "\n" + Images.lastError else ""), 13, C.MUTED)
        pics.setPadding(u(8), u(8), 0, 0)
        col.addView(pics)
        val crash = CrashLog.last()
        if (crash != null) {
            title(L.t("set.lastError"))
            val t = label(a, crash, 13, C.MUTED)
            t.setPadding(u(8), 0, 0, u(8))
            col.addView(t)
            val clear = SettingRow(a, L.t("set.clear"), "")
            clear.setOnClickListener { CrashLog.clear(); rebuild() }
            add(clear)
        }

        val want = if (Resume.focusRow >= 0) Resume.focusRow else focusedIndex
        Resume.focusRow = -1
        if (want >= 0) col.post {
            val c = col.getChildAt(want.coerceAtMost(col.childCount - 1))
            if (c is SwatchRow) c.focusSelected() else c?.requestFocus()
        }
    }

    private fun listChanged() {
        a.listOptionsChanged()
    }

    /** Applies the look and rebuilds the app, then puts the remote back on the same row. */
    private fun restyleKeepingPlace(row: View) {
        Resume.focusRow = col.indexOfChild(row)
        a.restyle()
    }

    private fun loadAccount(p: Playlist, row: SettingRow) {
        Bg.io {
            val text = try {
                val acc = XtreamApi(p.server, p.user, p.pass).account()
                val exp = if (acc.expires > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(acc.expires)) else L.t("set.unlimited")
                "${acc.status}  ·  ${L.t("set.expires")} $exp  ·  ${acc.activeConnections}/${acc.maxConnections}"
            } catch (e: Exception) {
                Repo.friendly(e)
            }
            Bg.ui { account = text; row.setValue(text) }
        }
    }

    private fun playlistMenu(p: Playlist) {
        val items = arrayOf(L.t("set.use"), L.t("set.refresh"), L.t("set.delete"))
        val d = AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert).setTitle(p.name).setItems(items) { _, which ->
            when (which) {
                0 -> { Repo.setActive(p.id); account = ""; rebuild() }
                1 -> Repo.sync(p) { err -> if (err != null) Sys.toast(a, err) else rebuild() }
                2 -> confirmDelete(p)
            }
        }.create()
        d.window?.decorView?.layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        d.show()
    }

    private fun confirmDelete(p: Playlist) {
        val d = AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
            .setMessage(L.t("set.deleteAsk", p.name))
            .setPositiveButton(L.t("set.delete")) { _, _ -> Repo.delete(p.id); account = ""; rebuild() }
            .setNegativeButton(L.t("common.cancel"), null)
            .create()
        d.window?.decorView?.layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        d.show()
    }
}
