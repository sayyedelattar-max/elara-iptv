package app.elara.tv

import android.util.LruCache
import java.util.concurrent.Executors

/**
 * "What is on now" for channels, fetched one channel at a time and only for what is on screen, then remembered
 * for a few minutes. (Panels that have no guide just return nothing and the line stays empty.)
 */
object Epg {
    private class Entry(val at: Long, val list: List<Program>)

    private val cache = LruCache<String, Entry>(700)
    private val pool = Executors.newFixedThreadPool(2)
    private val busy = HashSet<String>()
    private const val KEEP_MS = 5 * 60_000L

    private fun fresh(e: Entry?) = e != null && System.currentTimeMillis() - e.at < KEEP_MS

    /** The programmes of a channel from now on (current first), if already known. */
    fun known(pl: Playlist, id: String): List<Program>? {
        val e = cache.get(pl.id + "|" + id)
        return if (fresh(e)) upcoming(e!!.list) else null
    }

    /** Asks for the guide of a channel; [cb] runs on the main thread. Does nothing for lists without a guide API. */
    fun load(pl: Playlist, id: String, cb: (List<Program>) -> Unit) {
        if (pl.type != SRC_XTREAM) return
        val key = pl.id + "|" + id
        val e = cache.get(key)
        if (fresh(e)) {
            cb(upcoming(e!!.list))
            return
        }
        synchronized(busy) { if (!busy.add(key)) return }
        pool.execute {
            val list = try {
                XtreamApi(pl.server, pl.user, pl.pass).shortEpg(id)
            } catch (t: Exception) {
                emptyList()
            }
            cache.put(key, Entry(System.currentTimeMillis(), list))
            synchronized(busy) { busy.remove(key) }
            Bg.ui { cb(upcoming(list)) }
        }
    }

    /** The programme that is on now, then what follows. */
    fun upcoming(list: List<Program>, now: Long = System.currentTimeMillis()): List<Program> = list.filter { it.end > now }

    fun timeText(ctx: android.content.Context, p: Program): String {
        val f = android.text.format.DateFormat.getTimeFormat(ctx)
        return f.format(java.util.Date(p.start)) + " – " + f.format(java.util.Date(p.end))
    }
}
