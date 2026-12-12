package app.elara.tv

import android.content.Context
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** A small muted live picture of the channel the remote is on. Off unless the viewer turned it on. */
class LivePreview(private val ctx: Context, private val surface: SurfaceView, private val onFirstFrame: () -> Unit) {
    private var player: ExoPlayer? = null

    fun start(url: String) {
        stop()
        val lc = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2_500, 6_000, 1_000, 2_000)
            .setTargetBufferBytes(6 * 1024 * 1024)
            .build()
        val http = DefaultHttpDataSource.Factory().setUserAgent(Net.UA).setConnectTimeoutMs(6_000).setReadTimeoutMs(8_000).setAllowCrossProtocolRedirects(true)
        val ex = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
        val p = ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
            .setLoadControl(lc)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http, ex))
            .build()
        p.volume = 0f
        p.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { onFirstFrame() }
        })
        p.setVideoSurfaceView(surface)
        val b = MediaItem.Builder().setUri(url)
        if (url.substringBefore('?').endsWith(".m3u8", true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        p.setMediaItem(b.build(), androidx.media3.common.C.TIME_UNSET)
        p.playWhenReady = true
        p.prepare()
        player = p
    }

    fun stop() {
        player?.let {
            it.clearVideoSurfaceView(surface)
            it.release()
        }
        player = null
    }
}

/** The pane beside the channel list: a big picture, the name, and the qualities to choose from. */
class LivePane(private val a: MainActivity) : LinearLayout(a) {
    private val card = FrameLayout(a)
    private val logo = ImageView(a)
    private val mono = label(a, "", 44, C.MUTED, true)
    val surface = SurfaceView(a)
    private val nameV = label(a, "", 24, C.TEXT, true)
    private val sub = label(a, "", 15, C.MUTED)
    private val nowHead = label(a, "", 14, C.MUTED, true)
    private val nowTitle = label(a, "", 18, C.TEXT)
    private val nextLine = label(a, "", 14, C.MUTED)
    private val qTitle = label(a, L.t("quality.title"), 16, C.MUTED, true)
    private val qRv = RecyclerView(a)
    private val hint = label(a, L.t("pane.hint"), 14, C.MUTED)
    private var row: Row? = null
    var onPick: ((Row, Variant?) -> Unit)? = null
    var onFav: ((Row) -> Unit)? = null
    var onMore: ((Row) -> Unit)? = null
    private val favBtn = Pill(a, "", true, 15)
    private val moreBtn = Pill(a, L.t("menu.more"), true, 15)

    private val qAdapter = ListAdapter<Variant?>(
        make = { CatRow(a) },
        bind = { v, q, _ ->
            val r = v as CatRow
            val cur = row ?: return@ListAdapter
            val pl = Repo.active()
            val auto = pl == null || Prefs.qualityAuto(pl.id, cur.key)
            val picked = if (pl == null) null else cur.pick(pl.id)
            r.bind(if (q == null) L.t("quality.autoShort") else q.label + (if (q.hevc) "  H.265" else ""), 0, false)
            r.open = if (q == null) auto else (!auto && picked != null && q.item.id == picked.item.id)
            r.setOnFocusChangeListener { _, f -> r.paint(f) }
            r.setOnClickListener { onPick?.invoke(cur, q) }
        },
    )

