package app.elara.tv

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

class M3uEntry(val name: String, val group: String, val logo: String, val tvgId: String, val url: String)

object M3u {
    private val attr = Regex("""([\w-]+)\s*=\s*"([^"]*)"""")
    private val videoExt = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "m4v", "mpg", "mpeg", "webm")
    private val episodeTag = Regex("""(?i)\bS\d{1,2}\s?E\d{1,3}\b""")
    private val seriesWords = listOf("series", "مسلسل", "serie")
    private val movieWords = listOf("movie", "film", "vod", "فيلم", "افلام", "أفلام", "cinema")

    fun parse(input: InputStream, onEntry: (M3uEntry) -> Unit) {
        val rd = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
        var name = ""
        var group = ""
        var logo = ""
        var tvg = ""
        var pending = false
        var first = true
        while (true) {
            var line = rd.readLine() ?: break
            if (first) {
                line = line.removePrefix("\uFEFF")
                first = false
            }
            line = line.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF", true)) {
                val attrs = HashMap<String, String>()
                for (m in attr.findAll(line)) attrs[m.groupValues[1].lowercase()] = m.groupValues[2]
                val lastQuote = line.lastIndexOf('"')
                val comma = line.indexOf(',', if (lastQuote >= 0) lastQuote else 0)
                val shown = if (comma >= 0) line.substring(comma + 1).trim() else ""
                name = shown.ifEmpty { attrs["tvg-name"] ?: "" }
                group = attrs["group-title"]?.takeIf { it.isNotEmpty() } ?: group  // keeps a #EXTGRP seen just before
                logo = attrs["tvg-logo"] ?: ""
                tvg = attrs["tvg-id"] ?: ""
                pending = true
            } else if (line.startsWith("#EXTGRP:", true)) {
                if (group.isEmpty()) group = line.substring(8).trim()
            } else if (line.startsWith("#")) {
                // other directives are ignored
            } else {
                val n = if (pending && name.isNotEmpty()) name else line.substringAfterLast('/').substringBefore('?')
                onEntry(M3uEntry(n, group, logo, tvg, line))
                name = ""; group = ""; logo = ""; tvg = ""; pending = false
            }
        }
    }

    fun kindOf(e: M3uEntry): Int {
        val u = e.url.lowercase()
        val path = u.substringBefore('?')
        if ("/movie/" in path) return MOVIE
        if ("/series/" in path) return SERIES
        val ext = path.substringAfterLast('.', "")
        val g = e.group.lowercase()
        if (ext in videoExt) {
            return if (episodeTag.containsMatchIn(e.name) || seriesWords.any { it in g }) SERIES else MOVIE
        }
        if (ext == "ts" || ext == "m3u8" || ext == "m3u") return LIVE
        if (seriesWords.any { it in g }) return SERIES
        if (movieWords.any { it in g }) return MOVIE
        return LIVE
    }
}
