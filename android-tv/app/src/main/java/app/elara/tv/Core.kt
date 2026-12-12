package app.elara.tv

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale
import java.util.concurrent.Executors

/** Small helpers for running work off the main thread (no extra libraries: the TV box is weak). */
/** The product name shown inside the app. Change it here (and the launcher label in the manifest) to rename. */
object AppInfo {
    const val NAME = "Elara"
}

object Bg {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun io(block: () -> Unit) {
        pool.execute {
            try {
                block()
            } catch (t: Throwable) {
                Log.e("Elara", "background task failed", t)
            }
        }
    }

    fun ui(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    fun later(ms: Long, r: Runnable) {
        main.postDelayed(r, ms)
    }

    fun cancel(r: Runnable) {
        main.removeCallbacks(r)
    }
}

object Prefs {
    private lateinit var sp: SharedPreferences
    private var roomy = false

    fun init(c: Context) {
        sp = c.getSharedPreferences("elara", Context.MODE_PRIVATE)
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        roomy = !am.isLowRamDevice && android.os.Build.VERSION.SDK_INT >= 23 && Runtime.getRuntime().maxMemory() >= 200L * 1024 * 1024
    }

    /** Small live picture beside the channel list. It uses a second stream of the subscription, so weak boxes start with it off. */
    var livePreview: Boolean
        get() = if (sp.contains("livePreview")) sp.getBoolean("livePreview", false) else roomy
        set(v) { sp.edit().putBoolean("livePreview", v).apply() }

    var active: String
        get() = sp.getString("active", "") ?: ""
        set(v) { sp.edit().putString("active", v).apply() }

    /** "auto" follows the TV's language, otherwise "ar" or "en". */
    var lang: String
        get() = sp.getString("lang", "auto") ?: "auto"
        set(v) { sp.edit().putString("lang", v).apply() }

    /** 0 = fit, 1 = stretch, 2 = zoom */
    var aspect: Int
        get() = sp.getInt("aspect", 0)
        set(v) { sp.edit().putInt("aspect", v).apply() }

    var largeBuffer: Boolean
        get() = sp.getBoolean("largeBuffer", false)
        set(v) { sp.edit().putBoolean("largeBuffer", v).apply() }

    /** Live channels from Xtream panels: raw .ts (default, fastest) or .m3u8 (HLS). */
    var liveHls: Boolean
        get() = sp.getBoolean("liveHls", false)
        set(v) { sp.edit().putBoolean("liveHls", v).apply() }

    var lastTab: Int
        get() = sp.getInt("lastTab", 0)
        set(v) { sp.edit().putInt("lastTab", v).apply() }

    // ---- phone remote (see RemoteBridge.kt)
    var remoteOn: Boolean
        get() = sp.getBoolean("remoteOn", false)
        set(v) { sp.edit().putBoolean("remoteOn", v).apply() }

    /** Four digits, made once and shown on the TV; the phone must send it with every command. */
    val remotePin: String
        get() {
            var p = sp.getString("remotePin", "") ?: ""
            if (p.length != 4) {
                p = (1000 + java.security.SecureRandom().nextInt(9000)).toString()
                sp.edit().putString("remotePin", p).apply()
            }
            return p
        }

    fun newRemotePin() { sp.edit().remove("remotePin").apply() }

    // ---- how channel lists are shown (display only: the provider's own list is never changed)

    /** One entry per channel, with its qualities folded in. Off = every provider line as it is. */
    var mergeLines: Boolean
        get() = sp.getBoolean("mergeLines", true)
        set(v) { sp.edit().putBoolean("mergeLines", v).apply() }

    /** Categories that are one quality of the same family ("BEIN SPORT HQ", "BEIN SPORT LOW") become one. */
    var foldGroups: Boolean
        get() = sp.getBoolean("foldGroups", true)
        set(v) { sp.edit().putBoolean("foldGroups", v).apply() }

    /** "provider", "az" or "mine". */
    var sort: String
        get() = sp.getString("sort", "provider") ?: "provider"
        set(v) { sp.edit().putString("sort", v).apply() }

    var showHidden: Boolean
        get() = sp.getBoolean("showHidden", false)
        set(v) { sp.edit().putBoolean("showHidden", v).apply() }

    /** The quality (item id) last chosen for a merged channel. */
    fun quality(pl: String, key: String): String = sp.getString("q|$pl|$key", "") ?: ""
    fun setQuality(pl: String, key: String, itemId: String) { sp.edit().putString("q|$pl|$key", itemId).apply() }

    /** Auto: start with the best picture and step down by itself when the stream struggles. */
    fun qualityAuto(pl: String, key: String): Boolean = sp.getBoolean("qa|$pl|$key", true)
    fun setQualityAuto(pl: String, key: String, on: Boolean) { sp.edit().putBoolean("qa|$pl|$key", on).apply() }

    // ---- look (see Theme.kt)
    /** 0 = tabs along the top (colourful), 1 = sidebar like the Apple TV / macOS apps. */
    var style: Int
        get() = sp.getInt("style", 0)
        set(v) { sp.edit().putInt("style", v).apply() }

    /** 0..n-1 = a ready-made colour scheme, n = "Graphite" (grey you tint yourself). */
    var themePreset: Int
        get() = sp.getInt("themePreset", 0)
        set(v) { sp.edit().putInt("themePreset", v).apply() }

    /** Which arrow opens the channel list while watching ("left", "right" or "ok"). OK keeps its normal meaning by default. */
    var listKey: String
        get() = sp.getString("listKey", "left") ?: "left"
        set(v) { sp.edit().putString("listKey", v).apply() }

    fun expiry(pl: String): Long = sp.getLong("exp|$pl", 0L)
    fun setExpiry(pl: String, ms: Long) { sp.edit().putLong("exp|$pl", ms).apply() }

    var themeHue: Int
        get() = sp.getInt("themeHue", -1)
        set(v) { sp.edit().putInt("themeHue", v).apply() }
    var themeTint: Int
        get() = sp.getInt("themeTint", 1)
        set(v) { sp.edit().putInt("themeTint", v).apply() }
    var themeLevel: Int
        get() = sp.getInt("themeLevel", 2)
        set(v) { sp.edit().putInt("themeLevel", v).apply() }
    var themeGlass: Int
        get() = sp.getInt("themeGlass", 1)
        set(v) { sp.edit().putInt("themeGlass", v).apply() }
}

/** Text lookup. Strings live in Strings.kt. */
object L {
    val rtl: Boolean
        get() = when (Prefs.lang) {
            "ar" -> true
            "en" -> false
            else -> Locale.getDefault().language == "ar"
        }

    fun t(key: String): String {
        val m = if (rtl) AR else EN
        return m[key] ?: EN[key] ?: key
    }

    fun t(key: String, vararg args: Any): String = String.format(Locale.US, t(key), *args)

    fun num(n: Int): String = String.format(Locale.US, "%,d", n)
}