    init {
        orientation = VERTICAL
        clipChildren = false
        setPadding(u(8), u(4), u(8), 0)
        card.background = glass(18, true)
        card.roundClip(18)
        mono.gravity = Gravity.CENTER
        card.addView(mono, FrameLayout.LayoutParams(-1, -1))
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logo.setPadding(u(26), u(20), u(26), u(20))
        card.addView(logo, FrameLayout.LayoutParams(-1, -1))
        surface.visibility = View.GONE
        card.addView(surface, FrameLayout.LayoutParams(-1, -1))
        addView(card, lp(-1, u(216)))
        nameV.maxLines = 2
        nameV.ellipsize = android.text.TextUtils.TruncateAt.END
        addView(nameV, lp(-1, -2).m(4, 14, 4, 0))
        addView(sub, lp(-1, -2).m(4, 4, 4, 0))
        nowTitle.maxLines = 2
        nowTitle.ellipsize = android.text.TextUtils.TruncateAt.END
        nextLine.maxLines = 2
        nextLine.ellipsize = android.text.TextUtils.TruncateAt.END
        addView(nowHead, lp(-1, -2).m(4, 12, 4, 0))
        addView(nowTitle, lp(-1, -2).m(4, 2, 4, 0))
        addView(nextLine, lp(-1, -2).m(4, 6, 4, 0))
        qTitle.visibility = View.GONE
        addView(qTitle, lp(-2, -2).m(4, 16, 0, 6))
        qRv.layoutManager = LinearLayoutManager(a)
        qRv.adapter = qAdapter
        qRv.itemAnimator = null
        qRv.clipToPadding = false
        qRv.overScrollMode = View.OVER_SCROLL_NEVER
        qRv.visibility = View.GONE
        addView(qRv, lp(-1, -2))
        hint.visibility = View.GONE
        addView(hint, lp(-1, -2).m(4, 12, 4, 0))
        val buttons = LinearLayout(a)
        buttons.orientation = HORIZONTAL
        buttons.clipChildren = false
        buttons.addView(favBtn, lp(-2, -2).m(0, 0, 8, 0))
        buttons.addView(moreBtn)
        favBtn.setOnClickListener { row?.let { onFav?.invoke(it) } }
        moreBtn.setOnClickListener { row?.let { onMore?.invoke(it) } }
        addView(buttons, lp(-2, -2).m(0, 14, 0, 0))
    }

    /** Shows the channel the remote is on. */
    fun show(r: Row?, pl: Playlist) {
        row = r
        surface.visibility = View.GONE
        if (r == null) {
            nameV.text = ""
            sub.text = ""
            qTitle.visibility = View.GONE
            qRv.visibility = View.GONE
            hint.visibility = View.GONE
            logo.setImageDrawable(null)
            mono.text = ""
            nowHead.text = ""
            nowTitle.text = ""
            nextLine.text = ""
            return
        }
        val v = r.pick(pl.id)
        favBtn.text = L.t(if (Lists.isFav(r, Lists.favIds(pl, LIVE))) "menu.unfav" else "menu.fav")
        nameV.text = r.name
        mono.text = initials(r.name)
        mono.visibility = View.VISIBLE
        val img = v.item.img.ifBlank { r.variants[0].item.img }
        Images.load(logo, img, u(380), u(216), null) { mono.visibility = View.GONE }
        nowHead.text = ""
        nowTitle.text = ""
        nextLine.text = ""
        Epg.load(pl, v.item.id) { list ->
            if (row === r && list.isNotEmpty()) {
                val now = list[0]
                nowHead.text = L.t("epg.now") + "  ·  " + Epg.timeText(a, now)
                nowTitle.text = now.title
                val next = list.getOrNull(1)
                nextLine.text = if (next == null) "" else L.t("epg.next") + "  ·  " + next.title
            }
        }
        if (r.multi) {
            sub.text = r.variants.joinToString("  ·  ") { it.label }.take(60)
            val entries = ArrayList<Variant?>()
            entries.add(null)
            r.variants.take(8).forEach { entries.add(it) }
            qAdapter.items = entries
            qTitle.visibility = View.VISIBLE
            qRv.visibility = View.VISIBLE
            hint.visibility = View.VISIBLE
        } else {
            sub.text = ""
            qTitle.visibility = View.GONE
            qRv.visibility = View.GONE
            hint.visibility = View.GONE
        }
    }

    fun previewShown() {
        surface.visibility = View.VISIBLE
    }

    fun previewHidden() {
        surface.visibility = View.GONE
    }
}
