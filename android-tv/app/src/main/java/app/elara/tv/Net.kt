package app.elara.tv

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Net {
    const val UA = "Elara/1.0 (Android TV)"
    const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 9; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/110.0 Safari/537.36"

    /** Opens a URL, following redirects by hand (HttpURLConnection will not cross http <-> https). */
    fun open(url: String, timeoutMs: Int = 20000, ua: String = UA): HttpURLConnection {
        var u = url
        for (i in 0 until 6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", ua)
            c.setRequestProperty("Accept", "*/*")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrEmpty()) throw IOException("redirect without a location")
                u = URL(URL(u), loc).toString()
                continue
            }
            if (code >= 400) {
                c.disconnect()
                throw IOException("HTTP $code")
            }
            return c
        }
        throw IOException("too many redirects")
    }

    fun normalizeServer(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return s
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
        s = s.substringBefore("/player_api.php").substringBefore("/get.php").substringBefore("/c/")
        return s.trimEnd('/')
    }
}
