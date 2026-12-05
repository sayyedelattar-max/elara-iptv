package app.elara.tv

const val LIVE = 0
const val MOVIE = 1
const val SERIES = 2

const val SRC_XTREAM = 0
const val SRC_M3U = 1

data class Playlist(
    val id: String,
    val name: String,
    val type: Int,
    val server: String,
    val user: String,
    val pass: String,
    val url: String,
    val synced: Long = 0,
)

data class Category(val id: String, val name: String, val count: Int = 0, val hidden: Boolean = false)

/** One channel, movie or series. For Xtream panels the stream address is built from the account (url is empty). */
data class Item(
    val kind: Int,
    val id: String,
    val title: String,
    val img: String,
    val cid: String,
    val ext: String = "",
    val url: String = "",
    val extra: String = "",
    val added: Long = 0,
)

data class Episode(
    val id: String,
    val season: Int,
    val num: Int,
    val title: String,
    val ext: String,
    val img: String,
    val durationSecs: Long,
)

/** A row of "recently watched": self-contained, so it can be replayed without looking anything up. */
data class Hist(
    val key: String,
    val kind: Int,
    val title: String,
    val img: String,
    val url: String,
    val pos: Long,
    val dur: Long,
    val ts: Long,
)

fun Playlist.liveUrl(id: String, hls: Boolean): String =
    "$server/live/${user}/${pass}/$id." + if (hls) "m3u8" else "ts"

fun Playlist.urlFor(item: Item): String {
    if (item.url.isNotEmpty()) return item.url
    return when (item.kind) {
        LIVE -> liveUrl(item.id, Prefs.liveHls)
        MOVIE -> "$server/movie/${user}/${pass}/${item.id}." + item.ext.ifEmpty { "mp4" }
        else -> ""
    }
}

fun Playlist.episodeUrl(e: Episode): String = "$server/series/${user}/${pass}/${e.id}." + e.ext.ifEmpty { "mp4" }

/** Search text: lower case, no Arabic diacritics / tatweel, common letter variants folded together. */
object Norm {
    fun text(s: String): String {
        val b = StringBuilder(s.length)
        for (ch in s.lowercase()) {
            when {
                ch in '\u064B'..'\u065F' || ch == '\u0640' || ch == '\u0670' -> {}
                ch == '\u0623' || ch == '\u0625' || ch == '\u0622' -> b.append('\u0627')
                ch == '\u0649' -> b.append('\u064A')
                ch == '\u0629' -> b.append('\u0647')
                else -> b.append(ch)
            }
        }
        return b.toString().trim()
    }
}

/** One quality of a channel, as listed by the provider. */
data class Variant(val item: Item, val label: String, val score: Double, val hevc: Boolean)

/** One entry in a channel list: a channel with all its qualities (or a single line when nothing is merged). */
class Row(val key: String, val name: String, val variants: List<Variant>, val base: String = "") {
    val multi: Boolean get() = variants.size > 1

    /** The quality that plays: the remembered one, else the best that is not HEVC, else the best. */
    fun pick(plId: String): Variant {
        val want = Prefs.quality(plId, key)
        return variants.firstOrNull { it.item.id == want } ?: variants.firstOrNull { !it.hevc } ?: variants[0]
    }

    /** The best picture on offer, read from the provider's own words (4K, FHD, HD). */
    fun bestTag(): String {
        val words = variants.flatMap { it.label.uppercase().split(Regex("\\s+")) }
        for ((tag, re) in TAGS) if (words.any { re.matches(it) }) return tag
        return ""
    }

    companion object {
        private val TAGS = listOf(
            "4K" to Regex("^(4K|UHD|2160P|8K)$"),
            "FHD" to Regex("^(FHD|1080P|POWER|MAX)$"),
            "HD" to Regex("^(HD|720P)$"),
        )
    }
}
