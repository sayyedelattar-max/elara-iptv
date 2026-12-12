package app.elara.tv

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.view.View
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** One full page inside MainActivity (a tab, or something pushed on top of the tabs). */
interface Screen {
    val view: View
    fun onShow() {}
    fun onHide() {}

    /** The app is leaving the screen (another activity opens, or the TV goes to Home). */
    fun onPause() {}

    /** Put the remote's focus inside the page. */
    fun focusFirst() {}

    /** Return true if the Back press was used up by the page. */
    fun onBack(): Boolean = false

    fun onDataChanged() {}

    /** Gets every key first; return true to keep it from the rest of the app (used while moving a channel). */
    fun onKey(e: android.view.KeyEvent): Boolean = false

    /** The Menu key (or the visible options button): actions for what the remote is on. */
    fun onMenuKey(): Boolean = false
}

object Sys {
    fun isMuted(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val zero = am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        return if (Build.VERSION.SDK_INT >= 23) zero || am.isStreamMute(AudioManager.STREAM_MUSIC) else zero
    }

    fun toast(ctx: Context, text: String) {
        Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
    }

    fun clock(ctx: Context): String = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date())

    fun mmss(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s % 60) else String.format(java.util.Locale.US, "%d:%02d", m, s % 60)
    }
}

data class QItem(val key: String, val title: String, val img: String, val url: String)

/** Starts the player. The player re-reads lists from the database, so only small values travel in the intent. */
object Play {
    fun live(ctx: Context, plId: String, cid: String, itemId: String) {
        ctx.startActivity(
            Intent(ctx, PlayerActivity::class.java)
                .putExtra("mode", "live").putExtra("pl", plId).putExtra("cid", cid).putExtra("iid", itemId),
        )
    }

    fun vod(ctx: Context, plId: String, queue: List<QItem>, index: Int, startMs: Long) {
        val arr = JSONArray()
        for (q in queue.drop(index).take(80)) {
            arr.put(JSONObject().put("k", q.key).put("t", q.title).put("i", q.img).put("u", q.url))
        }
        ctx.startActivity(
            Intent(ctx, PlayerActivity::class.java)
                .putExtra("mode", "vod").putExtra("pl", plId).putExtra("queue", arr.toString()).putExtra("start", startMs),
        )
    }

    fun resumePoint(plId: String, key: String): Long {
        val h = Repo.store.hist(plId, key) ?: return 0L
        return if (h.pos > 30_000 && (h.dur <= 0L || h.pos < h.dur * 95 / 100)) h.pos else 0L
    }

    /** Plays a channel, or a movie / M3U entry directly (a movie resumes where it stopped). */
    fun item(ctx: Context, pl: Playlist, item: Item, cid: String = "*", fromStart: Boolean = false) {
        if (item.kind == LIVE) {
            live(ctx, pl.id, cid, item.id)
        } else {
            val key = "${item.kind}:${item.id}"
            val q = listOf(QItem(key, item.title, item.img, pl.urlFor(item)))
            vod(ctx, pl.id, q, 0, if (fromStart) 0L else resumePoint(pl.id, key))
        }
    }

    fun hist(ctx: Context, pl: Playlist, h: Hist) {
        if (h.kind == LIVE) {
            live(ctx, pl.id, "*", h.key.substringAfter(':'))
        } else {
            val start = if (h.pos > 30_000 && (h.dur <= 0L || h.pos < h.dur * 95 / 100)) h.pos else 0L
            vod(ctx, pl.id, listOf(QItem(h.key, h.title, h.img, h.url)), 0, start)
        }
    }
}
