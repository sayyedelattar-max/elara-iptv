package app.elara.tv

import android.text.InputType
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.IOException
import java.util.UUID

/** Add a playlist: Xtream login or an M3U link, with a button to reveal the password while typing. */
class PlaylistFormScreen(private val a: MainActivity) : Screen {
    private val scroll = ScrollView(a)
    private val col = LinearLayout(a)
    override val view: View get() = scroll

    private var xtream = true
    private val name = styledField(a, L.t("form.name"))
    private val server = styledField(a, L.t("form.server"))
    private val user = styledField(a, L.t("form.user"))
    private val pass = styledField(a, L.t("form.pass"))
    private val m3u = styledField(a, L.t("form.m3u"))
    private val eye = IconView(a, Icons.EYE, C.TEXT)
    private val eyeBox = LinearLayout(a)
    private val xtreamFields = LinearLayout(a)
    private val m3uFields = LinearLayout(a)
    private val status = label(a, "", 17, C.RED)
    private val typeX = Pill(a, L.t("form.xtream"), false, 19)
    private val typeM = Pill(a, L.t("form.m3uType"), false, 19)
    private val save = Pill(a, L.t("form.save"), true, 22)
    private val test = Pill(a, L.t("form.test"), true, 22)
    private var showPass = false
    private var busy = false

    init {
        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(0, u(30), 0, u(40))
        scroll.addView(col, android.view.ViewGroup.LayoutParams(-1, -2))

        val w = u(720)
        col.addView(label(a, L.t("form.title"), 34, C.TEXT, true), lp(w, -2).m(0, 0, 0, 18))

        val types = LinearLayout(a)
        types.orientation = LinearLayout.HORIZONTAL
        types.addView(typeX, lp(-2, -2).m(0, 0, 10, 0))
        types.addView(typeM)
        typeX.setOnClickListener { setType(true) }
        typeM.setOnClickListener { setType(false) }
        col.addView(types, lp(w, -2).m(0, 0, 0, 14))

        name.setText(L.t("form.defaultName"))
        name.inputType = InputType.TYPE_CLASS_TEXT
        col.addView(name, lp(w, -2).m(0, 0, 0, 12))

        xtreamFields.orientation = LinearLayout.VERTICAL
        server.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        user.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        pass.transformationMethod = PasswordTransformationMethod.getInstance()
        pass.imeOptions = EditorInfo.IME_ACTION_DONE
        xtreamFields.addView(server, lp(-1, -2).m(0, 0, 0, 12))
        xtreamFields.addView(user, lp(-1, -2).m(0, 0, 0, 12))

        // password field + eye button
        val passRow = LinearLayout(a)
        passRow.orientation = LinearLayout.HORIZONTAL
        passRow.gravity = Gravity.CENTER_VERTICAL
        passRow.clipChildren = false
        passRow.addView(pass, lp(0, -2).also { it.weight = 1f })
        eyeBox.gravity = Gravity.CENTER
        eyeBox.addView(eye, lp(u(30), u(30)))
        eyeBox.setPadding(u(16), u(12), u(16), u(12))
        eyeBox.isClickable = true
        eyeBox.contentDescription = L.t("form.show")
        eyeBox.liftOnFocus(1.1f) { f ->
            eyeBox.background = if (f) glassFocus(14) else glass(14, true)
        }
        eyeBox.background = glass(14, true)
        eyeBox.setOnClickListener { togglePass() }
        passRow.addView(eyeBox, lp(-2, -2).m(10, 0, 0, 0))
        xtreamFields.addView(passRow, lp(-1, -2).m(0, 0, 0, 12))
        col.addView(xtreamFields, lp(w, -2))

        m3uFields.orientation = LinearLayout.VERTICAL
        m3u.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        m3u.imeOptions = EditorInfo.IME_ACTION_DONE
        m3uFields.addView(m3u, lp(-1, -2).m(0, 0, 0, 12))
        col.addView(m3uFields, lp(w, -2))

        status.maxLines = 3
        col.addView(status, lp(w, -2).m(0, 4, 0, 10))
        val buttons = LinearLayout(a)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.addView(save, lp(-2, -2).m(0, 0, 14, 0))
        val cancel = Pill(a, L.t("common.cancel"), true, 22)
        cancel.setOnClickListener { a.pop() }
        buttons.addView(cancel, lp(-2, -2).m(0, 0, 14, 0))
        buttons.addView(test)
        test.setOnClickListener { runTest() }
        col.addView(buttons, lp(w, -2))
        save.setOnClickListener { submit() }
        setType(true)
    }

