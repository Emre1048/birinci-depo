package tr.emre.gazetem.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream

data class FeedEntry(val title: String, val link: String, val published: Long?, val summary: String, val content: String, val author: String)

/** RSS 2.0, RSS 1.0/RDF ve Atom ayrıştırıcı. */
object Feed {
    fun looksLikeFeed(body: ByteArray, contentType: String): Boolean {
        if (contentType.contains("xml") || contentType.contains("rss") || contentType.contains("atom")) return true
        val head = String(body, 0, minOf(body.size, 600), Charsets.UTF_8).trimStart()
        return head.startsWith("<?xml") || head.contains("<rss") || head.contains("<feed")
    }

    fun parse(body: ByteArray, baseUrl: String): List<FeedEntry> {
        val doc = Jsoup.parse(ByteArrayInputStream(body), null, baseUrl, Parser.xmlParser())
        val out = ArrayList<FeedEntry>()
        val atom = doc.select("feed > entry")
        if (atom.isNotEmpty()) {
            for (e in atom) {
                val link = e.select("link[rel=alternate]").firstOrNull()?.attr("href")
                    ?: e.select("link").firstOrNull { it.attr("rel").isEmpty() }?.attr("href") ?: e.select("link").firstOrNull()?.attr("href") ?: ""
                out += FeedEntry(
                    title = html2text(child(e, "title")),
                    link = abs(baseUrl, link),
                    published = Text.parseDate(child(e, "published").ifEmpty { child(e, "updated") }),
                    summary = html2text(child(e, "summary")),
                    content = child(e, "content"),
                    author = Text.clean(e.select("author > name").text()),
                )
            }
            return out
        }
        for (e in doc.select("item")) {
            var link = child(e, "link")
            if (link.isEmpty()) link = e.select("guid[isPermaLink!=false]").text().takeIf { it.startsWith("http") } ?: ""
            if (link.isEmpty()) link = e.attr("rdf:about")
            out += FeedEntry(
                title = html2text(child(e, "title")),
                link = abs(baseUrl, Text.clean(link)),
                published = Text.parseDate(child(e, "pubDate").ifEmpty { child(e, "dc|date") }.ifEmpty { child(e, "date") }),
                summary = html2text(child(e, "description")),
                content = child(e, "content|encoded").ifEmpty { child(e, "encoded") },
                author = Text.clean(child(e, "dc|creator").ifEmpty { child(e, "creator") }.ifEmpty { child(e, "author") }),
            )
        }
        return out
    }

    private fun child(e: Element, tag: String): String {
        val c = e.children().firstOrNull { it.tagName().equals(tag.replace("|", ":"), true) } ?: return ""
        return c.wholeText().ifEmpty { c.text() }.trim()
    }

    fun html2text(s: String): String = if (s.contains('<')) Text.clean(Jsoup.parse(s).text()) else Text.clean(Parser.unescapeEntities(s, false))

    fun abs(base: String, href: String): String = runCatching { java.net.URI(base).resolve(href.trim().replace(" ", "%20")).toString() }.getOrDefault(href)
}

data class Article(val title: String, val published: Long?, val author: String, val paragraphs: List<String>, val description: String)

/** HTML sayfalarından bağlantı listesi ve ana metin çıkarma (klasik sezgisel yöntem). */
object Html {
    fun parse(body: ByteArray, url: String): Document = Jsoup.parse(ByteArrayInputStream(body), null, url)

    data class Link(val url: String, val text: String)

    /** Liste sayfasından makale bağlantılarını bul. */
    fun links(doc: Document, pattern: String, max: Int): List<Link> {
        val rx = pattern.takeIf { it.isNotBlank() }?.let { Regex(it, RegexOption.IGNORE_CASE) }
        val host = Text.host(doc.location())
        val seen = HashSet<String>(); val out = ArrayList<Link>()
        val root = doc.selectFirst("main") ?: doc.body() ?: doc
        val anchors = if (rx == null) root.select("a[href]") else doc.select("a[href]")
        for (a in anchors) {
            val href = a.absUrl("href").substringBefore('#')
            if (href.isEmpty() || !href.startsWith("http")) continue
            val text = Text.clean(a.text().ifEmpty { a.attr("title") })
            if (rx != null) {
                if (!rx.containsMatchIn(href)) continue
            } else {
                if (Text.host(href) != host) continue
                val path = runCatching { java.net.URI(href).path }.getOrNull() ?: continue
                if (path.count { it == '/' } < 2 && !path.contains('-')) continue
                if (text.length < 25) continue
                if (a.parents().any { it.tagName() in setOf("nav", "footer", "header") }) continue
            }
            val key = Text.urlKey(href)
            if (seen.add(key)) out += Link(href, text)
            if (out.size >= max) break
        }
        return out
    }

