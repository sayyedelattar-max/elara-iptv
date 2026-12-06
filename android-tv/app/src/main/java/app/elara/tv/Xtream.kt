package app.elara.tv

import android.util.JsonReader
import android.util.JsonToken
import java.io.IOException
import java.io.InputStreamReader
import java.net.URLEncoder

data class Account(
    val ok: Boolean,
    val status: String,
    val expires: Long,
    val maxConnections: String,
    val activeConnections: String,
    val message: String,
)

/** One programme in a channel's guide; times in milliseconds. */
data class Program(val title: String, val start: Long, val end: Long)

data class SeriesInfo(val plot: String, val img: String, val rating: String, val genre: String, val episodes: List<Episode>)

data class VodInfo(val plot: String, val genre: String, val rating: String, val duration: String, val year: String, val cast: String)

/** Xtream Codes "player_api.php" client. Big lists are streamed, never held as one big string. */
class XtreamApi(private val server: String, private val user: String, private val pass: String) {

    private fun api(action: String?, extra: String = ""): String =
        "$server/player_api.php?username=${enc(user)}&password=${enc(pass)}" +
            (if (action != null) "&action=$action" else "") + extra

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private inline fun <T> read(url: String, timeoutMs: Int = 60000, block: (JsonReader) -> T): T {
        val c = Net.open(url, timeoutMs)
        try {
            val r = JsonReader(InputStreamReader(c.inputStream, Charsets.UTF_8))
            r.isLenient = true
            return try {
                block(r)
            } catch (e: IllegalStateException) {
                throw IOException("The server did not return valid data")
            } catch (e: java.io.EOFException) {
                throw IOException("The server returned an empty answer")
            }
        } finally {
            c.disconnect()
        }
    }

