package app.elara.tv

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** What to come back to after the look is changed (the page is rebuilt with the new colours). */
object Resume {
    var tab = -1
    var focusRow = -1
}

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var main: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var mute: IconView
    private lateinit var clock: TextView
    private lateinit var syncLabel: TextView
    private val tabViews = ArrayList<View>()
    private val screens = arrayOfNulls<Screen>(6)
    private var current = -1
    private val overlays = ArrayList<Screen>()
    private var savedFocus: View? = null
    private var wasBusy = false
    private var lastClock = ""
    private var lastTabBlur = 0L
    private var swallowed = 0
    private var lastNavKeyAt = 0L
    private var lastContentFocus: View? = null
    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { old, new -> onFocusMoved(old, new) }
    private val fixFocus = Runnable { restoreIfStray() }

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
        val start = if (Resume.tab >= 0) Resume.tab else 0
        Resume.tab = -1
        show(start)
        Repo.addListener(repoListener)
        Repo.refreshIfStale()
        if (Prefs.remoteOn) RemoteBridge.start(this)
    }

    override fun onDestroy() {
        Repo.removeListener(repoListener)
        if (::root.isInitialized) root.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        immersive()
        Bg.later(0, ticker)
        if (overlays.isEmpty()) screens[current]?.onShow() else overlays.last().onShow()
        Bg.cancel(fixFocus)
        Bg.later(300, fixFocus)
        Foreground.set(this)
    }

    override fun onPause() {
        Foreground.clear(this)
        screens.getOrNull(current)?.onPause()
        Bg.cancel(ticker)
        super.onPause()
    }

    private val navIcons = intArrayOf(Icons.HOME, Icons.LIVE, Icons.MOVIE, Icons.SERIES, Icons.SEARCH, Icons.SETTINGS)

    /** Wires one navigation item: moving along the bar shows that page, OK opens it and goes into it. */
    private fun wireTab(i: Int, v: View) {
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { x, has ->
            prev.onFocusChange(x, has)
            val now = SystemClock.uptimeMillis()
            if (!has) {
                lastTabBlur = now
            } else if (now - lastTabBlur < 150) {
                // moving along the bar: show that page. Arriving from the page itself does nothing, so going up
                // (or sideways) into the bar never throws the viewer onto another page by itself.
                Bg.cancel(tabSwitch)
                tabSwitch.target = i
                Bg.later(320, tabSwitch)
            } else {
                Bg.cancel(tabSwitch)
            }
        }
        v.setOnClickListener {
            Bg.cancel(tabSwitch)
            show(i)
            screens[i]?.focusFirst()
        }
        tabViews.add(v)
    }

    private fun statusViews() {
        syncLabel = label(this, "", 15, C.MUTED)
        syncLabel.visibility = View.GONE
        mute = icon(this, Icons.MUTE, 30, C.RED)
        mute.visibility = View.GONE
        clock = label(this, "", 20, C.MUTED, true)
    }

    private fun build() {
        root = FrameLayout(this)
        root.background = Backdrop()
        main = LinearLayout(this)
        content = FrameLayout(this)
        content.clipChildren = false
        statusViews()
        if (Prefs.style == 1) buildSidebar() else buildTopBar()
        root.addView(main, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        root.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
    }

    private fun buildTopBar() {
        main.orientation = LinearLayout.VERTICAL
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(u(48), u(18), u(48), u(6))
        main.addView(bar, lp(-1, u(84)))

        val start = LinearLayout(this)
        start.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        start.addView(label(this, AppInfo.NAME, 26, C.TEXT, true))
        bar.addView(start, lp(0, -2).also { it.weight = 1f })

        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        tabs.clipChildren = false
        for (i in tabKeys.indices) {
            val p = Pill(this, L.t(tabKeys[i]), false, 20)
            wireTab(i, p)
            tabs.addView(p, lp(-2, -2).m(4, 0, 4, 0))
        }
        bar.addView(tabs, lp(-2, -2))

        val end = LinearLayout(this)
        end.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        end.addView(syncLabel, lp(-2, -2).m(0, 0, 18, 0))
        end.addView(mute, lp(u(30), u(30)).m(0, 0, 16, 0))
        end.addView(clock)
        bar.addView(end, lp(0, -2).also { it.weight = 1f })
        main.addView(content, lp(-1, 0).also { it.weight = 1f })
    }

    /** Apple TV / macOS style: a translucent sidebar on the start side, the page beside it. */
    private fun buildSidebar() {
        main.orientation = LinearLayout.HORIZONTAL
        val side = LinearLayout(this)
        side.orientation = LinearLayout.VERTICAL
        side.setPadding(u(22), u(34), u(22), u(26))
        side.background = rr(0x26000000, 0, 0, 0)
        side.addView(label(this, AppInfo.NAME, 30, C.TEXT, true), lp(-2, -2).m(10, 0, 0, 22))
        for (i in tabKeys.indices) {
            val r = NavRow(this, navIcons[i], L.t(tabKeys[i]))
            wireTab(i, r)
            side.addView(r, lp(-1, u(52)).m(0, 0, 0, 6))
        }
        side.addView(View(this), lp(1, 0).also { it.weight = 1f })
        syncLabel.maxLines = 2
        side.addView(syncLabel, lp(-1, -2).m(10, 0, 0, 10))
        val foot = LinearLayout(this)
        foot.gravity = Gravity.CENTER_VERTICAL
        foot.addView(clock)
        foot.addView(mute, lp(u(28), u(28)).m(14, 0, 0, 0))
        side.addView(foot, lp(-1, -2).m(10, 0, 0, 0))
        main.addView(side, lp(u(256), -1))
        main.addView(content, lp(0, -1).also { it.weight = 1f })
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
        appear(s.view)
        tabViews.forEachIndexed { idx, p -> (p as? Selectable)?.selectedLook = idx == i }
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
        s.view.background = Backdrop(false)
        root.addView(s.view, FrameLayout.LayoutParams(-1, -1))
        appear(s.view)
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

    /** A page arriving: it fades in while rising a little. */
    private fun appear(v: View) {
        v.alpha = 0f
        v.translationY = u(16).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
    }

    private fun isTab(v: View?) = v != null && tabViews.any { it === v }

    private fun focusTab(i: Int) {
        lastNavKeyAt = SystemClock.uptimeMillis()
        tabViews.getOrNull(i)?.requestFocus()
    }

    /**
     * Android hands the focus to the first button (the Home tab) whenever the focused view disappears, for example when a
     * list refreshes or the player closes. Then OK would jump to Home. So: if the focus lands on a tab without the viewer
     * having pressed a direction key, send it straight back to where it was.
     */
    private fun onFocusMoved(old: View?, new: View?) {
        if (new == null) return
        if (!isTab(new)) { lastContentFocus = new; return }
        if (old == null && overlays.isEmpty() && SystemClock.uptimeMillis() - lastNavKeyAt > 600) {
            Bg.cancel(fixFocus)
            Bg.later(0, fixFocus)
        }
    }

    private fun restoreIfStray() {
        if (overlays.isNotEmpty()) return
        val f = currentFocus
        if (f != null && !isTab(f)) return
        if (f != null && SystemClock.uptimeMillis() - lastNavKeyAt < 600) return
        val last = lastContentFocus
        if (last != null && last.isAttachedToWindow && last.isShown && last.requestFocus()) return
        screens.getOrNull(current)?.focusFirst()
    }

    private fun isNav(k: Int) = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT ||
        k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val top: Screen? = if (overlays.isNotEmpty()) overlays.last() else screens.getOrNull(current)
        // Some remotes send another "confirm" key (Numpad Enter, A, Select); the old Android stack only clicks on OK / Enter.
        if (e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || e.keyCode == KeyEvent.KEYCODE_BUTTON_A || e.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT) {
            return dispatchKeyEvent(KeyEvent(e.downTime, e.eventTime, e.action, KeyEvent.KEYCODE_DPAD_CENTER, e.repeatCount, e.metaState, e.deviceId, e.scanCode, e.flags, e.source))
        }
        if (e.keyCode == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_DOWN && top?.onMenuKey() == true) return true
        if (top?.onKey(e) == true) return true
        if (currentFocus != null) swallowed = 0
        if (e.action == KeyEvent.ACTION_DOWN && isNav(e.keyCode)) lastNavKeyAt = SystemClock.uptimeMillis()
        if (e.action == KeyEvent.ACTION_DOWN && isNav(e.keyCode) && currentFocus == null && swallowed < 2) {
            // The remote has no focus (a list was refreshed under it). Android would hand it to the first button,
            // the Home tab, and OK would then jump to Home. Put it back inside the page and let this key be spent on that.
            swallowed++
            top?.focusFirst()
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    /** The way channel lists are shown changed: every list reloads. */
    fun listOptionsChanged() {
        screens.forEach { it?.onDataChanged() }
    }

    /** Rebuilds everything with the current colours, staying on the same page. */
    fun restyle() {
        Theme.apply()
        Resume.tab = current
        recreate()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (overlays.isNotEmpty()) {
            val top = overlays.last()
            if (!top.onBack()) pop()
            return
        }
        if (screens[current]?.onBack() == true) return
        val f = currentFocus
        if (f != null && !isTab(f)) {
            focusTab(current) // Back from a page goes up to the top bar first
            return
        }
        if (current != 0) {
            switchTab(0, false)
            focusTab(0)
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
