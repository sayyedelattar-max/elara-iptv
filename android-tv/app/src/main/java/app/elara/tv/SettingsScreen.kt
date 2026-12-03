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
        background = if (f) rr(C.FOCUS, 16) else rr(0x14FFFFFF, 16)
        t.setTextColor(if (f) Color.BLACK else C.TEXT)
        v.setTextColor(if (f) 0xFF55555E.toInt() else C.MUTED)
    }

    fun setValue(s: String) { v.text = s }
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
        val fmt = SettingRow(a, L.t("set.liveFormat"), if (Prefs.liveHls) "HLS (m3u8)" else "TS")
        fmt.setOnClickListener { Prefs.liveHls = !Prefs.liveHls; fmt.setValue(if (Prefs.liveHls) "HLS (m3u8)" else "TS") }
        add(fmt)
        val buf = SettingRow(a, L.t("set.buffer"), L.t(if (Prefs.largeBuffer) "set.large" else "set.normal"))
        buf.setOnClickListener { Prefs.largeBuffer = !Prefs.largeBuffer; buf.setValue(L.t(if (Prefs.largeBuffer) "set.large" else "set.normal")) }
        add(buf)
        val asp = SettingRow(a, L.t("set.aspect"), L.t("aspect." + Prefs.aspect))
        asp.setOnClickListener { Prefs.aspect = (Prefs.aspect + 1) % 3; asp.setValue(L.t("aspect." + Prefs.aspect)) }
        add(asp)

        title(L.t("set.about"))
        val ver = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName } catch (e: Exception) { "" }
        val mem = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        val abi = if (Build.VERSION.SDK_INT >= 21) Build.SUPPORTED_ABIS.firstOrNull() ?: "" else ""
        val info = label(a, "Elara IPTV $ver\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MODEL} · $abi · ${mem}MB", 15, C.MUTED)
        info.setLineSpacing(0f, 1.2f)
        info.setPadding(u(8), 0, 0, 0)
        col.addView(info)

        if (focusedIndex >= 0) col.post { col.getChildAt(focusedIndex.coerceAtMost(col.childCount - 1))?.requestFocus() }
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
