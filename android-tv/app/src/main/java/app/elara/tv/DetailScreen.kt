package app.elara.tv

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class EpisodeRow(a: android.content.Context) : LinearLayout(a) {
    private val badge = label(a, "", 18, C.MUTED, true)
    private val title = label(a, "", 19, C.TEXT)
    private val meta = label(a, "", 14, C.MUTED)
    private val state = label(a, "", 14, C.GREEN, true)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = RecyclerView.LayoutParams(-1, u(66))
        setPadding(u(20), u(6), u(20), u(6))
        badge.gravity = Gravity.CENTER
        addView(badge, lp(u(64), -2))
        val col = LinearLayout(a)
        col.orientation = VERTICAL
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(title)
        col.addView(meta, lp(-2, -2).m(0, 3, 0, 0))
        addView(col, lp(0, -2).also { it.weight = 1f })
        addView(state, lp(-2, -2).m(12, 0, 0, 0))
        isClickable = true
        liftOnFocus(1.02f) { paint(it) }
        paint(false)
    }

    private fun paint(f: Boolean) {
        background = if (f) rr(C.FOCUS, 14) else rr(0x14FFFFFF, 14)
        title.setTextColor(if (f) Color.BLACK else C.TEXT)
        badge.setTextColor(if (f) 0xFF55555E.toInt() else C.MUTED)
        meta.setTextColor(if (f) 0xFF55555E.toInt() else C.MUTED)
    }

    fun bind(e: Episode, status: String) {
        badge.text = "E${e.num}"
        title.text = e.title.ifBlank { L.t("detail.episode", e.num) }
        meta.text = if (e.durationSecs > 0) L.t("detail.minutes", (e.durationSecs / 60).toInt()) else ""
        state.text = status
    }
}

/** Movie or series page: artwork, story, and the Play button (or the episode list). */
class DetailScreen(private val a: MainActivity, private val pl: Playlist, private val item: Item) : Screen {
    private val root = LinearLayout(a)
    private val poster = ImageView(a)
    private val posterFrame = FrameLayout(a)
    private val titleV = label(a, item.title, 36, C.TEXT, true)
    private val meta = label(a, "", 18, C.MUTED)
    private val plot = label(a, "", 18, 0xFFCFCFD6.toInt())
    private val playBtn = Pill(a, L.t("detail.play"), true, 22)
    private val restartBtn = Pill(a, L.t("detail.restart"), true, 22)
    private val favBtn = Pill(a, "", true, 22)
    private val seasonsRv = horizontalRow(a, 76)
    private val epsRv = RecyclerView(a)
    override val view: View get() = root

    private var info: SeriesInfo? = null
    private var seasons: List<Int> = emptyList()
    private var season = 0
    private var cover = item.img
    private val isSeries = item.kind == SERIES
    private var resumeMs = 0L
    private var target = 0 // series: index of the episode the main button plays

    private val seasonAdapter = ListAdapter<Int>(
        make = {
            Pill(a, "", false, 18).also { p ->
                p.layoutParams = RecyclerView.LayoutParams(-2, -2).also { it.setMargins(u(4), 0, u(4), 0) }
            }
        },
        bind = { v, s, _ ->
            val p = v as Pill
            p.text = L.t("detail.season", s)
            p.selectedLook = s == season
            p.setOnClickListener { pickSeason(s) }
        },
    )
    private val epAdapter = ListAdapter<Episode>(
        make = { EpisodeRow(a) },
        bind = { v, e, _ ->
            (v as EpisodeRow).bind(e, statusOf(e))
            v.setOnClickListener { playEpisode(e) }
        },
    )

    init {
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(u(64), u(36), u(64), 0)
        root.clipChildren = false

        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.clipChildren = false
        posterFrame.roundClip(18)
        posterFrame.background = placeholderFor(item.title, 18)
        poster.scaleType = ImageView.ScaleType.CENTER_CROP
        posterFrame.addView(poster, FrameLayout.LayoutParams(-1, -1))
        head.addView(posterFrame, lp(u(if (isSeries) 170 else 230), u(if (isSeries) 255 else 345)))

        val infoCol = LinearLayout(a)
        infoCol.orientation = LinearLayout.VERTICAL
        infoCol.clipChildren = false
        titleV.maxLines = 2
        infoCol.addView(titleV)
        infoCol.addView(meta, lp(-2, -2).m(0, 10, 0, 0))
        plot.maxLines = if (isSeries) 3 else 6
        plot.ellipsize = android.text.TextUtils.TruncateAt.END
        plot.setLineSpacing(0f, 1.1f)
        infoCol.addView(plot, lp(-1, -2).m(0, 14, 0, 0))
        val buttons = LinearLayout(a)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.clipChildren = false
        buttons.setPadding(0, u(8), 0, u(8))
        buttons.addView(playBtn, lp(-2, -2).m(0, 0, 14, 0))
        buttons.addView(restartBtn, lp(-2, -2).m(0, 0, 14, 0))
        buttons.addView(favBtn)
        restartBtn.visibility = View.GONE
        infoCol.addView(buttons, lp(-2, -2).m(0, 18, 0, 0))
        head.addView(infoCol, lp(0, -2).also { it.weight = 1f; it.setMargins(u(34), 0, 0, 0) })
        root.addView(head, lp(-1, -2))

        if (isSeries) {
            seasonsRv.adapter = seasonAdapter
            seasonsRv.setPadding(0, u(14), 0, u(6))
            root.addView(seasonsRv, lp(-1, u(76)))
            epsRv.layoutManager = LinearLayoutManager(a)
            epsRv.adapter = epAdapter
            epsRv.clipToPadding = false
            epsRv.setPadding(0, u(6), 0, u(40))
            epsRv.itemAnimator = null
            root.addView(epsRv, lp(-1, 0).also { it.weight = 1f })
        }

        playBtn.setOnClickListener { onPlay(false) }
        restartBtn.setOnClickListener { onPlay(true) }
        favBtn.setOnClickListener {
            Repo.store.toggleFav(pl.id, item.kind, item.id)
            updateFav()
        }
        Images.load(poster, cover, u(230), u(345), null)
        updateFav()
    }

