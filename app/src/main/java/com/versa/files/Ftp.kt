package com.versa.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket

class FtpEntry(val name: String, val isDir: Boolean, val size: Long, val modified: Long)

class FtpException(message: String) : Exception(message)

/** A small plain-FTP client (passive mode, no encryption). */
class FtpClient {
    private var sock: Socket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null
    private var host: String = ""
    @Volatile private var cancelled = false

    val connected: Boolean get() = sock?.isConnected == true && sock?.isClosed == false

    private fun reply(): Pair<Int, String> {
        val r = reader ?: throw FtpException("Not connected")
        val first = r.readLine() ?: throw FtpException("Connection closed")
        val sb = StringBuilder(first)
        val code = first.take(3).toIntOrNull() ?: throw FtpException("Bad reply: $first")
        if (first.length > 3 && first[3] == '-') {
            while (true) {
                val line = r.readLine() ?: throw FtpException("Connection closed")
                sb.append('\n').append(line)
                if (line.length >= 4 && line.startsWith(code.toString()) && line[3] == ' ') break
            }
        }
        return code to sb.toString()
    }

    private fun send(cmd: String) {
        val w = writer ?: throw FtpException("Not connected")
        w.write(cmd)
        w.write("\r\n")
        w.flush()
    }

    private fun command(cmd: String): Pair<Int, String> {
        send(cmd)
        return reply()
    }

    fun connect(host: String, port: Int, user: String, pass: String) {
        close()
        this.host = host
        cancelled = false
        val s = Socket()
        s.connect(InetSocketAddress(host, port), 10000)
        s.soTimeout = 20000
        sock = s
        reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
        writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
        val hello = reply()
        if (hello.first != 220) throw FtpException("Server said: ${hello.second}")
        val u = user.ifEmpty { "anonymous" }
        var r = command("USER $u")
        if (r.first == 331) r = command("PASS " + pass.ifEmpty { "guest@" })
        if (r.first != 230) throw FtpException("Login failed: ${r.second}")
        command("OPTS UTF8 ON")
        command("TYPE I")
    }

    fun pwd(): String {
        val r = command("PWD")
        if (r.first != 257) return "/"
        val a = r.second.indexOf('"')
        val b = r.second.lastIndexOf('"')
        return if (a >= 0 && b > a) r.second.substring(a + 1, b) else "/"
    }

    private fun openData(): Socket {
        var port = -1
        val e = command("EPSV")
        if (e.first == 229) {
            val m = Regex("\\|\\|\\|(\\d+)\\|").find(e.second)
            port = m?.groupValues?.get(1)?.toIntOrNull() ?: -1
        }
        if (port < 0) {
            val p = command("PASV")
            if (p.first != 227) throw FtpException("Passive mode failed: ${p.second}")
            val m = Regex("(\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)").find(p.second)
                ?: throw FtpException("Bad passive reply")
            val g = m.groupValues
            port = g[5].toInt() * 256 + g[6].toInt()
        }
        // The control host is used instead of the address in the reply, which is often private behind a router.
        val d = Socket()
        d.connect(InetSocketAddress(host, port), 10000)
        d.soTimeout = 20000
        return d
    }

    fun list(path: String): List<FtpEntry> {
        val dir = path.ifEmpty { "/" }
        val out = try {
            readListing("MLSD $dir", true)
        } catch (e: FtpException) {
            null
        } ?: readListing("LIST $dir", false) ?: emptyList()
        return out.filter { it.name != "." && it.name != ".." && it.name.isNotEmpty() }
            .sortedWith(compareByDescending<FtpEntry> { it.isDir }.thenBy { it.name.lowercase() })
    }

    private fun readListing(cmd: String, mlsd: Boolean): List<FtpEntry>? {
        val d = openData()
        try {
            val r = command(cmd)
            if (r.first >= 400) {
                if (mlsd) return null
                throw FtpException("Can't list this folder: ${r.second}")
            }
            val lines = ArrayList<String>()
            BufferedReader(InputStreamReader(d.getInputStream(), Charsets.UTF_8)).use { br ->
                while (true) {
                    val l = br.readLine() ?: break
                    lines.add(l)
                }
            }
            reply()
            return lines.mapNotNull { if (mlsd) parseMlsd(it) else parseUnix(it) }
        } finally {
            try {
                d.close()
            } catch (e: Exception) {
            }
        }
    }

    private fun parseMlsd(line: String): FtpEntry? {
        val sp = line.indexOf(' ')
        if (sp < 0) return null
        val facts = line.substring(0, sp).split(';').filter { it.contains('=') }
            .associate { it.substringBefore('=').lowercase() to it.substringAfter('=') }
        val name = line.substring(sp + 1)
        val type = facts["type"]?.lowercase() ?: "file"
        if (type == "cdir" || type == "pdir") return null
        val modified = try {
            val f = java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US)
            f.timeZone = java.util.TimeZone.getTimeZone("UTC")
            f.parse((facts["modify"] ?: "").take(14))?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
        return FtpEntry(name, type == "dir", facts["size"]?.toLongOrNull() ?: 0L, modified)
    }

    private fun parseUnix(line: String): FtpEntry? {
        if (line.isBlank() || line.startsWith("total")) return null
        val parts = line.trim().split(Regex("\\s+"), limit = 9)
        if (parts.size < 9) return null
        val flags = parts[0]
        if (flags.isEmpty() || flags[0] !in "dl-") return null
        var name = parts[8]
        if (flags[0] == 'l' && name.contains(" -> ")) name = name.substringBefore(" -> ")
        return FtpEntry(name, flags[0] == 'd' || flags[0] == 'l', parts[4].toLongOrNull() ?: 0L, 0L)
    }

    /** Downloads one file. onBytes gets the running total; call cancel() from another thread to stop. */
    fun download(path: String, target: File, onBytes: (Long) -> Unit) {
        val d = openData()
        try {
            val r = command("RETR $path")
            if (r.first >= 400) throw FtpException("Can't download: ${r.second}")
            var total = 0L
            d.getInputStream().use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled) throw FtpException("Cancelled")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        onBytes(total)
                    }
                }
            }
            reply()
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            try {
                d.close()
            } catch (e: Exception) {
            }
        }
    }

    /** Stops a running download; the connection is closed because the server is mid-transfer. */
    fun cancel() {
        cancelled = true
        close()
    }

    fun close() {
        try {
            if (connected) send("QUIT")
        } catch (e: Exception) {
        }
        try {
            sock?.close()
        } catch (e: Exception) {
        }
        sock = null
        reader = null
        writer = null
    }
}

/** The one FTP connection. It outlives the screen so a download can go on in the background. */
object FtpSession {
    val client = FtpClient()

    /** True while a download is running. */
    var busy by mutableStateOf(false)
}
