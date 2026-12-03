package app.elara.tv

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

fun styledField(a: android.content.Context, hint: String, size: Number = 20): EditText {
    val et = EditText(a)
    et.hint = hint
    et.setHintTextColor(C.MUTED)
    et.setTextColor(C.TEXT)
    et.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, u(size).toFloat())
    et.setSingleLine(true)
    et.setPadding(u(20), u(14), u(20), u(14))
    et.background = rr(C.SURFACE2, 14)
    et.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    et.setOnFocusChangeListener { v, f -> v.background = if (f) rr(0x33FFFFFF, 14, 3, C.FOCUS) else rr(C.SURFACE2, 14) }
    et.imeOptions = EditorInfo.IME_ACTION_NEXT
    return et
}

class SearchScreen(private val a: MainActivity) : Screen {
    private val root = LinearLayout(a)
    private val input = styledField(a, L.t("search.hint"), 24)
    private val scroll = ScrollView(a)
    private val col = LinearLayout(a)
    private val hint = label(a, L.t("search.type"), 20, C.MUTED)
    override val view: View get() = root

    private var token = 0
    private val run = object : Runnable {
        var q = ""
        override fun run() = search(q)
    }

    init {
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(u(56), u(20), u(56), 0)
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        root.addView(input, lp(-1, -2))
        scroll.isVerticalScrollBarEnabled = false
        scroll.clipChildren = false
        col.orientation = LinearLayout.VERTICAL
        col.clipChildren = false
        scroll.addView(col)
        root.addView(scroll, lp(-1, 0).also { it.weight = 1f }.m(-56, 12, -56, 0))
        col.addView(hint, lp(-2, -2).m(56, 24, 56, 0))
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                Bg.cancel(run)
                run.q = s?.toString()?.trim() ?: ""
                Bg.later(380, run)
            }
        })
    }

    override fun focusFirst() {
        input.requestFocus()
    }

    private fun search(q: String) {
        val pl = Repo.active()
        val my = ++token
        if (pl == null || q.length < 2) {
            col.removeAllViews()
            hint.text = L.t(if (pl == null) "browse.nolist" else "search.type")
            col.addView(hint, lp(-2, -2).m(56, 24, 56, 0))
            return
        }
        Bg.io {
            val live = Repo.store.search(pl.id, q, LIVE, 40)
            val movies = Repo.store.search(pl.id, q, MOVIE, 40)
            val series = Repo.store.search(pl.id, q, SERIES, 40)
            Bg.ui {
                if (my != token) return@ui
                col.removeAllViews()
                if (live.isEmpty() && movies.isEmpty() && series.isEmpty()) {
                    hint.text = L.t("search.none")
                    col.addView(hint, lp(-2, -2).m(56, 24, 56, 0))
                    return@ui
                }
                section(pl, L.t("tab.live"), live, true)
                section(pl, L.t("tab.movies"), movies, false)
                section(pl, L.t("tab.series"), series, false)
            }
        }
    }

    private fun section(pl: Playlist, title: String, items: List<Item>, live: Boolean) {
        if (items.isEmpty()) return
        val t = label(a, "$title  ·  ${items.size}", 22, C.TEXT, true)
        t.setPadding(u(56), u(20), u(56), 0)
        col.addView(t)
        val rv = horizontalRow(a, if (live) 200 else 312)
        rv.adapter = ListAdapter<Item>(
            make = { if (live) Poster(a, 250, 140, fitLogo = true) else Poster(a, 150, 225) },
            bind = { v, entry, _ ->
                (v as Poster).bind(entry.title, entry.img)
                v.setOnClickListener {
                    if (entry.kind == LIVE || entry.url.isNotEmpty()) Play.item(a, pl, entry) else a.push(DetailScreen(a, pl, entry))
                }
            },
        ).also { it.items = items }
        col.addView(rv)
    }
}
