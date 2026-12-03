package app.elara.tv

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var main: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var mute: IconView
    private lateinit var clock: TextView
    private lateinit var syncLabel: TextView
    private val tabViews = ArrayList<Pill>()
    private val screens = arrayOfNulls<Screen>(6)
    private var current = -1
    private val overlays = ArrayList<Screen>()
    private var savedFocus: View? = null
    private var wasBusy = false
    private var lastClock = ""

    private val tabKeys = arrayOf("tab.home", "tab.live", "tab.movies", "tab.series", "tab.search", "tab.settings")

    private val tabSwitch = object : Runnable {
        var target = 0
        override fun run() { if (overlays.isEmpty()) show(target) }
    }
    private val ticker = object : Runnable {
        override fun run() {
            tick()
            Bg.later(700, this)
        }
    }
    private val repoListener: () -> Unit = { onRepoChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        U.init(this)
        immersive()
        build()
        show(0)
        Repo.addListener(repoListener)
        Repo.refreshIfStale()
    }

    override fun onDestroy() {
        Repo.removeListener(repoListener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        immersive()
        Bg.later(0, ticker)
        if (overlays.isEmpty()) screens[current]?.onShow() else overlays.last().onShow()
    }

    override fun onPause() {
        Bg.cancel(ticker)
        super.onPause()
    }

    private fun build() {
        root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF17171E.toInt(), C.BG))
        main = LinearLayout(this)
        main.orientation = LinearLayout.VERTICAL
        root.addView(main, FrameLayout.LayoutParams(-1, -1))

        // top bar: logo | tabs | status
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(u(48), u(18), u(48), u(6))
        main.addView(bar, lp(-1, u(84)))

        val start = LinearLayout(this)
        start.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        start.addView(label(this, "Elara", 26, C.TEXT, true))
        bar.addView(start, lp(0, -2).also { it.weight = 1f })

        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        tabs.clipChildren = false
        for (i in tabKeys.indices) {
            val p = Pill(this, L.t(tabKeys[i]), false, 20)
            val prev = p.onFocusChangeListener
            p.setOnFocusChangeListener { v, has ->
                prev.onFocusChange(v, has)
                if (has) {
                    Bg.cancel(tabSwitch)
                    tabSwitch.target = i
                    Bg.later(320, tabSwitch)
                }
            }
            p.setOnClickListener {
                Bg.cancel(tabSwitch)
                show(i)
                screens[i]?.focusFirst()
            }
            tabViews.add(p)
            tabs.addView(p, lp(-2, -2).m(4, 0, 4, 0))
        }
        bar.addView(tabs, lp(-2, -2))

        val end = LinearLayout(this)
        end.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        syncLabel = label(this, "", 15, C.MUTED)
        syncLabel.visibility = View.GONE
        end.addView(syncLabel, lp(-2, -2).m(0, 0, 18, 0))
        mute = icon(this, Icons.MUTE, 30, C.RED)
        mute.visibility = View.GONE
        end.addView(mute, lp(u(30), u(30)).m(0, 0, 16, 0))
        clock = label(this, "", 20, C.MUTED, true)
        end.addView(clock)
        bar.addView(end, lp(0, -2).also { it.weight = 1f })

        content = FrameLayout(this)
        content.clipChildren = false
        main.addView(content, lp(-1, 0).also { it.weight = 1f })
        setContentView(root)
    }

    private fun screenFor(i: Int): Screen = screens[i] ?: when (i) {
        0 -> HomeScreen(this)
        1 -> BrowseScreen(this, LIVE)
        2 -> BrowseScreen(this, MOVIE)
        3 -> BrowseScreen(this, SERIES)
        4 -> SearchScreen(this)
        else -> SettingsScreen(this)
    }.also { screens[i] = it }

    fun show(i: Int) {
        if (i == current) return
        if (current >= 0) {
            screens[current]?.let { it.onHide(); content.removeView(it.view) }
        }
        current = i
        val s = screenFor(i)
        content.addView(s.view, FrameLayout.LayoutParams(-1, -1))
        tabViews.forEachIndexed { idx, p -> p.selectedLook = idx == i }
        s.onShow()
    }

    fun switchTab(i: Int, focusContent: Boolean = true) {
        Bg.cancel(tabSwitch)
        show(i)
        if (focusContent) screens[i]?.focusFirst()
    }

    fun push(s: Screen) {
        savedFocus = currentFocus
        main.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        s.view.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF17171E.toInt(), C.BG))
        root.addView(s.view, FrameLayout.LayoutParams(-1, -1))
        overlays.add(s)
        s.onShow()
        s.focusFirst()
    }

    fun pop() {
        if (overlays.isEmpty()) return
        val s = overlays.removeAt(overlays.size - 1)
        s.onHide()
        root.removeView(s.view)
        if (overlays.isEmpty()) {
            main.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            screens[current]?.onShow()
            val f = savedFocus
            if (f != null && f.isAttachedToWindow) f.requestFocus() else screens[current]?.focusFirst()
        } else {
            overlays.last().onShow()
        }
    }

    fun openAddPlaylist() {
        push(PlaylistFormScreen(this))
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (overlays.isNotEmpty()) {
            val top = overlays.last()
            if (!top.onBack()) pop()
            return
        }
        if (screens[current]?.onBack() == true) return
        if (current != 0) {
            switchTab(0, true)
            return
        }
        finish()
    }

    private fun tick() {
        val m = Sys.isMuted(this)
        mute.visibility = if (m) View.VISIBLE else View.GONE
        val t = Sys.clock(this)
        if (t != lastClock) {
            lastClock = t
            clock.text = t
        }
    }

    private fun onRepoChanged() {
        val s = Repo.status
        syncLabel.text = s ?: ""
        syncLabel.visibility = if (s == null) View.GONE else View.VISIBLE
        val busy = s != null
        if (wasBusy && !busy) {
            screens.forEach { it?.onDataChanged() }
            overlays.forEach { it.onDataChanged() }
        }
        wasBusy = busy
    }
}
