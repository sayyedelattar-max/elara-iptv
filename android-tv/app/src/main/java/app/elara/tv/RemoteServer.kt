package app.elara.tv

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * A very small web server so any phone on the same Wi-Fi (iPhone or Android, just a browser) can act as a remote.
 * Requests need the PIN shown on the TV. Wrong PINs are slowed down. Nothing here knows about Android.
 */
class RemoteServer(
    private val port: Int,
    private val pin: () -> String,
    private val page: () -> String,
    /** (command, parameters) -> "" when done, otherwise a short reason it could not be done. */
    private val onCommand: (String, Map<String, String>) -> String,
) {
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private var fails = 0
    private var lockedUntil = 0L

    val isRunning: Boolean get() = running

    fun start(): Boolean {
        if (running) return true
        return try {
            val s = ServerSocket(port, 8)
            server = s
            running = true
            thread(isDaemon = true, name = "remote-server") {
                while (running) {
                    val c = try { s.accept() } catch (e: Exception) { break }
                    thread(isDaemon = true, name = "remote-client") { serve(c) }
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (e: Exception) {}
        server = null
    }

    private fun serve(sock: Socket) {
        try {
            sock.soTimeout = 5000
            val ins = sock.getInputStream()
            val head = readHead(ins) ?: return
            val lines = head.split("\r\n")
            val parts = lines[0].split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val target = parts[1]
            val path = target.substringBefore('?')
            val params = HashMap<String, String>()
            parseForm(target.substringAfter('?', ""), params)
            var length = 0
            for (l in lines.drop(1)) if (l.startsWith("Content-Length:", true)) length = l.substringAfter(':').trim().toIntOrNull() ?: 0
            if (length in 1..8192) {
                val body = ByteArray(length)
                var got = 0
                while (got < length) {
                    val n = ins.read(body, got, length - got)
                    if (n < 0) break
                    got += n
                }
                parseForm(String(body, 0, got, Charsets.UTF_8), params)
            }
            val out = sock.getOutputStream()
            when {
                method == "GET" && (path == "/" || path == "/index.html") -> reply(out, 200, "text/html; charset=utf-8", page())
                path.startsWith("/api/") -> {
                    val now = System.currentTimeMillis()
                    if (now < lockedUntil) {
                        reply(out, 429, "application/json", "{\"ok\":false,\"error\":\"wait\"}")
                    } else if (!samePin(params["pin"] ?: "")) {
                        synchronized(this) {
                            fails++
                            if (fails >= 5) { lockedUntil = now + 30_000; fails = 0 }
                        }
                        reply(out, 403, "application/json", "{\"ok\":false,\"error\":\"pin\"}")
                    } else {
                        fails = 0
                        val err = if (path == "/api/ping") "" else onCommand(path.removePrefix("/api/"), params)
                        reply(out, if (err.isEmpty()) 200 else 409, "application/json", if (err.isEmpty()) "{\"ok\":true}" else "{\"ok\":false,\"error\":\"${err.replace("\"", "'")}\"}")
                    }
                }
                else -> reply(out, 404, "text/plain; charset=utf-8", "not found")
            }
        } catch (e: Exception) {
            // a phone that disconnects half way is normal
        } finally {
            try { sock.close() } catch (e: Exception) {}
        }
    }

    private fun samePin(given: String): Boolean {
        val want = pin()
        if (want.isEmpty() || given.length != want.length) return false
        var diff = 0
        for (i in want.indices) diff = diff or (want[i].code xor given[i].code)
        return diff == 0
    }

    private fun readHead(ins: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 8192) {
            val b = ins.read()
            if (b < 0) return null
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
        }
        return String(buf.toByteArray(), Charsets.ISO_8859_1)
    }

    private fun parseForm(s: String, into: MutableMap<String, String>) {
        if (s.isEmpty()) return
        for (kv in s.split('&')) {
            val k = kv.substringBefore('=')
            if (k.isEmpty()) continue
            into[URLDecoder.decode(k, "UTF-8")] = URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
        }
    }

    private fun reply(out: java.io.OutputStream, code: Int, type: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = when (code) { 200 -> "OK"; 403 -> "Forbidden"; 404 -> "Not Found"; 409 -> "Conflict"; 429 -> "Too Many Requests"; else -> "Error" }
        out.write("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }
}