    override fun onShow() {
        updateButtons()
        if (info == null && pl.type == SRC_XTREAM) loadInfo()
    }

    override fun focusFirst() {
        playBtn.requestFocus()
    }

    private fun updateFav() {
        favBtn.text = L.t(if (Repo.store.isFav(pl.id, item.kind, item.id)) "detail.inFav" else "detail.addFav")
    }

    private fun loadInfo() {
        val api = XtreamApi(pl.server, pl.user, pl.pass)
        Bg.io {
            try {
                if (isSeries) {
                    val si = api.seriesInfo(item.id)
                    Bg.ui { onSeries(si) }
                } else {
                    val vi = api.vodInfo(item.id)
                    Bg.ui { onVod(vi) }
                }
            } catch (e: Exception) {
                Bg.ui { plot.text = Repo.friendly(e) }
            }
        }
    }

    private fun onVod(v: VodInfo) {
        plot.text = v.plot
        val bits = ArrayList<String>()
        if (v.rating.isNotBlank() && v.rating != "0") bits.add(L.t("detail.rating", v.rating))
        if (v.year.isNotBlank()) bits.add(v.year)
        if (v.duration.isNotBlank()) bits.add(v.duration)
        if (v.genre.isNotBlank()) bits.add(v.genre)
        meta.text = bits.joinToString("  •  ")
    }

    private fun onSeries(si: SeriesInfo) {
        info = si
        plot.text = si.plot
        val bits = ArrayList<String>()
        if (si.rating.isNotBlank() && si.rating != "0") bits.add(L.t("detail.rating", si.rating))
        if (si.genre.isNotBlank()) bits.add(si.genre)
        meta.text = bits.joinToString("  •  ")
        if (cover.isBlank() && si.img.isNotBlank()) {
            cover = si.img
            Images.load(poster, cover, u(230), u(345), null)
        }
        seasons = si.episodes.map { it.season }.distinct().sorted()
        // open on the season that was watched last
        val last = si.episodes.mapNotNull { e -> Repo.store.hist(pl.id, "2:${e.id}")?.let { e to it.ts } }.maxByOrNull { it.second }?.first
        season = last?.season ?: seasons.firstOrNull() ?: 0
        seasonAdapter.items = seasons
        pickSeason(season)
        updateButtons()
    }

    private fun pickSeason(s: Int) {
        val si = info ?: return
        val old = season
        season = s
        epAdapter.items = si.episodes.filter { it.season == s }
        seasonAdapter.notifyItemChanged(seasons.indexOf(old))
        seasonAdapter.notifyItemChanged(seasons.indexOf(s))
    }

    private fun statusOf(e: Episode): String {
        val h = Repo.store.hist(pl.id, "2:${e.id}") ?: return ""
        return if (h.dur > 0 && h.pos >= h.dur * 95 / 100) L.t("detail.watched") else if (h.pos > 30_000) Sys.mmss(h.pos) else ""
    }

    /** Works out what the main button does now: play / resume, and for series which episode. */
    private fun updateButtons() {
        if (!isSeries) {
            resumeMs = Play.resumePoint(pl.id, "1:${item.id}")
            playBtn.text = if (resumeMs > 0) L.t("detail.resume", Sys.mmss(resumeMs)) else L.t("detail.play")
            restartBtn.visibility = if (resumeMs > 0) View.VISIBLE else View.GONE
            return
        }
        val eps = info?.episodes ?: run { playBtn.text = L.t("detail.play"); return }
        if (eps.isEmpty()) return
        var lastIdx = -1
        var lastTs = 0L
        eps.forEachIndexed { i, e ->
            val h = Repo.store.hist(pl.id, "2:${e.id}")
            if (h != null && h.ts > lastTs) { lastTs = h.ts; lastIdx = i }
        }
        target = 0
        resumeMs = 0
        if (lastIdx >= 0) {
            val h = Repo.store.hist(pl.id, "2:${eps[lastIdx].id}")!!
            val finished = h.dur > 0 && h.pos >= h.dur * 95 / 100
            if (!finished) { target = lastIdx; resumeMs = Play.resumePoint(pl.id, h.key) } else target = (lastIdx + 1).coerceAtMost(eps.size - 1)
        }
        val e = eps[target]
        playBtn.text = L.t(if (resumeMs > 0) "detail.resumeEp" else "detail.playEp", e.season, e.num)
        epAdapter.items = epAdapter.items // refresh the watched marks
        restartBtn.visibility = View.GONE
    }

    private fun onPlay(fromStart: Boolean) {
        if (!isSeries) {
            Play.item(a, pl, item, fromStart = fromStart)
        } else {
            val eps = info?.episodes ?: return
            if (eps.isEmpty()) return
            startEpisodes(eps, target, if (fromStart) 0L else resumeMs)
        }
    }

    private fun playEpisode(e: Episode) {
        val eps = info?.episodes ?: return
        val idx = eps.indexOf(e)
        startEpisodes(eps, idx, Play.resumePoint(pl.id, "2:${e.id}"))
    }

    private fun startEpisodes(eps: List<Episode>, idx: Int, start: Long) {
        val q = eps.map { e ->
            QItem("2:${e.id}", "${item.title}  S${e.season} E${e.num}", e.img.ifBlank { cover }, pl.episodeUrl(e))
        }
        Play.vod(a, pl.id, q, idx, start)
    }
}
