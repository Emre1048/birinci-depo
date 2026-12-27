package tr.emre.gazetem.core

import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Köşe yazarı dizini: gazetelerin "Yazarlar" sayfalarını tarayıp yazar adlarını ve sayfalarını çıkarır.
 * Yalnızca kullanıcının favorilere eklediği yazarlar baskıda çekilir.
 */
object Columnists {
    data class Paper(val name: String, val index: String)
    data class Columnist(val name: String, val paper: String, val page: String) {
        val slug: String get() = runCatching { URI(page).path.trim('/').substringAfterLast('/') }.getOrDefault("")
    }
    data class ScanResult(val paper: Paper, val columnists: List<Columnist>, val error: String?)

    val PAPERS = listOf(
        Paper("Hürriyet", "https://www.hurriyet.com.tr/yazarlar/"),
        Paper("Milliyet", "https://www.milliyet.com.tr/yazarlar/"),
        Paper("Sözcü", "https://www.sozcu.com.tr/yazarlar"),
        Paper("Sabah", "https://www.sabah.com.tr/yazarlar"),
        Paper("Karar", "https://www.karar.com/yazarlar"),
        Paper("Cumhuriyet", "https://www.cumhuriyet.com.tr/yazarlar"),
        Paper("T24", "https://t24.com.tr/yazarlar"),
        Paper("Habertürk", "https://www.haberturk.com/yazarlar"),
        Paper("Yeni Şafak", "https://www.yenisafak.com/yazarlar"),
        Paper("Türkiye", "https://www.turkiyegazetesi.com.tr/yazarlar"),
        Paper("Star", "https://www.star.com.tr/yazarlar/"),
        Paper("Akşam", "https://www.aksam.com.tr/yazarlar"),
        Paper("Posta", "https://www.posta.com.tr/yazarlar"),
        Paper("Korkusuz", "https://www.korkusuz.com.tr/yazarlar"),
        Paper("BirGün", "https://www.birgun.net/yazarlar"),
        Paper("Nefes", "https://www.nefes.com.tr/yazarlar"),
        Paper("Dünya", "https://www.dunya.com/yazarlar"),
        Paper("Ekonomim", "https://www.ekonomim.com/yazarlar"),
        Paper("Yeniçağ", "https://www.yenicaggazetesi.com.tr/yazarlar"),
        Paper("Halk TV", "https://halktv.com.tr/yazarlar"),
        Paper("Yetkin Report", "https://yetkinreport.com/yazarlar/"),
    )

    private val AUTHOR_PATH = Regex("(?:^|/)(?:yazarlar|yazar|htyazarlar|kose-yazarlari|author)/([a-z0-9][a-z0-9-]{2,60})/?$")
    private val KORKUSUZ_PATH = Regex("^/([a-z0-9-]{4,60})-a\\d+/?$")
    private val NAME = Regex("^[\\p{Lu}][\\p{L}.'’-]+(?: [\\p{Lu}][\\p{L}.'’-]*){1,3}$")
    private val ARTICLE_UNDER_AUTHOR = Regex("^(.*?/(?:yazarlar|yazar))/([a-z0-9][a-z0-9-]{2,60})/(?:\\d{4}/|[a-z0-9-]{8,})")
    private val GROUP_WORDS = listOf("yazar", "yazan", "yazilar", "yazılar", "gazete", "spor", "konuk", "yaşam", "yasam", "internet", "tümü", "arşiv", "arsiv", "köşe", "kose")
    private val NOT_NAMES = setOf("tüm yazarlar", "tümü", "yazarlar", "köşe yazarları", "daha fazla", "devamı", "tüm yazıları", "diğer yazıları")

