package tr.emre.gazetem.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

class HttpResult(val url: String, val status: Int, val body: ByteArray?, val contentType: String, val error: String?) {
    val ok get() = status in 200..299 && body != null
    fun text(): String = body?.toString(Charsets.UTF_8) ?: ""
}

/** Basit, bağımlılıksız HTTP istemcisi. Engelleri aşmaz: 401/403/429 olduğu gibi raporlanır. */
object Http {
    const val UA_TOKEN = "BenimGazetem"
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) BenimGazetem/1.0 (kisisel okuyucu; robots.txt'ye uyar)"
    var timeoutMs = 15000
    private const val MAX_BYTES = 6 * 1024 * 1024

    fun get(url: String, accept: String = "*/*"): HttpResult {
        var current = url
        try {
            repeat(6) {
                val c = URL(current).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
                c.setRequestProperty("User-Agent", USER_AGENT)
                c.setRequestProperty("Accept", accept)
                c.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.5")
                c.setRequestProperty("Accept-Encoding", "gzip")
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: return HttpResult(current, code, null, "", "Yönlendirme adresi yok")
                    current = URI(current).resolve(loc.replace(" ", "%20")).toString()
                    c.disconnect(); return@repeat
                }
                val stream: InputStream? = if (code >= 400) c.errorStream else c.inputStream
                val bytes = stream?.let { s -> read(if ("gzip".equals(c.contentEncoding, true)) GZIPInputStream(s) else s) }
                val ct = c.contentType ?: ""
                c.disconnect()
                return HttpResult(current, code, if (code in 200..299) bytes else null, ct, if (code in 200..299) null else httpMessage(code))
            }
            return HttpResult(current, 0, null, "", "Çok fazla yönlendirme")
        } catch (e: IOException) {
            return HttpResult(current, 0, null, "", e.javaClass.simpleName + ": " + (e.message ?: "bağlantı hatası"))
        } catch (e: Exception) {
            return HttpResult(current, 0, null, "", e.javaClass.simpleName + ": " + (e.message ?: "hata"))
        }
    }

    private fun read(s: InputStream): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(16384); var total = 0
        s.use { while (true) { val n = it.read(buf); if (n < 0) break; out.write(buf, 0, n); total += n; if (total > MAX_BYTES) break } }
        return out.toByteArray()
    }

    fun httpMessage(code: Int) = when (code) {
        401 -> "Giriş gerekiyor"; 402 -> "Ödeme duvarı"; 403 -> "Erişim yasak (403)"; 404 -> "Sayfa bulunamadı (404)"
        410 -> "Kaldırılmış (410)"; 429 -> "Çok fazla istek (429)"; in 500..599 -> "Sunucu hatası ($code)"; else -> "HTTP $code"
    }
}

/** RFC 9309'a göre robots.txt denetimi. */
object Robots {
    private class Rules(val rules: List<Pair<Boolean, String>>, val disallowAll: Boolean)
    private val cache = ConcurrentHashMap<String, Rules>()
    var enabled = true

    fun allowed(url: String): Boolean {
        if (!enabled) return true
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        val origin = "${u.scheme}://${u.host}${if (u.port > 0) ":" + u.port else ""}"
        val rules = cache.getOrPut(origin) { load(origin) }
        if (rules.disallowAll) return false
        val path = (u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
        var best: Pair<Boolean, String>? = null
        for (r in rules.rules) {
            if (r.second.isEmpty()) continue
            if (matches(r.second, path)) {
                val b = best
                if (b == null || r.second.length > b.second.length || (r.second.length == b.second.length && r.first)) best = r
            }
        }
        return best?.first ?: true
    }

    private fun matches(pattern: String, path: String): Boolean {
        val anchored = pattern.endsWith("$")
        val p = if (anchored) pattern.dropLast(1) else pattern
        val rx = buildString { append('^'); p.forEach { ch -> if (ch == '*') append(".*") else append(Regex.escape(ch.toString())) }; if (anchored) append('$') }
        return Regex(rx).containsMatchIn(path)
    }

    private fun load(origin: String): Rules {
        val r = Http.get("$origin/robots.txt", "text/plain")
        if (r.status in 400..499) return Rules(emptyList(), false) // erişilemez: serbest
        if (r.status == 0 || r.status >= 500) return Rules(emptyList(), true) // ulaşılamıyor: tedbiren yasak
        return parse(r.text())
    }

    /** Test için açık. */
    fun parseForTest(txt: String, path: String): Boolean {
        val rules = parse(txt)
        if (rules.disallowAll) return false
        var best: Pair<Boolean, String>? = null
        for (r in rules.rules) if (r.second.isNotEmpty() && matches(r.second, path)) { val b = best; if (b == null || r.second.length > b.second.length || (r.second.length == b.second.length && r.first)) best = r }
        return best?.first ?: true
    }

    private fun parse(txt: String): Rules {
        // grupları topla
        data class G(val agents: MutableList<String> = ArrayList(), val rules: MutableList<Pair<Boolean, String>> = ArrayList())
        val groups = ArrayList<G>(); var cur: G? = null; var lastWasAgent = false
        for (raw in txt.lines()) {
            val line = raw.substringBefore('#').trim(); if (line.isEmpty()) continue
            val k = line.substringBefore(':').trim().lowercase(); val v = line.substringAfter(':', "").trim()
            when (k) {
                "user-agent" -> { if (!lastWasAgent || cur == null) { cur = G(); groups += cur }; cur.agents += v.lowercase(); lastWasAgent = true }
                "allow", "disallow" -> { cur?.rules?.add((k == "allow") to v); lastWasAgent = false }
                else -> lastWasAgent = false
            }
        }
        val me = Http.UA_TOKEN.lowercase()
        val specific = groups.filter { g -> g.agents.any { it != "*" && me.contains(it) } }
        val chosen = if (specific.isNotEmpty()) specific else groups.filter { "*" in it.agents }
        return Rules(chosen.flatMap { it.rules }, false)
    }
}
