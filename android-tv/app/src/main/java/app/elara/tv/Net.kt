package app.elara.tv

import android.os.SystemClock
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL

/** A request that got no answer; says whether it never connected or connected and then waited. */
class NetTimeout(val phase: String, val seconds: Int, val host: String) : IOException("timeout $phase $host")

object Net {
    const val UA = "Elara/1.0 (Android TV)"
    const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 9; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/110.0 Safari/537.36"

    /** Opens a URL, following redirects by hand (HttpURLConnection will not cross http <-> https). */
    fun open(url: String, timeoutMs: Int = 20000, ua: String = UA): HttpURLConnection {
        var u = url
        for (i in 0 until 6) {
            val c = connect(u, timeoutMs, ua)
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

    /**
     * Connects, and does not give up at the first failure. Old Android stacks and some home networks fail in ways a
     * newer TV does not notice, so a connection that never comes up is retried in turn:
     *  1. straight to the server's IPv4 address (a dead IPv6 address makes the old stack wait for nothing);
     *  2. to addresses found through Cloudflare / Google DNS (the TV's or router's own DNS may give a wrong address);
     * and an answer that never arrives is retried once without compression.
     * These retries only run after a failure, and only for plain http:// addresses.
     */
    private fun connect(u: String, timeoutMs: Int, ua: String): HttpURLConnection {
        val plain = u.startsWith("http://", true)
        var firstError: IOException
        try {
            return attempt(u, timeoutMs, ua, null, 10000, false)
        } catch (e: IOException) {
            firstError = e
        }
        val e = firstError
        if (!plain) throw e
        val host = try { URL(u).host } catch (x: Exception) { return throwIt(e) }
        val tried = HashSet<String>()
        if (e is NetTimeout && e.phase == "wait") {
            // connected but silent: try again without compression
            try { return attempt(u, timeoutMs, ua, null, 10000, true) } catch (x: IOException) { throw e }
        }
        val retry = (e is NetTimeout && e.phase == "connect") || e is java.net.ConnectException || e is java.net.UnknownHostException
        if (!retry) throw e
        try {
            InetAddress.getAllByName(host).filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress?.let { v4 ->
                tried.add(v4)
                try { return attempt(u, timeoutMs, ua, v4, 7000, false) } catch (x: IOException) { /* next */ }
            }
        } catch (x: Exception) { /* no system address at all: the DNS answer below may still work */ }
        for (ip in dohIpv4(host).filter { it !in tried }.take(2)) {
            try { return attempt(u, timeoutMs, ua, ip, 7000, false) } catch (x: IOException) { /* next */ }
        }
        throw e
    }

    private fun throwIt(e: IOException): Nothing = throw e

    /** The server's IPv4 addresses according to Cloudflare's, then Google's, DNS-over-HTTPS. */
    fun dohIpv4(host: String): List<String> {
        for (q in listOf("https://cloudflare-dns.com/dns-query?name=$host&type=A", "https://dns.google/resolve?name=$host&type=A")) {
            try {
                val c = URL(q).openConnection() as HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 5000
                c.setRequestProperty("Accept", "application/dns-json")
                val text = c.inputStream.bufferedReader().use { it.readText() }
                c.disconnect()
                val ans = org.json.JSONObject(text).optJSONArray("Answer") ?: continue
                val out = ArrayList<String>()
                for (i in 0 until ans.length()) {
                    val o = ans.getJSONObject(i)
                    if (o.optInt("type") == 1) out.add(o.getString("data"))
                }
                if (out.isNotEmpty()) return out
            } catch (x: Exception) {
                // try the next resolver
            }
        }
        return emptyList()
    }

    private fun attempt(u: String, timeoutMs: Int, ua: String, ip: String?, connectMs: Int, identity: Boolean): HttpURLConnection {
        val orig = URL(u)
        val target = if (ip == null) orig else URL(orig.protocol, ip, orig.port, orig.file)
        val c = target.openConnection() as HttpURLConnection
        c.connectTimeout = minOf(timeoutMs, connectMs)
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Accept", "*/*")
        if (identity) c.setRequestProperty("Accept-Encoding", "identity")
        if (ip != null) {
            c.setRequestProperty("Host", if (orig.port > 0 && orig.port != orig.defaultPort) "${orig.host}:${orig.port}" else orig.host)
        }
        val t0 = SystemClock.elapsedRealtime()
        fun secs() = ((SystemClock.elapsedRealtime() - t0) / 1000).toInt().coerceAtLeast(1)
        try {
            c.connect()
        } catch (e: SocketTimeoutException) {
            c.disconnect()
            throw NetTimeout("connect", secs(), orig.host)
        }
        try {
            c.responseCode
        } catch (e: SocketTimeoutException) {
            c.disconnect()
            throw NetTimeout("wait", secs(), orig.host)
        }
        return c
    }

    fun normalizeServer(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return s
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
        s = s.substringBefore("/player_api.php").substringBefore("/get.php").substringBefore("/c/")
        return s.trimEnd('/')
    }

    /** A step-by-step report of what happens between this TV and a server, to read off a photo of the screen. */
    fun diagnose(ctx: android.content.Context, url: String, shown: String): String {
        val sb = StringBuilder()
        sb.append("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n")
        try {
            val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val info = cm.activeNetworkInfo
            sb.append("Network: ${if (info == null) "none" else info.typeName + (if (info.isConnected) " connected" else " NOT connected")}\n")
        } catch (e: Exception) {
            sb.append("Network: unknown\n")
        }
        val u = URL(url)
        val port = if (u.port > 0) u.port else u.defaultPort
        sb.append("Server: ${u.host}:$port\n\n")

        var t = SystemClock.elapsedRealtime()
        val addrs = try {
            InetAddress.getAllByName(u.host).toList()
        } catch (e: Exception) {
            sb.append("DNS: FAILED (${e.javaClass.simpleName}) after ${SystemClock.elapsedRealtime() - t} ms\n")
            sb.append("-> The TV cannot find this server's address. Check the name, or the TV's DNS.")
            return sb.toString()
        }
        sb.append("DNS: ${addrs.size} address(es) in ${SystemClock.elapsedRealtime() - t} ms\n")
        var anyOk = false
        for (a in addrs.take(4)) {
            t = SystemClock.elapsedRealtime()
            val kind = if (a is Inet4Address) "IPv4" else "IPv6"
            try {
                Socket().use { s -> s.connect(InetSocketAddress(a, port), 6000) }
                sb.append("  $kind ${a.hostAddress}: connected in ${SystemClock.elapsedRealtime() - t} ms\n")
                anyOk = true
            } catch (e: Exception) {
                sb.append("  $kind ${a.hostAddress}: FAILED (${e.javaClass.simpleName}) after ${SystemClock.elapsedRealtime() - t} ms\n")
            }
        }
        if (!anyOk) {
            t = SystemClock.elapsedRealtime()
            val other = dohIpv4(u.host)
            sb.append("\nOther DNS (Cloudflare / Google): ${if (other.isEmpty()) "no answer" else other.joinToString(", ")} in ${SystemClock.elapsedRealtime() - t} ms\n")
            var fixed = false
            for (ip in other.take(3)) {
                t = SystemClock.elapsedRealtime()
                try {
                    Socket().use { s -> s.connect(InetSocketAddress(ip, port), 6000) }
                    sb.append("  $ip: connected in ${SystemClock.elapsedRealtime() - t} ms\n")
                    fixed = true
                } catch (e: Exception) {
                    sb.append("  $ip: FAILED (${e.javaClass.simpleName}) after ${SystemClock.elapsedRealtime() - t} ms\n")
                }
            }
            sb.append(if (fixed) "\n-> This TV's DNS gives a wrong address for the server. The app now uses the right one by itself; press Save again."
            else "\n-> No address answers on port $port. The server is down, the port is wrong, or this network blocks it.")
            return sb.toString()
        }
        t = SystemClock.elapsedRealtime()
        sb.append("\nGET $shown\n")
        try {
            val c = open(url, 15000)
            val head = SystemClock.elapsedRealtime() - t
            var bytes = 0
            c.inputStream.use { ins ->
                val buf = ByteArray(8192)
                while (bytes < 65536) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    bytes += n
                }
            }
            c.disconnect()
            sb.append("  HTTP ${c.responseCode}: answer after $head ms, $bytes bytes in ${SystemClock.elapsedRealtime() - t} ms\n")
            sb.append("-> The server answers normally from this TV.")
        } catch (e: NetTimeout) {
            sb.append("  ${if (e.phase == "connect") "no connection" else "connected, but no answer"} after ${e.seconds} s\n")
            sb.append("-> ${if (e.phase == "connect") "Connection hangs." else "The server accepts the connection but does not reply (it may refuse this device or be overloaded)."}")
        } catch (e: Exception) {
            sb.append("  FAILED: ${e.javaClass.simpleName}: ${e.message}\n")
        }
        return sb.toString()
    }
}
