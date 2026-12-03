package app.elara.tv

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale
import java.util.concurrent.Executors

/** Small helpers for running work off the main thread (no extra libraries: the TV box is weak). */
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
    fun init(c: Context) {
        sp = c.getSharedPreferences("elara", Context.MODE_PRIVATE)
    }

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
