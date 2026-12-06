package app.elara.tv

import android.content.Context
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** The one place that knows the current playlist and keeps its catalog fresh. */
object Repo {
    lateinit var store: Store
    private var cache: List<Playlist>? = null

    /** Shown in the top bar while a library is being (re)loaded; null when idle. */
    @Volatile var status: String? = null
    private val listeners = ArrayList<() -> Unit>()

    fun init(ctx: Context) {
        store = Store(ctx)
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun fire() = Bg.ui { ArrayList(listeners).forEach { it() } }

    fun playlists(): List<Playlist> = cache ?: store.playlists().also { cache = it }

    fun active(): Playlist? {
        val all = playlists()
        return all.firstOrNull { it.id == Prefs.active } ?: all.firstOrNull()?.also { Prefs.active = it.id }
    }

    fun save(p: Playlist) { store.savePlaylist(p); cache = null }

    fun delete(id: String) {
        store.deletePlaylist(id)
        cache = null
        if (Prefs.active == id) Prefs.active = ""
        fire()
    }

    fun setActive(id: String) { Prefs.active = id; fire() }

    /** Reloads the library if it has never been loaded or is older than [maxAgeHours]. */
    fun refreshIfStale(maxAgeHours: Int = 12) {
        val p = active() ?: return
        val age = System.currentTimeMillis() - p.synced
        if (p.synced == 0L || age > maxAgeHours * 3600_000L) sync(p) {}
    }

    /** Runs in the background; [done] gets null on success or a readable error, on the main thread. */
    fun sync(pl: Playlist, done: (String?) -> Unit) {
        if (status != null) {
            Bg.ui { done(null) }
            return
        }
        status = L.t("sync.start")
        fire()
        Bg.io {
            var err: String? = null
            try {
                if (pl.type == SRC_XTREAM) syncXtream(pl) else syncM3u(pl)
            } catch (e: Exception) {
                err = friendly(e)
            } finally {
                status = null
                cache = null
            }
            fire()
            Bg.ui { done(err) }
        }
    }

    private fun say(s: String) { status = s; fire() }

    private fun syncXtream(pl: Playlist) {
        val api = XtreamApi(pl.server, pl.user, pl.pass)
        say(L.t("sync.account"))
        val acc = api.account()
        if (!acc.ok) throw IOException(acc.message)
        Prefs.setExpiry(pl.id, acc.expires)

        val cats = ArrayList<Pair<Int, List<Category>>>()
        var failure: Exception? = null
        for (kind in listOf(LIVE, MOVIE, SERIES)) {
            try {
                cats.add(kind to api.categories(kind))
            } catch (e: Exception) {
                failure = e
                cats.add(kind to emptyList())
            }
        }
        var loaded = 0
        store.replaceCatalog(pl.id) { w ->
            for ((kind, list) in cats) {
                list.forEach { w.cat(kind, it) }
                val label = L.t(if (kind == LIVE) "sync.live" else if (kind == MOVIE) "sync.movies" else "sync.series")
                say(label)
                var n = 0
                try {
                    api.streams(kind) { item ->
                        w.item(item)
                        n++
                        if (n % 1000 == 0) say("$label  ${L.num(n)}")
                    }
                    if (n > 0) loaded++
                } catch (e: Exception) {
                    // a panel without movies or series is normal; only a total failure is an error
                    failure = e
                }
            }
            if (loaded == 0) throw failure ?: IOException("This account has no channels")
        }
    }

    private fun syncM3u(pl: Playlist) {
        say(L.t("sync.download"))
        val conn = Net.open(pl.url, 45000)
        try {
            val seen = Array(3) { HashSet<String>() }
            var n = 0
            store.replaceCatalog(pl.id) { w ->
                M3u.parse(conn.inputStream) { e ->
                    val kind = M3u.kindOf(e)
                    val group = e.group.ifBlank { L.t("sync.other") }
                    if (seen[kind].add(group)) w.cat(kind, Category(group, group))
                    w.item(Item(kind, "m${++n}", e.name, e.logo, group, url = e.url, extra = e.tvgId))
                    if (n % 1000 == 0) say("${L.t("sync.loading")}  ${L.num(n)}")
                }
                if (n == 0) throw IOException("No channels found in this list")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun friendly(e: Exception): String = when (e) {
        is NetTimeout -> L.t(if (e.phase == "connect") "err.timeoutConnect" else "err.timeoutWait", e.host, e.seconds)
        is UnknownHostException -> L.t("err.host")
        is SocketTimeoutException -> L.t("err.timeout")
        is SSLException -> L.t("err.ssl")
        else -> e.message ?: e.javaClass.simpleName
    }
}