    fun account(): Account = read(api(null), 20000) { r ->
        var info = emptyMap<String, String>()
        if (r.peek() != JsonToken.BEGIN_OBJECT) throw IOException("The server did not return valid data")
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() == "user_info" && r.peek() == JsonToken.BEGIN_OBJECT) info = flat(r) else r.skipValue()
        }
        r.endObject()
        val auth = info["auth"] ?: "1"
        val status = info["status"] ?: ""
        val ok = info.isNotEmpty() && auth != "0" && !status.equals("Disabled", true) && !status.equals("Banned", true)
        val exp = (info["exp_date"] ?: "").toLongOrNull()?.times(1000) ?: 0L
        val msg = when {
            info.isEmpty() || auth == "0" -> "Wrong username or password"
            status.equals("Expired", true) -> "This subscription has expired"
            !ok -> "Account is $status"
            else -> ""
        }
        Account(ok, status, exp, info["max_connections"] ?: "", info["active_cons"] ?: "", msg)
    }

    fun categories(kind: Int): List<Category> {
        val action = when (kind) {
            LIVE -> "get_live_categories"
            MOVIE -> "get_vod_categories"
            else -> "get_series_categories"
        }
        val out = ArrayList<Category>()
        read(api(action), 30000) { r ->
            eachObject(r) { m ->
                val id = m["category_id"] ?: return@eachObject
                out.add(Category(id, (m["category_name"] ?: id).trim()))
            }
        }
        return out
    }

    fun streams(kind: Int, onItem: (Item) -> Unit) {
        val action = when (kind) {
            LIVE -> "get_live_streams"
            MOVIE -> "get_vod_streams"
            else -> "get_series"
        }
        read(api(action), 120000) { r ->
            eachObject(r) { m ->
                val title = (m["name"] ?: "").trim()
                if (kind == SERIES) {
                    val id = m["series_id"] ?: return@eachObject
                    onItem(Item(SERIES, id, title, m["cover"] ?: "", m["category_id"] ?: "", extra = m["rating"] ?: "", added = (m["last_modified"] ?: m["added"] ?: "").toLongOrNull() ?: 0L))
                } else {
                    val id = m["stream_id"] ?: return@eachObject
                    onItem(
                        Item(
                            kind, id, title, m["stream_icon"] ?: "", m["category_id"] ?: "",
                            ext = m["container_extension"] ?: "",
                            extra = if (kind == LIVE) (m["epg_channel_id"] ?: "") else (m["rating"] ?: ""),
                            added = (m["added"] ?: "").toLongOrNull() ?: 0L,
                        ),
                    )
                }
            }
        }
    }

    /** What is on now and next for one channel (empty when the provider has no guide for it). */
    fun shortEpg(streamId: String, limit: Int = 3): List<Program> = read(api("get_short_epg", "&stream_id=$streamId&limit=$limit"), 10000) { r ->
        val out = ArrayList<Program>()
        if (r.peek() == JsonToken.BEGIN_OBJECT) {
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() == "epg_listings" && r.peek() == JsonToken.BEGIN_ARRAY) {
                    eachObject(r) { m ->
                        val start = m["start_timestamp"]?.toLongOrNull() ?: 0L
                        val end = m["stop_timestamp"]?.toLongOrNull() ?: 0L
                        if (start > 0 && end > start) out.add(Program(decode(m["title"] ?: ""), start * 1000, end * 1000))
                    }
                } else {
                    r.skipValue()
                }
            }
            r.endObject()
        } else {
            r.skipValue()
        }
        out.sortedBy { it.start }
    }

    /** Guide texts come base64-encoded; plain text is passed through. */
    private fun decode(t: String): String = try {
        String(android.util.Base64.decode(t, android.util.Base64.DEFAULT), Charsets.UTF_8).trim().ifEmpty { t }
    } catch (e: Exception) {
        t
    }

    fun vodInfo(id: String): VodInfo = read(api("get_vod_info", "&vod_id=$id"), 20000) { r ->
        var info = emptyMap<String, String>()
        if (r.peek() == JsonToken.BEGIN_OBJECT) {
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() == "info" && r.peek() == JsonToken.BEGIN_OBJECT) info = flat(r) else r.skipValue()
            }
            r.endObject()
        } else {
            r.skipValue()
        }
        VodInfo(
            plot = info["plot"] ?: info["description"] ?: "",
            genre = info["genre"] ?: "",
            rating = info["rating"] ?: "",
            duration = info["duration"] ?: "",
            year = (info["releasedate"] ?: info["releaseDate"] ?: "").take(4),
            cast = info["cast"] ?: info["actors"] ?: "",
        )
    }

    fun seriesInfo(id: String): SeriesInfo = read(api("get_series_info", "&series_id=$id"), 30000) { r ->
        var info = emptyMap<String, String>()
        val eps = ArrayList<Episode>()
        if (r.peek() != JsonToken.BEGIN_OBJECT) throw IOException("The server did not return valid data")
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "info" -> if (r.peek() == JsonToken.BEGIN_OBJECT) info = flat(r) else r.skipValue()
                "episodes" -> when (r.peek()) {
                    JsonToken.BEGIN_OBJECT -> {
                        r.beginObject()
                        while (r.hasNext()) {
                            val seasonKey = r.nextName()
                            readEpisodes(r, seasonKey.toIntOrNull() ?: 0, eps)
                        }
                        r.endObject()
                    }
                    JsonToken.BEGIN_ARRAY -> {
                        r.beginArray()
                        var s = 1
                        while (r.hasNext()) readEpisodes(r, s++, eps)
                        r.endArray()
                    }
                    else -> r.skipValue()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        eps.sortWith(compareBy({ it.season }, { it.num }))
        SeriesInfo(
            plot = info["plot"] ?: "",
            img = info["cover"] ?: "",
            rating = info["rating"] ?: "",
            genre = info["genre"] ?: "",
            episodes = eps,
        )
    }

    // ---- JSON helpers

    private fun readEpisodes(r: JsonReader, season: Int, out: MutableList<Episode>) {
        if (r.peek() != JsonToken.BEGIN_ARRAY) {
            r.skipValue()
            return
        }
        r.beginArray()
        while (r.hasNext()) {
            if (r.peek() != JsonToken.BEGIN_OBJECT) {
                r.skipValue()
                continue
            }
            var id = ""
            var num = 0
            var title = ""
            var ext = ""
            var img = ""
            var dur = 0L
            var sn = season
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "id" -> id = scalar(r)
                    "episode_num" -> num = scalar(r).toIntOrNull() ?: 0
                    "title" -> title = scalar(r)
                    "container_extension" -> ext = scalar(r)
                    "season" -> sn = scalar(r).toIntOrNull() ?: season
                    "info" -> if (r.peek() == JsonToken.BEGIN_OBJECT) {
                        val m = flat(r)
                        img = m["movie_image"] ?: ""
                        dur = m["duration_secs"]?.toLongOrNull() ?: 0L
                    } else {
                        r.skipValue()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (id.isNotEmpty()) out.add(Episode(id, sn, num, title, ext, img, dur))
        }
        r.endArray()
    }

    /** Reads a string / number / boolean, tolerating nulls and anything else. */
    private fun scalar(r: JsonReader): String = when (r.peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
        JsonToken.BOOLEAN -> r.nextBoolean().toString()
        else -> {
            r.skipValue()
            ""
        }
    }

    /** One JSON object as name -> text; nested values are skipped. */
    private fun flat(r: JsonReader): Map<String, String> {
        val m = HashMap<String, String>()
        r.beginObject()
        while (r.hasNext()) {
            val n = r.nextName()
            when (r.peek()) {
                JsonToken.STRING, JsonToken.NUMBER -> m[n] = r.nextString()
                JsonToken.BOOLEAN -> m[n] = r.nextBoolean().toString()
                else -> r.skipValue()
            }
        }
        r.endObject()
        return m
    }

    /** Calls [cb] for each object in an array (or each value of an object-of-objects). */
    private fun eachObject(r: JsonReader, cb: (Map<String, String>) -> Unit) {
        when (r.peek()) {
            JsonToken.BEGIN_ARRAY -> {
                r.beginArray()
                while (r.hasNext()) {
                    if (r.peek() == JsonToken.BEGIN_OBJECT) cb(flat(r)) else r.skipValue()
                }
                r.endArray()
            }
            JsonToken.BEGIN_OBJECT -> {
                r.beginObject()
                while (r.hasNext()) {
                    r.nextName()
                    if (r.peek() == JsonToken.BEGIN_OBJECT) cb(flat(r)) else r.skipValue()
                }
                r.endObject()
            }
            else -> r.skipValue()
        }
    }
}
