package app.elara.tv

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface

/** The screen of this app that is in front right now; remote commands go to it. */
object Foreground {
    private var ref: WeakReference<Activity>? = null
    fun set(a: Activity) { ref = WeakReference(a) }
    fun clear(a: Activity) { if (ref?.get() === a) ref = null }
    fun get(): Activity? = ref?.get()
}

/** Connects the phone remote to the app: starts the server, finds the TV's address, and turns commands into key presses. */
object RemoteBridge {
    const val PORT = 8765
    private var server: RemoteServer? = null
    private var nsd: NsdManager? = null
    private var listener: NsdManager.RegistrationListener? = null
    private val main = Handler(Looper.getMainLooper())
    private var lastVolume = 0

    val running: Boolean get() = server?.isRunning == true

    fun pin(): String = Prefs.remotePin

    fun start(ctx: Context) {
        if (running) return
        val s = RemoteServer(PORT, { Prefs.remotePin }, { RemotePage.html(AppInfo.NAME) }) { cmd, p -> handle(ctx.applicationContext, cmd, p) }
        if (s.start()) {
            server = s
            advertise(ctx.applicationContext)
        }
    }

    fun stop() {
        server?.stop()
        server = null
        try { listener?.let { nsd?.unregisterService(it) } } catch (e: Exception) {}
        listener = null
    }

    /** Lets a future phone app find the TV by itself (service type _elara-remote._tcp). */
    private fun advertise(ctx: Context) {
        try {
            val m = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo()
            info.serviceName = AppInfo.NAME + " " + Build.MODEL
            info.serviceType = "_elara-remote._tcp."
            info.port = PORT
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
            }
            m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            nsd = m
            listener = l
        } catch (e: Exception) {
            // discovery is a bonus; typing the address still works
        }
    }

    /** The address to type on the phone, e.g. http://192.168.1.25:8765 */
    fun address(): String? {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) {
                    if (a is Inet4Address && a.isSiteLocalAddress) return "http://${a.hostAddress}:$PORT"
                }
            }
        } catch (e: Exception) {
        }
        return null
    }

    private val keys = mapOf(
        "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN, "left" to KeyEvent.KEYCODE_DPAD_LEFT,
        "right" to KeyEvent.KEYCODE_DPAD_RIGHT, "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "menu" to KeyEvent.KEYCODE_MENU,
        "info" to KeyEvent.KEYCODE_INFO, "playpause" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "ff" to KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        "rew" to KeyEvent.KEYCODE_MEDIA_REWIND, "chup" to KeyEvent.KEYCODE_CHANNEL_UP, "chdown" to KeyEvent.KEYCODE_CHANNEL_DOWN,
    )

    private fun handle(ctx: Context, cmd: String, p: Map<String, String>): String {
        when (cmd) {
            "key" -> {
                val k = p["k"] ?: return "key"
                if (k == "volup" || k == "voldown" || k == "mute") {
                    main.post { volume(ctx, k) }
                    return ""
                }
                if (k == "back") {
                    main.post { Foreground.get()?.onBackPressed() }
                    return ""
                }
                val code = keys[k] ?: return "key"
                main.post {
                    val a = Foreground.get() ?: return@post
                    val t = android.os.SystemClock.uptimeMillis()
                    a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
                    a.dispatchKeyEvent(KeyEvent(t, t + 40, KeyEvent.ACTION_UP, code, 0))
                }
                return ""
            }
            "text" -> {
                val mode = p["mode"] ?: "replace"
                val text = p["t"] ?: ""
                var done = true
                val latch = java.util.concurrent.CountDownLatch(1)
                main.post {
                    val f = Foreground.get()?.currentFocus as? EditText
                    if (f == null) {
                        done = false
                    } else {
                        when (mode) {
                            "replace" -> { f.setText(text); f.setSelection(f.text.length) }
                            "append" -> f.append(text)
                            "back" -> if (f.text.isNotEmpty()) f.text.delete(f.text.length - 1, f.text.length)
                            "next" -> f.onEditorAction(EditorInfo.IME_ACTION_NEXT)
                        }
                    }
                    latch.countDown()
                }
                latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
                return if (done) "" else "nofield"
            }
        }
        return "command"
    }

    private fun volume(ctx: Context, k: String) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        when (k) {
            "volup" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "voldown" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            else -> {
                if (Build.VERSION.SDK_INT >= 23) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
                } else {
                    val v = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (v > 0) { lastVolume = v; am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI) }
                    else am.setStreamVolume(AudioManager.STREAM_MUSIC, if (lastVolume > 0) lastVolume else 5, AudioManager.FLAG_SHOW_UI)
                }
            }
        }
    }
}
