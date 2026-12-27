package tr.emre.gazetem.core

import java.net.URLEncoder

/**
 * Haftanın konusu: konuyu Vikipedi'den uzun biçimde toplar (ana madde + ilgili maddeler),
 * tek bir okuma metni yapar ve 7 güne böler. Yapay zekâ kullanılmaz; bölme sözcük sayısı
 * ve bölüm başlıklarına göre yapılır. Sonuç hafta boyunca aynı kalsın diye önbelleğe yazılır.
 */
object Weekly {
    data class Part(val day: Int, val title: String, val paragraphs: List<String>, val sources: List<Pair<String, String>>) {
        val words: Int get() = paragraphs.sumOf { Text.wordCount(it) }
    }
    data class Course(val theme: String, val parts: List<Part>)

    var maxPerArticle = 2600
    var maxTotal = 11000

    private fun wikiUrl(t: String) = "https://tr.wikipedia.org/wiki/" + URLEncoder.encode(t.replace(' ', '_'), "UTF-8").replace("+", "_")

    /** Bir maddeyi tam (sınırlı) metin ve ilgili madde başlıklarıyla getirir. */
    fun fetchArticle(title: String): Triple<Article, String, List<String>>? {
        val url = wikiUrl(title)
        if (!Robots.allowed(url)) return null
        val r = Http.get(url, "text/html"); if (!r.ok) return null
        val doc = Html.parse(r.body!!, r.url)
        // ilgili maddeler: "Ana madde" notları ve "Ayrıca bakınız"
        val related = LinkedHashSet<String>()
        fun add(a: org.jsoup.nodes.Element) { val t = a.attr("title").trim(); if (t.isNotEmpty() && !t.contains(':')) related += t }
        doc.select(".hatnote a[href^=/wiki/]").forEach(::add)
        val see = doc.select("h2").firstOrNull { Text.lowerTr(it.text()).contains("ayrıca bakınız") }
        var el = (see?.parent()?.takeIf { it.hasClass("mw-heading") } ?: see)?.nextElementSibling()
        while (el != null && el.tagName() != "h2" && !el.hasClass("mw-heading")) { el.select("a[href^=/wiki/]").forEach(::add); el = el.nextElementSibling() }
        val art = Html.wiki(doc)
        if (art.paragraphs.isEmpty()) return null
        return Triple(art, r.url, related.toList())
    }

    fun build(theme: String, titles: List<String>): Course? {
        val queue = ArrayList(titles.ifEmpty { listOf(theme) })
        val blocks = ArrayList<String>(); val sources = ArrayList<Pair<String, String>>()
        val seen = HashSet<String>(); var total = 0; var i = 0
        while (i < queue.size && total < maxTotal && sources.size < 9) {
            val t = queue[i++]; if (!seen.add(Text.titleKey(t))) continue
            val got = fetchArticle(t) ?: continue
            val (art, url, related) = got
            if (i == 1) related.take(6).forEach { if (queue.none { q -> Text.titleKey(q) == Text.titleKey(it) }) queue += it }
            val (ps, _) = Text.limitParagraphs(art.paragraphs, minOf(maxPerArticle, maxTotal - total))
            if (ps.isEmpty()) continue
            blocks += "# " + art.title.ifBlank { t }
            blocks += ps
            sources += art.title.ifBlank { t } to url
            total += ps.sumOf { Text.wordCount(it) }
        }
        if (blocks.isEmpty()) return null
        return Course(theme, split(blocks, sources))
    }

    /** Metni sözcük sayısına göre 7 parçaya böler; mümkünse madde/bölüm başında keser. */
    fun split(blocks: List<String>, sources: List<Pair<String, String>>, days: Int = 7): List<Part> {
        var remaining = blocks.sumOf { if (it.startsWith("#")) 0 else Text.wordCount(it) }
        var target = maxOf(1, remaining / days)
        val parts = ArrayList<MutableList<String>>(); var cur = ArrayList<String>(); var count = 0
        var currentArticle = ""
        val partArticles = ArrayList<MutableSet<String>>(); var curArticles = LinkedHashSet<String>()
        for ((idx, b) in blocks.withIndex()) {
            val isHead = b.startsWith("# ") || b.startsWith("## ")
            val remainingParts = days - parts.size
            val shouldCut = parts.size < days - 1 && count > 0 && (
                (isHead && count >= target * 0.75) || (!isHead && count >= target * 1.25)
            )
            if (shouldCut && remainingParts > 1) {
                parts += cur; partArticles += curArticles
                remaining -= count; target = maxOf(1, remaining / (days - parts.size))
                cur = ArrayList(); curArticles = LinkedHashSet(); count = 0
                // yeni gün bir madde ortasında başlıyorsa okuyucu nerede olduğunu bilsin
                if (!b.startsWith("# ") && currentArticle.isNotEmpty()) cur += "# $currentArticle (devam)"
            }
            if (b.startsWith("# ")) currentArticle = b.removePrefix("# ").removeSuffix(" (devam)")
            if (currentArticle.isNotEmpty()) curArticles += currentArticle
            cur += b
            if (!isHead) count += Text.wordCount(b)
            if (idx == blocks.lastIndex) { parts += cur; partArticles += curArticles }
        }
        val srcMap = sources.toMap()
        return parts.mapIndexed { i, p ->
            val firstHead = p.firstOrNull { it.startsWith("## ") }?.removePrefix("## ")
            val art = partArticles[i].firstOrNull() ?: ""
            val title = listOfNotNull(art.takeIf { it.isNotBlank() }, firstHead?.takeIf { it != art }).joinToString(" › ").ifBlank { "Bölüm ${i + 1}" }
            // "# " madde başlıklarını PDF'in anladığı "## " biçimine çevir
            val paras = p.map { if (it.startsWith("# ")) "## " + it.removePrefix("# ") else it }
            Part(i + 1, title, paras, partArticles[i].mapNotNull { a -> srcMap[a]?.let { a to it } })
        }
    }

    // ---- önbellek biçimi (düz metin) ----
    fun serialize(c: Course): String = buildString {
        append("THEME\t").append(c.theme).append('\n')
        for (p in c.parts) {
            append("PART\t").append(p.day).append('\t').append(p.title).append('\n')
            p.sources.forEach { append("SRC\t").append(it.first).append('\t').append(it.second).append('\n') }
            p.paragraphs.forEach { append("P\t").append(it.replace('\n', ' ')).append('\n') }
        }
    }

    fun deserialize(s: String): Course? {
        var theme = ""; val parts = ArrayList<Part>()
        var day = 0; var title = ""; var ps = ArrayList<String>(); var src = ArrayList<Pair<String, String>>()
        fun flush() { if (day > 0) parts += Part(day, title, ps, src) }
        for (line in s.lines()) {
            val f = line.split('\t')
            when (f[0]) {
                "THEME" -> theme = f.getOrElse(1) { "" }
                "PART" -> { flush(); day = f.getOrElse(1) { "0" }.toIntOrNull() ?: 0; title = f.getOrElse(2) { "" }; ps = ArrayList(); src = ArrayList() }
                "SRC" -> src += f.getOrElse(1) { "" } to f.getOrElse(2) { "" }
                "P" -> ps += line.substringAfter('\t')
            }
        }
        flush()
        return if (parts.isEmpty()) null else Course(theme, parts)
    }
}
