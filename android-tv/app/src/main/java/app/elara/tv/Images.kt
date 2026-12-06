package app.elara.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Tiny image loader tuned for a weak TV box: two download threads, images decoded at the size they are
 * shown, a memory cache sized from the app's heap, and a trimmed disk cache.
 */
object Images {
    private lateinit var dir: File
    private val failed = Collections.synchronizedSet(HashSet<String>())
    private val pool = Executors.newFixedThreadPool(2)
    private val mem = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 8).coerceAtMost(48L * 1024 * 1024)).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    @Volatile var loaded = 0
    @Volatile var failedCount = 0
    @Volatile var lastError = ""
    private val colors = LruCache<String, Int>(400)

    /** The average colour of an image already seen, for the screen's ambient glow. */
    fun colorOf(url: String?): Int? = if (url == null) null else colors.get(url)

    fun init(ctx: Context) {
        dir = File(ctx.cacheDir, "img")
        dir.mkdirs()
        Bg.io { trim(80L * 1024 * 1024) }
    }

    fun clearFailures() = failed.clear()

    /** [onLoaded] runs on the main thread once the picture is on screen (so a placeholder can be hidden). */
    fun load(view: ImageView, url: String?, w: Int, h: Int, placeholder: Drawable? = null, onLoaded: (() -> Unit)? = null) {
        if (url.isNullOrBlank() || !url.startsWith("http")) {
            view.tag = null
            view.setImageDrawable(placeholder)
            return
        }
        val key = "$url@$w"
        val hit = mem.get(key)
        if (hit != null) {
            view.tag = url
            view.setImageBitmap(hit)
            onLoaded?.invoke()
            return
        }
        view.tag = url
        view.setImageDrawable(placeholder)
        if (failed.contains(url)) return
        pool.execute {
            val bmp = try {
                fetch(url, w, h)
            } catch (e: Throwable) {
                lastError = (e.message ?: e.javaClass.simpleName).take(60) + "  " + url.take(70)
                null
            }
            if (bmp == null) {
                failed.add(url)
                failedCount++
            } else {
                loaded++
                mem.put(key, bmp)
                colors.put(url, average(bmp))
                Bg.ui {
                    if (view.tag == url) {
                        view.alpha = 0f
                        view.setImageBitmap(bmp)
                        view.animate().alpha(1f).setDuration(200).start()
                        onLoaded?.invoke()
                    }
                }
            }
        }
    }

    private fun average(b: Bitmap): Int {
        val one = Bitmap.createScaledBitmap(b, 1, 1, true)
        val c = one.getPixel(0, 0)
        if (one !== b) one.recycle()
        return c or 0xFF000000.toInt()
    }

    private fun fileFor(url: String): File {
        val d = MessageDigest.getInstance("MD5").digest(url.toByteArray())
        return File(dir, d.joinToString("") { "%02x".format(it) })
    }

    private fun fetch(url: String, w: Int, h: Int): Bitmap? {
        val f = fileFor(url)
        if (!f.exists() || f.length() == 0L) {
            var c: java.net.HttpURLConnection? = null
            var last: Exception? = null
            for (ua in listOf(Net.BROWSER_UA, "okhttp/4.9.3", Net.UA)) {
                try {
                    c = Net.open(url, 8000, ua)
                    break
                } catch (e: Exception) {
                    last = e
                    if (e is java.net.UnknownHostException) break
                }
            }
            if (c == null) throw last ?: java.io.IOException("no answer")
            try {
                val tmp = File(f.path + ".tmp")
                var total = 0L
                c.inputStream.use { ins ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > 6L * 1024 * 1024) throw java.io.IOException("image too large")
                            out.write(buf, 0, n)
                        }
                    }
                }
                tmp.renameTo(f)
            } finally {
                c.disconnect()
            }
        } else {
            f.setLastModified(System.currentTimeMillis())
        }
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) {
            f.delete()
            return null
        }
        var sample = 1
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
        val d = BitmapFactory.Options()
        d.inSampleSize = sample
        return BitmapFactory.decodeFile(f.path, d)
    }

    private fun trim(maxBytes: Long) {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            total -= f.length()
            f.delete()
            if (total <= maxBytes * 3 / 4) break
        }
    }
}