    private val JUNK = "script,style,noscript,iframe,form,nav,footer,header,aside,figure figcaption,button,svg,.share,.social,.related,.comments,.comment,.advert,.ads,.ad,.newsletter,[class*=paylas],[class*=reklam],[id*=reklam],[class*=breadcrumb],[class*=author-box],[class*=author-bio],[class*=authorBox],[class*=author-info],[class*=editor-info],[class*=muhabir],.bio,[class*=yazar-bilgi]"

    fun article(doc: Document): Article {
        val title = Text.clean(meta(doc, "og:title").ifEmpty { doc.selectFirst("h1")?.text() ?: doc.title() })
        val pub = Text.parseDate(meta(doc, "article:published_time").ifEmpty { meta(doc, "datePublished") }
            .ifEmpty { doc.selectFirst("time[datetime]")?.attr("datetime") ?: "" }
            .ifEmpty { jsonLd(doc, "datePublished") })
        val author = Text.clean(meta(doc, "author").ifEmpty { meta(doc, "article:author") }.takeIf { !it.startsWith("http") } ?: "")
        val desc = Text.clean(meta(doc, "og:description").ifEmpty { meta(doc, "description") })
        val work = doc.clone(); work.select(JUNK).remove()
        // aday kapsayıcıyı puanla: doğrudan <p> çocuklarının metin uzunluğu
        var best: Element? = null; var bestScore = 0
        val candidates = work.select("article, [itemprop=articleBody], .article-body, .content, .entry-content, .post-content, .news-content, div, section, main")
        for (c in candidates) {
            var score = 0
            for (p in c.children()) if (p.tagName() == "p" || (p.tagName() == "div" && p.children().isEmpty())) {
                val t = p.text(); if (t.length > 40) score += t.length
            }
            if (c.`is`("[itemprop=articleBody], article")) score = (score * 1.2).toInt()
            if (score > bestScore) { bestScore = score; best = c }
        }
        val ps = ArrayList<String>()
        best?.children()?.forEach { el ->
            val t = Text.clean(el.text())
            when {
                el.tagName() in setOf("h2", "h3") && t.length in 3..120 -> ps += "## $t"
                (el.tagName() == "p" || el.tagName() == "blockquote" || (el.tagName() == "div" && el.children().isEmpty())) && t.length > 25 -> ps += t
                el.tagName() in setOf("ul", "ol") -> el.select("li").forEach { li -> val x = Text.clean(li.text()); if (x.length > 25) ps += "• $x" }
            }
        }
        val filtered = ps.filter { p -> !BOILER.any { b -> Text.lowerTr(p).contains(b) } }.distinct()
        return Article(title, pub, author, filtered, desc)
    }

    private val BOILER = listOf("tüm hakları saklıdır", "abone ol", "bizi takip edin", "çerez", "cookie", "whatsapp kanal", "google news", "haberin devamı", "reklam", "javascript")

    fun meta(doc: Document, name: String): String =
        doc.selectFirst("meta[property=$name], meta[name=$name], meta[itemprop=$name]")?.attr("content")?.trim() ?: ""

    private fun jsonLd(doc: Document, key: String): String {
        for (s in doc.select("script[type=application/ld+json]")) {
            val m = Regex("\"$key\"\\s*:\\s*\"([^\"]+)\"").find(s.data()); if (m != null) return m.groupValues[1]
        }
        return ""
    }

    /** Vikipedi maddesi: giriş ve bölümler, kaynakça vb. atılır. */
    fun wiki(doc: Document): Article {
        val title = Text.clean(doc.selectFirst("#firstHeading")?.text() ?: doc.title().substringBefore(" - "))
        val root = doc.selectFirst("#mw-content-text .mw-parser-output") ?: doc.selectFirst("#mw-content-text") ?: doc.body()
        root.select("sup.reference, .mw-editsection, table, .infobox, .navbox, .thumb, figure, style, .hatnote, .mw-empty-elt, .reflist, .metadata").remove()
        val stop = setOf("kaynakça", "kaynaklar", "dış bağlantılar", "ayrıca bakınız", "notlar", "dipnotlar", "ileri okumalar", "konuyla ilgili yayınlar")
        val ps = ArrayList<String>()
        for (el in root.select("p, h2, h3, ul > li")) {
            val t = Text.clean(el.text())
            if (el.tagName() == "h2" || el.tagName() == "h3") {
                if (Text.lowerTr(t) == "içindekiler" || el.parents().any { it.hasClass("toc") || it.id() == "toc" }) continue
                if (Text.lowerTr(t) in stop) { if (el.tagName() == "h2") break else continue }
                ps += "## $t"
            } else if (el.tagName() == "li") {
                if (t.length > 40 && el.parents().none { it.tagName() == "table" }) ps += "• $t"
            } else if (t.length > 30) ps += t
        }
        return Article(title, null, "", ps, ps.firstOrNull { !it.startsWith("## ") } ?: "")
    }
}
