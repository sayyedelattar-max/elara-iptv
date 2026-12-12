package app.elara.tv

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.media3.common.C as MC
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray

/** Lays the video out as fit / stretch / zoom, using the real video shape. */
class AspectFrame(a: android.content.Context) : FrameLayout(a) {
    var ratio = 0f
        set(v) { field = v; requestLayout() }
    var mode = 0
        set(v) { field = v; requestLayout() }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            var cw = w
            var ch = h
            if (ratio > 0f && mode != 1) {
                val frameRatio = w.toFloat() / h
                val wider = ratio > frameRatio
                if (mode == 0) {
                    if (wider) ch = (w / ratio).toInt() else cw = (h * ratio).toInt()
                } else {
                    if (wider) cw = (h * ratio).toInt() else ch = (w / ratio).toInt()
                }
            }
            val x = (w - cw) / 2
            val y = (h - ch) / 2
            c.measure(View.MeasureSpec.makeMeasureSpec(cw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ch, View.MeasureSpec.EXACTLY))
            c.layout(x, y, x + cw, y + ch)
        }
    }
}

/** A thin progress bar: played part, buffered part. */
class SeekBarView(a: android.content.Context) : View(a) {
    var progress = 0f
    var buffered = 0f
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val r = android.graphics.RectF()

    override fun onDraw(c: android.graphics.Canvas) {
        val h = height.toFloat()
        val rad = h / 2
        p.color = 0x44FFFFFF
        r.set(0f, 0f, width.toFloat(), h)
        c.drawRoundRect(r, rad, rad, p)
        p.color = 0x77FFFFFF
        r.set(0f, 0f, width * buffered.coerceIn(0f, 1f), h)
        c.drawRoundRect(r, rad, rad, p)
        p.color = Color.WHITE
        r.set(0f, 0f, width * progress.coerceIn(0f, 1f), h)
        c.drawRoundRect(r, rad, rad, p)
    }
}

class PlayerActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var frame: AspectFrame
    private lateinit var surface: SurfaceView
    private lateinit var spinner: ProgressBar
    private lateinit var muteIcon: IconView

    // live overlay
    private lateinit var infoBar: LinearLayout
    private lateinit var infoNum: TextView
    private lateinit var infoName: TextView
    private lateinit var infoTag: TextView
    private lateinit var infoHint: TextView

    // vod overlay
    private lateinit var vodBar: LinearLayout
    private lateinit var vodTitle: TextView
    private lateinit var vodSeek: SeekBarView
    private lateinit var vodTime: TextView
    private lateinit var vodHint: TextView

    private lateinit var errorBox: TextView
    private lateinit var badge: TextView

    // channel panel
    private lateinit var panel: LinearLayout
    private lateinit var panelCats: RecyclerView
    private lateinit var panelList: RecyclerView
    private lateinit var panelQuality: RecyclerView
    private lateinit var qualityBox: LinearLayout
    private var qualityRowPos = -1

    private var player: ExoPlayer? = null
    private lateinit var pl: Playlist
    private var live = false

    // live state: the channel list is the same rows the browse screen shows
    private var rows: List<Row> = emptyList()
    private var rowIdx = 0
    private var panelRows: List<Row> = emptyList()
    private var panelEntries: List<Pair<String, String>> = emptyList()
    private var panelCat = 0
    private var favs: HashSet<String> = HashSet()
    private var attempt = 0
    private var altFormat = false
    private var stepDown = 0
    private val rebuffers = ArrayList<Long>()
    private var wasReady = false
    private var curUrl = ""

    // vod state
    private var queue: List<QItem> = emptyList()
    private var qIdx = 0
    private var startMs = 0L
    private var pendingSeek = -1L

    private var firstStart = true
    private var videoInfo = ""
    private var audioInfo = ""

    private val hideInfo = Runnable { infoBar.visibility = View.GONE }
    private val hideVod = Runnable { if (player?.isPlaying == true && pendingSeek < 0) vodBar.visibility = View.GONE }
    private val commitSeek = Runnable {
        if (pendingSeek >= 0) {
            player?.seekTo(pendingSeek)
            pendingSeek = -1
        }
    }
    private val retry = Runnable { startCurrent() }
    private val saver = object : Runnable {
        override fun run() {
            saveProgress()
            Bg.later(10_000, this)
        }
    }
    private val ticker = object : Runnable {
        override fun run() {
            muteIcon.visibility = if (Sys.isMuted(this@PlayerActivity)) View.VISIBLE else View.GONE
            if (!live && vodBar.visibility == View.VISIBLE) updateVodBar()
            Bg.later(500, this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        U.init(this)
        immersive()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val id = intent.getStringExtra("pl") ?: ""
        val found = Repo.playlists().firstOrNull { it.id == id }
        if (found == null) {
            finish()
            return
        }
        pl = found
        live = intent.getStringExtra("mode") == "live"
        buildUi()
        if (live) initLive() else initVod()
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi() {
        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        frame = AspectFrame(this)
        surface = SurfaceView(this)
        frame.addView(surface)
        frame.mode = Prefs.aspect
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))

        spinner = ProgressBar(this)
        spinner.indeterminateDrawable.setColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN)
        root.addView(spinner, FrameLayout.LayoutParams(u(64), u(64), Gravity.CENTER))

        muteIcon = icon(this, Icons.MUTE, 34, C.RED)
        muteIcon.visibility = View.GONE
        root.addView(muteIcon, FrameLayout.LayoutParams(u(34), u(34), Gravity.TOP or Gravity.END).also { it.setMargins(u(40), u(34), u(40), 0) })

        badge = label(this, "", 16, Color.WHITE, true)
        badge.setPadding(u(16), u(8), u(16), u(8))
        badge.background = rr(0xCCB3261E.toInt(), 14)
        badge.visibility = View.GONE
        root.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).also { it.setMargins(u(40), u(34), u(40), 0) })

        errorBox = label(this, "", 22, Color.WHITE, true)
        errorBox.gravity = Gravity.CENTER
        errorBox.setPadding(u(36), u(26), u(36), u(26))
        errorBox.background = rr(0xE6000000.toInt(), 22)
        errorBox.visibility = View.GONE
        root.addView(errorBox, FrameLayout.LayoutParams(u(640), -2, Gravity.CENTER))

        // live info bar
        infoBar = LinearLayout(this)
        infoBar.orientation = LinearLayout.VERTICAL
        infoBar.setPadding(u(28), u(18), u(28), u(18))
        infoBar.background = rr((C.BG and 0x00FFFFFF) or 0xD9000000.toInt(), 22, 1, C.STROKE)
        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        infoNum = label(this, "", 26, C.MUTED, true)
        infoName = label(this, "", 30, Color.WHITE, true)
        infoName.maxLines = 1
        infoTag = label(this, "", 16, Color.BLACK, true)
        infoTag.setPadding(u(10), u(3), u(10), u(3))
        infoTag.background = rr(Color.WHITE, 8)
        infoTag.visibility = View.GONE
        top.addView(infoNum, lp(-2, -2).m(0, 0, 16, 0))
        top.addView(infoName, lp(-2, -2))
        top.addView(infoTag, lp(-2, -2).m(16, 0, 0, 0))
        infoHint = label(this, L.t("player.hintLive", L.t("key." + Prefs.listKey), L.t("key." + (if (Prefs.listKey == "right") "left" else "right"))), 15, C.MUTED)
        infoBar.addView(top)
        infoBar.addView(infoHint, lp(-2, -2).m(0, 8, 0, 0))
        infoBar.visibility = View.GONE
        root.addView(infoBar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).also { it.setMargins(u(56), 0, u(56), u(48)) })

        // vod bar
        vodBar = LinearLayout(this)
        vodBar.orientation = LinearLayout.VERTICAL
        vodBar.setPadding(u(64), u(60), u(64), u(36))
        vodBar.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE6000000.toInt()))
        vodTitle = label(this, "", 28, Color.WHITE, true)
        vodTitle.maxLines = 1
        vodSeek = SeekBarView(this)
        vodTime = label(this, "", 18, Color.WHITE)
        vodHint = label(this, L.t("player.hintVod"), 15, C.MUTED)
        vodBar.addView(vodTitle)
        vodBar.addView(vodSeek, lp(-1, u(8)).m(0, 18, 0, 10))
        vodBar.addView(vodTime)
        vodBar.addView(vodHint, lp(-2, -2).m(0, 8, 0, 0))
        vodBar.visibility = View.GONE
        root.addView(vodBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // channel panel
        panel = LinearLayout(this)
        panel.orientation = LinearLayout.HORIZONTAL
        panel.setBackgroundColor((C.BG and 0x00FFFFFF) or 0xEB000000.toInt())
        panel.setPadding(u(24), u(30), u(12), u(0))
        panel.visibility = View.GONE
        panelCats = RecyclerView(this)
        panelCats.layoutManager = LinearLayoutManager(this)
        panelCats.itemAnimator = null
        panelCats.clipToPadding = false
        panelCats.setPadding(0, 0, u(10), u(30))
        panelList = RecyclerView(this)
        panelList.layoutManager = LinearLayoutManager(this)
        panelList.itemAnimator = null
        panelList.clipToPadding = false
        panelList.setPadding(u(8), 0, u(8), u(30))
        panel.addView(panelCats, lp(u(200), -1))
        panel.addView(panelList, lp(u(410), -1))
        // third column: the qualities of the channel the remote is on (move onto it with the arrow towards the video)
        qualityBox = LinearLayout(this)
        qualityBox.orientation = LinearLayout.VERTICAL
        qualityBox.visibility = View.GONE
        qualityBox.addView(label(this, L.t("quality.title"), 16, C.MUTED, true).also { it.setPadding(u(14), u(4), 0, u(8)) })
        panelQuality = RecyclerView(this)
        panelQuality.layoutManager = LinearLayoutManager(this)
        panelQuality.itemAnimator = null
        panelQuality.clipToPadding = false
        panelQuality.setPadding(u(6), 0, u(6), u(30))
        qualityBox.addView(panelQuality, lp(-1, 0).also { it.weight = 1f })
        panel.addView(qualityBox, lp(u(230), -1))
        root.addView(panel, FrameLayout.LayoutParams(u(880), -1, Gravity.START))
        setContentView(root)
    }

    // ------------------------------------------------------------------ live

    private fun initLive() {
        val cid = intent.getStringExtra("cid") ?: Lists.ALL
        val iid = intent.getStringExtra("iid") ?: ""
        Bg.io {
            val list = Lists.live(pl, cid)
            val entries = ArrayList<Pair<String, String>>()
            entries.add(Lists.ALL to L.t("browse.all"))
            entries.add(Lists.FAV to L.t("home.favorites"))
            Lists.entries(pl, LIVE).forEach { entries.add(it.id to it.name) }
            val f = Lists.favIds(pl, LIVE)
            Bg.ui {
                rows = list
                panelRows = list
                panelEntries = entries
                favs = f
                rowIdx = list.indexOfFirst { r -> r.variants.any { it.item.id == iid } }.coerceAtLeast(0)
                panelCat = entries.indexOfFirst { it.first == cid }.coerceAtLeast(0)
                stepDown = 0
                setupPanel()
                if (list.isEmpty()) finish() else startCurrent()
            }
        }
    }

    private fun currentRow(): Row? = rows.getOrNull(rowIdx)

    /** Which quality of the channel plays now: the viewer's choice, stepping down when the stream has been struggling. */
    private fun currentVariant(row: Row): Variant {
        val base = row.pick(pl.id)
        if (stepDown == 0 || !row.multi || !Prefs.qualityAuto(pl.id, row.key)) return base
        val at = row.variants.indexOf(base).coerceAtLeast(0)
        return row.variants[minOf(at + stepDown, row.variants.size - 1)]
    }

    private fun canStepDown(row: Row): Boolean {
        if (!row.multi || !Prefs.qualityAuto(pl.id, row.key)) return false
        val at = row.variants.indexOf(row.pick(pl.id)).coerceAtLeast(0)
        return at + stepDown < row.variants.size - 1
    }

    private fun zap(delta: Int) {
        if (rows.isEmpty()) return
        rowIdx = (rowIdx + delta + rows.size) % rows.size
        attempt = 0
        altFormat = false
        stepDown = 0
        rebuffers.clear()
        startCurrent()
    }

    private fun setupPanel() {
        panelCats.adapter = ListAdapter<Pair<String, String>>(
            make = { CatRow(this) },
            bind = { v, c, pos ->
                val r = v as CatRow
                r.bind(c.second, 0, false)
                r.open = pos == panelCat
                r.setOnFocusChangeListener { _, f ->
                    r.paint(f)
                    if (f && pos != panelCat) { panelPending.idx = pos; Bg.cancel(panelPending); Bg.later(240, panelPending) }
                }
                r.setOnClickListener { Bg.cancel(panelPending); if (pos != panelCat) loadPanelCategory(pos); focusPanelRow(0, 0) }
            },
        ).also { it.items = panelEntries }
        panelList.adapter = ListAdapter<Row>(
            make = { ChannelRow(this) },
            bind = { v, row, pos ->
                val r = v as ChannelRow
                r.bind(pos, row, pl, Lists.isFav(row, favs))
                r.setPlaying(row.key == currentRow()?.key)
                r.focusCb = { f -> if (f) showQualities(row, pos) }
                r.setOnClickListener {
                    rows = panelRows
                    rowIdx = pos
                    attempt = 0; altFormat = false; stepDown = 0; rebuffers.clear()
                    closePanel()
                    startCurrent()
                }
                r.tag = row
            },
        ).also { it.items = panelRows }
    }

    private val panelPending = object : Runnable {
        var idx = 0
        override fun run() = loadPanelCategory(idx)
    }

    private fun loadPanelCategory(idx: Int) {
        if (idx !in panelEntries.indices) return
        val old = panelCat
        panelCat = idx
        (panelCats.adapter as? ListAdapter<*>)?.let { it.notifyItemChanged(old); it.notifyItemChanged(idx) }
        val cid = panelEntries[idx].first
        Bg.io {
            val list = Lists.live(pl, cid)
            Bg.ui {
                panelRows = list
                @Suppress("UNCHECKED_CAST")
                (panelList.adapter as ListAdapter<Row>).items = list
            }
        }
    }

    private fun openPanel() {
        panel.visibility = View.VISIBLE
        infoBar.visibility = View.GONE
        val cur = currentRow()
        val idx = panelRows.indexOfFirst { it.key == cur?.key }.coerceAtLeast(0)
        (panelList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(idx, u(200))
        focusPanelRow(idx, 0)
    }

    /** Puts the remote on a channel in the panel; the list may still be laying out, so it tries a few times. */
    private fun focusPanelRow(idx: Int, tries: Int) {
        panelList.postDelayed({
            val v = panelList.findViewHolderForAdapterPosition(idx)?.itemView
            if (v != null) v.requestFocus()
            else if (tries < 8) focusPanelRow(idx, tries + 1)
            else panelList.getChildAt(0)?.requestFocus()
        }, 60)
    }

    /** Fills the quality column for the channel the remote is on; hidden when the channel has only one quality. */
    private fun showQualities(row: Row, pos: Int) {
        qualityRowPos = pos
        if (!row.multi) {
            qualityBox.visibility = View.GONE
            return
        }
        val auto = Prefs.qualityAuto(pl.id, row.key)
        val cur = row.pick(pl.id)
        val entries = ArrayList<Variant?>()
        entries.add(null)
        row.variants.forEach { entries.add(it) }
        panelQuality.adapter = ListAdapter<Variant?>(
            make = { CatRow(this) },
            bind = { v, q, i ->
                val r = v as CatRow
                r.bind(if (q == null) L.t("quality.autoShort") else q.label + (if (q.hevc) "  H.265" else ""), 0, false)
                r.open = if (q == null) auto else (!auto && q.item.id == cur.item.id)
                r.setOnFocusChangeListener { _, f -> r.paint(f) }
                r.setOnClickListener { pickQuality(row, qualityRowPos, q) }
            },
        ).also { it.items = entries }
        qualityBox.visibility = View.VISIBLE
    }

    private fun pickQuality(row: Row, pos: Int, v: Variant?) {
        if (v == null) {
            Prefs.setQualityAuto(pl.id, row.key, true)
            Prefs.setQuality(pl.id, row.key, "")
        } else {
            Prefs.setQualityAuto(pl.id, row.key, false)
            Prefs.setQuality(pl.id, row.key, v.item.id)
        }
        rows = panelRows
        rowIdx = pos.coerceIn(0, rows.size - 1)
        attempt = 0; altFormat = false; stepDown = 0; rebuffers.clear()
        closePanel()
        startCurrent()
    }

    private fun closePanel() {
        panel.visibility = View.GONE
        qualityBox.visibility = View.GONE
        root.requestFocus()
    }

    // ------------------------------------------------------------------ vod

    private fun initVod() {
        val arr = JSONArray(intent.getStringExtra("queue") ?: "[]")
        val q = ArrayList<QItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            q.add(QItem(o.getString("k"), o.getString("t"), o.optString("i"), o.getString("u")))
        }
        if (q.isEmpty()) {
            finish()
            return
        }
        queue = q
        qIdx = 0
        startMs = intent.getLongExtra("start", 0L)
        startCurrent()
    }

    private fun updateVodBar() {
        val p = player ?: return
        val dur = p.duration
        val pos = if (pendingSeek >= 0) pendingSeek else p.currentPosition
        if (dur > 0 && dur != MC.TIME_UNSET) {
            vodSeek.progress = pos.toFloat() / dur
            vodSeek.buffered = p.bufferedPosition.toFloat() / dur
            vodTime.text = Sys.mmss(pos) + "  /  " + Sys.mmss(dur)
        } else {
            vodSeek.progress = 0f
            vodTime.text = Sys.mmss(pos)
        }
        vodSeek.invalidate()
    }

    private fun showVodBar() {
        vodBar.visibility = View.VISIBLE
        updateVodBar()
        Bg.cancel(hideVod)
        Bg.later(4500, hideVod)
    }

    // ------------------------------------------------------------------ playback

    private fun buildPlayer(): ExoPlayer {
        val large = Prefs.largeBuffer
        val lc = DefaultLoadControl.Builder()
            .setBufferDurationsMs(if (large) 30_000 else 15_000, if (large) 60_000 else 30_000, 1_500, 4_000)
            .setTargetBufferBytes(if (large) 48 * 1024 * 1024 else 24 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Net.UA)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        val p = ExoPlayer.Builder(this, renderers)
            .setLoadControl(lc)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http, extractors))
            .build()
        p.addListener(listener)
        p.setVideoSurfaceView(surface)
        return p
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            spinner.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
            if (state == Player.STATE_READY) {
                errorBox.visibility = View.GONE
                attempt = 0
                wasReady = true
            }
            if (state == Player.STATE_BUFFERING && wasReady && live) {
                // three stalls inside 40 s: the connection cannot keep up with this quality, go one step lower
                val now = System.currentTimeMillis()
                rebuffers.add(now)
                rebuffers.removeAll { now - it > 40_000 }
                val row = currentRow()
                if (rebuffers.size >= 3 && row != null && canStepDown(row)) {
                    rebuffers.clear()
                    stepDown++
                    Sys.toast(this@PlayerActivity, L.t("quality.lower", currentVariant(row).label))
                    Bg.cancel(retry)
                    Bg.later(300, retry)
                }
            }
            if (state == Player.STATE_ENDED && !live) playNext()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!live) {
                if (!isPlaying) { showVodBar(); Bg.cancel(hideVod) } else Bg.later(2500, hideVod)
            }
        }

        override fun onVideoSizeChanged(v: VideoSize) {
            if (v.width > 0 && v.height > 0) {
                frame.ratio = v.width * v.pixelWidthHeightRatio / v.height
                videoInfo = "${v.width}×${v.height}"
                if (live) {
                    infoTag.text = when {
                        v.height >= 2000 -> "4K"
                        v.height >= 1000 -> "FHD"
                        v.height >= 700 -> "HD"
                        else -> "SD"
                    }
                    infoTag.visibility = View.VISIBLE
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val audio = tracks.groups.filter { it.type == MC.TRACK_TYPE_AUDIO }
            val sel = audio.firstOrNull { it.isSelected } ?: audio.firstOrNull()
            audioInfo = sel?.getTrackFormat(0)?.let { "${it.sampleMimeType ?: "?"} ${if (it.channelCount > 0) it.channelCount.toString() + "ch" else ""}" } ?: ""
            // The picture plays but the sound cannot: say so, instead of leaving a silent screen unexplained.
            if (audio.isNotEmpty() && !tracks.isTypeSupported(MC.TRACK_TYPE_AUDIO)) {
                badge.text = L.t("player.noAudio", sel?.getTrackFormat(0)?.sampleMimeType?.substringAfter('/') ?: "?")
                badge.visibility = View.VISIBLE
            } else {
                badge.visibility = View.GONE
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            spinner.visibility = View.GONE
            val row = currentRow()
            if (live && attempt < 3) {
                attempt++
                errorBox.text = L.t("player.reconnecting")
                errorBox.visibility = View.VISIBLE
                // after a retry, try the other form of the same channel: raw .ts <-> HLS
                if (attempt == 2 && pl.type == SRC_XTREAM) altFormat = !altFormat
                Bg.cancel(retry)
                Bg.later(1500, retry)
            } else if (live && row != null && canStepDown(row)) {
                // still failing: try the next lower quality of this channel
                stepDown++
                attempt = 0
                altFormat = false
                Sys.toast(this@PlayerActivity, L.t("quality.lower", currentVariant(row).label))
                Bg.cancel(retry)
                Bg.later(800, retry)
            } else {
                errorBox.text = L.t("player.error") + "\n" + error.errorCodeName
                errorBox.visibility = View.VISIBLE
            }
        }
    }

    /** Starts (or restarts) whatever is current: a channel, or the current item of the queue. */
    private fun startCurrent() {
        val p = player ?: buildPlayer().also { player = it }
        errorBox.visibility = View.GONE
        badge.visibility = View.GONE
        videoInfo = ""
        audioInfo = ""
        wasReady = false
        val url: String
        if (live) {
            val row = currentRow() ?: return
            val v = currentVariant(row)
            val item = v.item
            url = if (item.url.isEmpty()) pl.liveUrl(item.id, Prefs.liveHls != altFormat) else item.url
            Repo.store.saveHist(pl.id, Hist("$LIVE:${item.id}", LIVE, row.name, item.img, url, 0, 0, System.currentTimeMillis()))
            showInfo(row, v)
        } else {
            val q = queue[qIdx]
            url = q.url
            val kind = q.key.substringBefore(':').toIntOrNull() ?: MOVIE
            val start = if (firstStart) startMs else Play.resumePoint(pl.id, q.key)
            Repo.store.saveHist(pl.id, Hist(q.key, kind, q.title, q.img, q.url, start, Repo.store.hist(pl.id, q.key)?.dur ?: 0, System.currentTimeMillis()))
            vodTitle.text = q.title
            if (start > 0) Sys.toast(this, L.t("player.resumed", Sys.mmss(start)))
            showVodBar()
            curStart = start
        }
        firstStart = false
        curUrl = url
        val b = MediaItem.Builder().setUri(url)
        if (url.substringBefore('?').endsWith(".m3u8", true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        p.setMediaItem(b.build(), if (live) MC.TIME_UNSET else curStart)
        p.playWhenReady = true
        p.prepare()
        spinner.visibility = View.VISIBLE
        Bg.cancel(saver)
        if (!live) Bg.later(10_000, saver)
    }

    private var curStart = 0L

    private fun playNext() {
        if (qIdx + 1 < queue.size) {
            saveProgress(finished = true)
            qIdx++
            Sys.toast(this, L.t("player.next"))
            startCurrent()
        } else {
            saveProgress(finished = true)
            finish()
        }
    }

    private fun saveProgress(finished: Boolean = false) {
        if (live) return
        val p = player ?: return
        val q = queue.getOrNull(qIdx) ?: return
        val dur = p.duration.takeIf { it > 0 && it != MC.TIME_UNSET } ?: 0L
        val pos = if (finished && dur > 0) dur else p.currentPosition
        if (pos > 0) Repo.store.updatePos(pl.id, q.key, pos, dur)
    }

    private fun showInfo(row: Row, v: Variant) {
        infoNum.text = (rowIdx + 1).toString()
        infoName.text = row.name
        infoTag.visibility = View.GONE
        infoBar.visibility = View.VISIBLE
        Bg.cancel(hideInfo)
        Bg.later(4000, hideInfo)
    }

    // ------------------------------------------------------------------ options

    private fun showOptions() {
        val p = player ?: return
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        labels.add(L.t("player.audio")); acts.add { audioDialog(p) }
        val row = if (live) currentRow() else null
        if (row != null && row.multi) {
            labels.add(L.t("quality.pick") + ": " + (if (Prefs.qualityAuto(pl.id, row.key)) L.t("quality.auto") else currentVariant(row).label))
            acts.add { Dialogs.quality(this, pl, row) { stepDown = 0; rebuffers.clear(); attempt = 0; startCurrent() } }
        }
        labels.add(L.t("player.size") + ": " + L.t("aspect." + frame.mode))
        acts.add { frame.mode = (frame.mode + 1) % 3; Prefs.aspect = frame.mode; Sys.toast(this, L.t("aspect." + frame.mode)) }
        labels.add(L.t("player.info")); acts.add { Sys.toast(this, "$videoInfo  $audioInfo".trim().ifEmpty { "—" }) }
        Dialogs.list(this, null, labels) { acts[it]() }
    }

    private fun audioDialog(p: ExoPlayer) {
        val groups = p.currentTracks.groups.filter { it.type == MC.TRACK_TYPE_AUDIO }
        if (groups.isEmpty()) {
            Sys.toast(this, L.t("player.noTracks"))
            return
        }
        val labels = groups.mapIndexed { i, g ->
            val f = g.getTrackFormat(0)
            val name = f.label ?: f.language ?: "Audio ${i + 1}"
            (if (g.isSelected) "* " else "   ") + name + (if (f.channelCount > 0) "  ·  ${f.channelCount}ch" else "") + (if (!g.isSupported) "  (" + L.t("player.unsupported") + ")" else "")
        }.toTypedArray()
        val d = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(L.t("player.audio")).setItems(labels) { _, i ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(groups[i].mediaTrackGroup, 0)).build()
        }.create()
        d.window?.decorView?.layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        d.show()
    }

    // ------------------------------------------------------------------ keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (panel.visibility == View.VISIBLE) {
            val k = e.keyCode
            val nav = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT ||
                k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
            if (k == KeyEvent.KEYCODE_MENU) {
                // Menu on a channel in the list: star / unstar it
                if (e.action == KeyEvent.ACTION_DOWN) {
                    val cv = currentFocus
                    val row = cv?.tag as? Row
                    if (row != null) {
                        val now = Lists.toggleFav(pl, row, favs)
                        (cv as? ChannelRow)?.setFav(now)
                        Sys.toast(this, L.t(if (now) "fav.added" else "fav.removed"))
                    }
                }
                return true
            }
            if (nav && currentFocus == null) {
                // focus was lost: go back to the playing channel instead of letting Android pick the first category
                if (e.action == KeyEvent.ACTION_DOWN) focusPanelRow(panelRows.indexOfFirst { it.key == currentRow()?.key }.coerceAtLeast(0), 0)
                return true
            }
            return super.dispatchKeyEvent(e)
        }
        val down = e.action == KeyEvent.ACTION_DOWN
        val p = player
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (down && e.repeatCount == 0) {
                    if (!live) { if (p != null) { if (p.isPlaying) p.pause() else p.play(); showVodBar() } }
                    else if (listKey() == "ok") openPanel()
                    else currentRow()?.let { showInfo(it, currentVariant(it)) } // OK is a plain key here: it just shows what is on
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) { if (live) zap(-1) else showVodBar() }; return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) { if (live) zap(1) else showOptions() }; return true }
            KeyEvent.KEYCODE_CHANNEL_UP -> { if (down && live) zap(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (down && live) zap(-1); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val side = if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) "left" else "right"
                if (down) {
                    if (!live) seekBy(if (side == "right") 1 else -1, e.repeatCount)
                    else if (side == listKey()) openPanel()
                    else showOptions()
                }
                return true
            }
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_LAST_CHANNEL -> { if (down && live) openPanel(); return true }
            KeyEvent.KEYCODE_MENU -> { if (down) showOptions(); return true }
            KeyEvent.KEYCODE_INFO -> { if (down && live) currentRow()?.let { showInfo(it, currentVariant(it)) }; return true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (down && p != null) { if (p.isPlaying) p.pause() else p.play() }; return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (down) p?.play(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down) p?.pause(); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (down) finish(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down && !live) seekBy(1, 4); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down && !live) seekBy(-1, 4); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (down) { if (live) zap(1) else playNext() }; return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (down && live) zap(-1); return true }
        }
        return super.dispatchKeyEvent(e)
    }

    /** The arrow (or OK) that opens the channel list; the other arrow opens the options. */
    private fun listKey(): String = Prefs.listKey

    private fun optionsKey(): String = if (listKey() == "right") "left" else "right"

    /** Holding a key makes the jumps bigger: 10 s, then 30 s, then a minute. */
    private fun seekBy(dir: Int, repeat: Int) {
        val p = player ?: return
        val step = when {
            repeat > 12 -> 60_000L
            repeat > 0 -> 30_000L
            else -> 10_000L
        }
        val dur = p.duration.takeIf { it > 0 && it != MC.TIME_UNSET } ?: Long.MAX_VALUE
        val base = if (pendingSeek >= 0) pendingSeek else p.currentPosition
        pendingSeek = (base + dir * step).coerceIn(0L, dur - 1000)
        showVodBar()
        Bg.cancel(commitSeek)
        Bg.later(450, commitSeek)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (panel.visibility == View.VISIBLE) {
            closePanel()
            return
        }
        super.onBackPressed()
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onStart() {
        super.onStart()
        if (!::pl.isInitialized) return
        immersive()
        Foreground.set(this)
        Bg.later(0, ticker)
        if (player == null && ::pl.isInitialized && (rows.isNotEmpty() || queue.isNotEmpty())) {
            if (!live) startMs = curStart
            startCurrent()
        }
    }

    override fun onStop() {
        Foreground.clear(this)
        if (!::pl.isInitialized) {
            super.onStop()
            return
        }
        Bg.cancel(ticker)
        Bg.cancel(retry)
        Bg.cancel(saver)
        saveProgress()
        if (!live) curStart = player?.currentPosition ?: curStart
        player?.let {
            it.removeListener(listener)
            it.clearVideoSurfaceView(surface)
            it.release()
        }
        player = null
        super.onStop()
    }
}