    private fun titleCase(slug: String) = slug.split('-').filter { it.isNotBlank() && !it.all(Char::isDigit) }
        .joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Text.TR) } }

    private fun nameFrom(a: org.jsoup.nodes.Element, slug: String): String? {
        val candidates = ArrayList<String>()
        a.select("[class*=name], [class*=author], [class*=yazar], strong, b, h3, h4, span").forEach { candidates += Text.clean(it.ownText().ifBlank { it.text() }) }
        candidates += Text.clean(a.attr("title"))
        a.selectFirst("img[alt]")?.let { candidates += Text.clean(it.attr("alt")) }
        val full = Text.clean(a.text()); candidates += full
        val w = full.split(' ').filter { it.isNotBlank() }
        for (k in listOf(2, 3)) if (w.size > k) { candidates += w.take(k).joinToString(" "); candidates += w.takeLast(k).joinToString(" ") }
        val slugWords = slug.split('-').filter { it.length > 1 && !it.all(Char::isDigit) }
        // yazarın adı slug'la aynı sözcüklerden oluşmalı (Türkçe harf farkları için ilk 3 harf)
        fun matchesSlug(n: String) = slugWords.isNotEmpty() && Text.titleKey(Text.asciiFold(n)).split(' ').count { w -> slugWords.any { it.startsWith(w.take(3)) } } >= minOf(2, slugWords.size)
        return candidates.map { it.removeSuffix(" Tüm Yazıları").trim() }.firstOrNull { n ->
            n.length in 5..40 && NAME.matches(n) && Text.lowerTr(n) !in NOT_NAMES && matchesSlug(n) && n.split(' ').size <= slugWords.size + 1
        }
    }

    fun scan(p: Paper): ScanResult {
        if (!Robots.allowed(p.index)) return ScanResult(p, emptyList(), "robots.txt izin vermiyor")
        val r = Http.get(p.index, "text/html")
        if (!r.ok) return ScanResult(p, emptyList(), r.error)
        val list = parseIndex(p, Html.parse(r.body!!, r.url))
        return ScanResult(p, list, if (list.isEmpty()) "Yazar bağlantısı bulunamadı" else null)
    }

    fun parseIndex(p: Paper, doc: org.jsoup.nodes.Document): List<Columnist> {
        val host = Text.host(doc.location())
        val map = LinkedHashMap<String, Columnist>()
        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").substringBefore('#').substringBefore('?')
            if (!href.startsWith("http") || Text.host(href) != host) continue
            val path = runCatching { URI(href).path }.getOrNull() ?: continue
            var page = href
            val slug = AUTHOR_PATH.find(path)?.groupValues?.get(1) ?: KORKUSUZ_PATH.find(path)?.groupValues?.get(1)
                ?: ARTICLE_UNDER_AUTHOR.find(path)?.let { m -> page = URI(href).let { "${it.scheme}://${it.host}" } + m.groupValues[1] + "/" + m.groupValues[2]; m.groupValues[2] } ?: continue
            if (slug in setOf("tum-yazarlar", "yazarlar", "arsiv", "page", "sayfa")) continue
            val key = Text.urlKey(page)
            val name = nameFrom(a, slug) ?: map[key]?.name ?: if (slug.count { it == '-' } in 1..3 && !slug.any(Char::isDigit)) titleCase(slug) else null
            if (name == null || GROUP_WORDS.any { Text.lowerTr(name).contains(it) }) continue
            val prev = map[key]
            // slug'dan üretilen ad yerine sayfadaki gerçek (Türkçe harfli) adı tercih et
            val nice = if (name == name.uppercase(Text.TR)) name.split(' ').joinToString(" ") { w -> Text.lowerTr(w).replaceFirstChar { it.titlecase(Text.TR) } } else name
            if (prev == null || (prev.name == titleCase(slug) && nice != prev.name)) map[key] = Columnist(nice, p.name, page)
        }
        return map.values.toList()
    }

    fun scanAll(papers: List<Paper> = PAPERS, threads: Int = 6, onEach: (ScanResult) -> Unit = {}): List<ScanResult> {
        val pool = Executors.newFixedThreadPool(threads)
        val fs = papers.map { p -> pool.submit(Callable { runCatching { scan(p) }.getOrElse { ScanResult(p, emptyList(), it.message) }.also(onEach) }) }
        val out = fs.mapIndexed { i, f -> runCatching { f.get(60, TimeUnit.SECONDS) }.getOrElse { ScanResult(papers[i], emptyList(), "zaman aşımı") } }
        pool.shutdownNow()
        return out
    }

    /**
     * Favoriye eklenen yazar için kaynak oluşturur: yazar sayfasındaki yazı bağlantılarının
     * kalıbını bulur ve bir yazının gerçekten açılıp açılmadığını dener.
     */
    fun resolve(c: Columnist): Pair<Source, Discovery.Probe> {
        val base = Source("kose-" + (Text.host(c.page).substringBefore('.') + "-" + c.slug).take(50), "${c.name} · ${c.paper}", Kind.KOSE, "Köşe yazısı",
            SrcType.HTML, c.page, author = c.name, fullText = true)
        var pattern = ""
        val r = if (Robots.allowed(c.page)) Http.get(c.page, "text/html") else null
        if (r != null && r.ok) {
            val doc = Html.parse(r.body!!, r.url)
            val slugRx = Text.rxEscape(c.slug)
            // 1) yazı adresinde yazarın slug'ı geçiyorsa en güvenilir desen budur
            val withSlug = Html.links(doc, "/$slugRx/[^/?#]{8,}", 20).filter { Text.urlKey(it.url) != Text.urlKey(c.page) }
            pattern = if (withSlug.size >= 2) "/$slugRx/[^/?#]{8,}" else Discovery.suggestPattern(doc)?.first ?: ""
        }
        val src = base.copy(linkPattern = pattern)
        val probe = Discovery.probe(src)
        return src to probe
    }
}
