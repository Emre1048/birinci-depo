package tr.emre.gazetem.core

import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Bir kaynağı çeker; uydurma içerik üretmez, alamadığını raporlar. */
class Fetcher(
    /** Haber metni için kelime sınırı. */
    private val newsWords: Int = 150,
    private val excerptWords: Int = 90,
    private val columnWords: Int = 2500,
    private val wikiWords: Int = 900,
    /** Kaynak başına en fazla kaç sayfa açılacak (metin için). */
    private val maxPagesPerSource: Int = 12,
    private val log: (String) -> Unit = {},
) {
    data class Result(val items: List<Item>, val report: FetchReport)

    fun fetch(src: Source, wantBodies: Boolean = true, wikiTitles: List<String>? = null): Result {
        val t0 = System.currentTimeMillis()
        return try {
            when (src.type) {
                SrcType.RSS -> rss(src, wantBodies, t0)
                SrcType.HTML -> html(src, wantBodies, t0)
                SrcType.WIKI -> wiki(src, wikiTitles ?: src.extra.split('|').map { it.trim() }.filter { it.isNotEmpty() }, t0)
            }
        } catch (e: Exception) {
            Result(emptyList(), FetchReport(src.id, src.name, src.url, false, error = e.javaClass.simpleName + ": " + e.message, ms = System.currentTimeMillis() - t0))
        }
    }

    private fun blocked(src: Source, t0: Long) = Result(emptyList(), FetchReport(src.id, src.name, src.url, false, robotsBlocked = true, error = "robots.txt izin vermiyor", ms = System.currentTimeMillis() - t0))

    private fun rss(src: Source, wantBodies: Boolean, t0: Long): Result {
        if (!Robots.allowed(src.url)) return blocked(src, t0)
        val r = Http.get(src.url, "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.5")
        if (!r.ok) return Result(emptyList(), FetchReport(src.id, src.name, src.url, false, r.status, error = r.error, ms = System.currentTimeMillis() - t0))
        if (!Feed.looksLikeFeed(r.body!!, r.contentType)) return Result(emptyList(), FetchReport(src.id, src.name, src.url, false, r.status, error = "RSS/Atom değil (HTML döndü)", ms = System.currentTimeMillis() - t0))
        val entries = Feed.parse(r.body, r.url).filter { it.title.isNotBlank() && it.link.startsWith("http") }
        val items = ArrayList<Item>()
        var opened = 0
        for (e in entries.take(40)) {
            var paras = emptyList<String>()
            val fromContent = if (e.content.isNotBlank()) paragraphsFromHtml(e.content) else emptyList()
            if (fromContent.sumOf { Text.wordCount(it) } > 60) paras = fromContent
            var author = e.author
            if (paras.isEmpty() && wantBodies && opened < maxPagesPerSource && (src.kind != Kind.HABER || src.fullText)) {
                if (Robots.allowed(e.link)) {
                    opened++
                    val pr = Http.get(e.link, "text/html")
                    if (pr.ok) runCatching { val a = Html.article(Html.parse(pr.body!!, pr.url)); paras = a.paragraphs; if (author.isBlank()) author = a.author }
                }
            }
            items += finish(src, e.title, e.link, e.published, e.summary, paras, author.ifBlank { src.author })
        }
        return Result(items, FetchReport(src.id, src.name, src.url, items.isNotEmpty(), r.status, items.size, items.count { it.paragraphs.isNotEmpty() }, error = if (items.isEmpty()) "Akışta öğe yok" else null, ms = System.currentTimeMillis() - t0))
    }

    private fun html(src: Source, wantBodies: Boolean, t0: Long): Result {
        if (!Robots.allowed(src.url)) return blocked(src, t0)
        val r = Http.get(src.url, "text/html")
        if (!r.ok) return Result(emptyList(), FetchReport(src.id, src.name, src.url, false, r.status, error = r.error, ms = System.currentTimeMillis() - t0))
        val doc = Html.parse(r.body!!, r.url)
        val limit = if (src.kind == Kind.KOSE) 4 else if (src.kind == Kind.GUNDEM) 40 else maxPagesPerSource + 8
        val links = Html.links(doc, src.linkPattern, limit)
        val items = ArrayList<Item>()
        var opened = 0
        for (l in links) {
            if (src.kind == Kind.GUNDEM || !wantBodies) {
                val (title, note) = splitCount(l.text)
                if (title.length >= 3) items += Item(src.id, src.name, src.kind, src.category, title, l.url, note = note, license = src.license)
                continue
            }
            if (opened >= maxPagesPerSource) break
            if (!Robots.allowed(l.url)) continue
            opened++
            val pr = Http.get(l.url, "text/html")
            if (!pr.ok) continue
            val a = runCatching { Html.article(Html.parse(pr.body!!, pr.url)) }.getOrNull() ?: continue
            val title = a.title.ifBlank { l.text }
            if (title.isBlank()) continue
            items += finish(src, title, pr.url, a.published, a.description, a.paragraphs, a.author.ifBlank { src.author })
            if (src.kind == Kind.KOSE && items.size >= 2) break
        }
        val ok = items.isNotEmpty()
        val err = when { ok -> null; links.isEmpty() -> "Sayfada bağlantı bulunamadı (desen: ${src.linkPattern.ifBlank { "otomatik" }})"; else -> "Bağlantılar açılamadı veya metin çıkmadı" }
        return Result(items, FetchReport(src.id, src.name, src.url, ok, r.status, items.size, items.count { it.paragraphs.isNotEmpty() }, error = err, ms = System.currentTimeMillis() - t0))
    }

    private fun splitCount(t: String): Pair<String, String> {
        val m = Regex("^(.*?)\\s+(\\d[\\d.,]*\\s*(?:b|bin)?)$").find(t)
        return if (m != null) m.groupValues[1].trim() to m.groupValues[2] else t to ""
    }

    private fun wiki(src: Source, titles: List<String>, t0: Long): Result {
        val items = ArrayList<Item>(); val errors = ArrayList<String>()
        val base = src.url.trimEnd('/') + "/"
        for (t in titles) {
            val url = base + URLEncoder.encode(t.replace(' ', '_'), "UTF-8").replace("+", "_").replace("%2F", "/")
            if (!Robots.allowed(url)) { errors += "$t: robots"; continue }
            val r = Http.get(url, "text/html")
            if (!r.ok) { errors += "$t: ${r.error}"; continue }
            val a = runCatching { Html.wiki(Html.parse(r.body!!, r.url)) }.getOrNull()
            if (a == null || a.paragraphs.isEmpty()) { errors += "$t: metin yok"; continue }
            val (ps, _) = Text.limitParagraphs(a.paragraphs, wikiWords)
            items += Item(src.id, src.name, src.kind, src.category, a.title.ifBlank { t }, r.url, author = "Vikipedi katkıcıları",
                summary = a.description, paragraphs = ps, license = src.license.ifBlank { "CC BY-SA 4.0" }, fullText = true)
        }
        val ok = items.isNotEmpty()
        return Result(items, FetchReport(src.id, src.name, src.url, ok, 200, items.size, items.size,
            error = if (errors.isEmpty()) null else errors.joinToString("; ").take(400), ms = System.currentTimeMillis() - t0))
    }

    /** Sayfadan çıkan metin başlıkla ilgisizse (yazar özgeçmişi, öneri kutusu vb.) at. */
    fun relevant(title: String, summary: String, paras: List<String>): Boolean {
        val key = Text.words("$title $summary").filter { it.length > 3 }.toSet()
        if (key.size < 3) return true
        val body = Text.words(paras.filter { !it.startsWith("## ") }.take(4).joinToString(" "))
        return key.count { k -> body.any { b -> b.startsWith(k.take(5)) } } >= 2
    }

    private fun finish(src: Source, title: String, url: String, pub: Long?, summary: String, paras0: List<String>, author: String): Item {
        val sum = Text.clean(summary)
        val paras = if (src.kind == Kind.HABER || src.kind == Kind.ETKINLIK) { if (relevant(title, sum, paras0)) paras0 else emptyList() } else paras0
        val body: List<String>
        val full: Boolean
        when {
            src.kind == Kind.KOSE && src.fullText -> { body = Text.limitParagraphs(paras, columnWords).first; full = body.isNotEmpty() }
            src.kind == Kind.MAKALE && src.fullText -> { body = Text.limitParagraphs(paras, wikiWords).first; full = body.isNotEmpty() }
            src.kind == Kind.MAKALE || src.kind == Kind.KOSE -> {
                // izin yok: sınırlı alıntı
                val first = (listOf(sum) + paras.filter { !it.startsWith("## ") }).firstOrNull { it.length > 40 } ?: ""
                body = if (first.isBlank()) emptyList() else listOf(Text.truncateWords(first, excerptWords)); full = false
            }
            else -> {
                val p = Text.limitParagraphs(paras.filter { !it.startsWith("## ") }, newsWords).first
                body = if (p.isNotEmpty()) p else if (sum.isNotBlank()) listOf(Text.truncateWords(sum, newsWords)) else emptyList()
                full = false
            }
        }
        val who = if (src.kind == Kind.KOSE && src.author.isNotBlank()) src.author else author
        return Item(src.id, src.name, src.kind, src.category, cleanTitle(title, who), url, who, pub, sum, body, src.license, full)
    }

    /** "Başlık | Yazar", "YAZAR: Başlık" gibi ekleri temizler. */
    fun cleanTitle(title: String, author: String): String {
        var t = Text.clean(title)
        if (author.isNotBlank()) {
            val a = Regex.escape(author.trim())
            t = t.replace(Regex("\\s*[|\\-–—:]\\s*$a\\s*$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("^$a\\s*[:|\\-–—]\\s*", RegexOption.IGNORE_CASE), "")
        }
        return t.trim().ifEmpty { Text.clean(title) }
    }

    private fun paragraphsFromHtml(html: String): List<String> {
        val doc = org.jsoup.Jsoup.parseBodyFragment(html)
        val ps = doc.select("p, h2, h3, li").mapNotNull { el ->
            val t = Text.clean(el.text())
            when { t.length < 3 -> null; el.tagName() in setOf("h2", "h3") -> "## $t"; el.tagName() == "li" -> if (t.length > 25) "• $t" else null; t.length > 25 -> t; else -> null }
        }
        return if (ps.isEmpty()) Text.clean(doc.text()).takeIf { it.length > 40 }?.let { listOf(it) } ?: emptyList() else ps
    }

    /** Birden çok kaynağı paralel çeker (aynı alan adına aynı anda en fazla bir istek). */
    fun fetchAll(sources: List<Source>, wantBodies: Boolean = true, threads: Int = 6, onDone: (Result) -> Unit = {}): List<Result> {
        val byHost = sources.groupBy { Text.host(it.url) }
        val pool = Executors.newFixedThreadPool(threads)
        val futures = byHost.values.map { group ->
            pool.submit(Callable { group.map { s -> fetch(s, wantBodies).also { log(it.report.line()); onDone(it) } } })
        }
        val out = futures.flatMap { f -> runCatching { f.get(15, TimeUnit.MINUTES) }.getOrDefault(emptyList()) }
        pool.shutdownNow()
        return out
    }
}