    override fun focusFirst() {
        (if (xtream) server else m3u).requestFocus()
    }

    private fun setType(x: Boolean) {
        xtream = x
        typeX.selectedLook = x
        typeM.selectedLook = !x
        xtreamFields.visibility = if (x) View.VISIBLE else View.GONE
        m3uFields.visibility = if (x) View.GONE else View.VISIBLE
        status.text = ""
    }

    private fun togglePass() {
        showPass = !showPass
        val pos = pass.selectionEnd
        pass.transformationMethod = if (showPass) HideReturnsTransformationMethod.getInstance() else PasswordTransformationMethod.getInstance()
        pass.setSelection(pos.coerceIn(0, pass.text.length))
        eye.kind = if (showPass) Icons.EYE_OFF else Icons.EYE
        eye.invalidate()
    }

    /** Shows what happens between this TV and the server, step by step. */
    private fun runTest() {
        if (busy) return
        val srv = Net.normalizeServer(server.text.toString())
        val url: String
        val shown: String
        if (xtream) {
            if (srv.isEmpty()) { status.setTextColor(C.RED); status.text = L.t("form.missing"); return }
            url = "$srv/player_api.php?username=" + java.net.URLEncoder.encode(user.text.toString().trim(), "UTF-8") + "&password=" + java.net.URLEncoder.encode(pass.text.toString(), "UTF-8")
            shown = "$srv/player_api.php?username=…&password=…"
        } else {
            url = m3u.text.toString().trim()
            if (!url.startsWith("http", true)) { status.setTextColor(C.RED); status.text = L.t("form.badUrl"); return }
            shown = url.substringBefore('?')
        }
        busy = true
        status.setTextColor(C.MUTED)
        status.text = L.t("form.testing")
        Bg.io {
            val report = try { Net.diagnose(a, url, shown) } catch (e: Exception) { "Test failed: ${e.javaClass.simpleName}: ${e.message}" }
            Bg.ui {
                busy = false
                status.text = ""
                val d = android.app.AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert).setTitle(L.t("form.test")).setMessage(report).setPositiveButton("OK", null).create()
                d.window?.decorView?.layoutDirection = View.LAYOUT_DIRECTION_LTR
                d.show()
            }
        }
    }

    private fun submit() {
        if (busy) return
        val nm = name.text.toString().trim().ifEmpty { L.t("form.defaultName") }
        val type = if (xtream) SRC_XTREAM else SRC_M3U
        val srv = Net.normalizeServer(server.text.toString())
        val us = user.text.toString().trim()
        val pw = pass.text.toString()
        val url = m3u.text.toString().trim()
        if (xtream && (srv.isEmpty() || us.isEmpty() || pw.isEmpty())) { status.text = L.t("form.missing"); return }
        if (!xtream && !(url.startsWith("http://", true) || url.startsWith("https://", true))) { status.text = L.t("form.badUrl"); return }
        busy = true
        status.setTextColor(C.MUTED)
        status.text = L.t("form.checking")
        Bg.io {
            var err: String? = null
            try {
                if (xtream) {
                    val acc = XtreamApi(srv, us, pw).account()
                    if (!acc.ok) throw IOException(acc.message)
                }
            } catch (e: Exception) {
                err = Repo.friendly(e)
            }
            if (err != null) {
                Bg.ui { busy = false; status.setTextColor(C.RED); status.text = err }
                return@io
            }
            val pl = Playlist(UUID.randomUUID().toString(), nm, type, if (xtream) srv else "", if (xtream) us else "", if (xtream) pw else "", if (xtream) "" else url)
            Repo.save(pl)
            Repo.setActive(pl.id)
            Bg.ui {
                busy = false
                a.pop()
                Repo.sync(pl) { e -> if (e != null) Sys.toast(a, e) }
            }
        }
    }
}
