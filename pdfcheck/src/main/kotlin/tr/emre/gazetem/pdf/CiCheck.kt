package tr.emre.gazetem.pdf

import tr.emre.gazetem.core.*
import java.io.File
import java.io.FileOutputStream

/**
 * GitHub Actions'ta çalışır: tüm varsayılan kaynakları gerçekten çeker,
 * kaynak raporunu yazar, örnek sabah baskısını ve ayrı PDF'leri üretir.
 */
fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "ci-out" }).apply { mkdirs() }
    val fontDir = File(args.getOrElse(1) { "fonts" })
    // Ağ erişimi gerektirmeyen el yazısı dizgi testi: her iki baskıda da bölüm en sonda.
    val handwritingPdf = GazettePdf { name -> File(fontDir, name).inputStream() }
    for (type in EditionType.values()) {
        val sample = Edition(type = type, date = "2027-01-02", generatedAt = 0L,
            news = emptyList(), columns = emptyList(), articles = emptyList(), gundem = emptyList(),
            events = emptyList(), place = null, placeMapUrl = "", coach = null, theme = null,
            exercises = emptyList(), gaps = emptyList(), reports = emptyList())
        val bytes = java.io.ByteArrayOutputStream().use { b -> handwritingPdf.render(sample, b); b.toByteArray() }
        org.apache.pdfbox.pdmodel.PDDocument.load(bytes).use { d ->
            val expected = if (type == EditionType.SABAH) 3 else 2
            val first = org.apache.pdfbox.text.PDFTextStripper().apply {
                startPage = d.numberOfPages - expected + 1; endPage = startPage
            }.getText(d)
            val last = org.apache.pdfbox.text.PDFTextStripper().apply {
                startPage = d.numberOfPages; endPage = startPage
            }.getText(d)
            check(first.contains("El yazısı çalışmaları")) { "El yazısı ilk sayfası eksik: $type" }
            check(last.contains("Cümle ve serbest yazı") && last.contains("Kendini değerlendir")) { "El yazısı son sayfası eksik: $type" }
            println("El yazısı PDF testi başarılı: $type, $expected sayfa")
        }
    }
    val sources = DefaultSources.all()
    val logLines = ArrayList<String>()
    val fetcher = Fetcher(log = { println(it); synchronized(logLines) { logLines += it } })
    val t0 = System.currentTimeMillis()
    val feedSources = sources.filter { it.type != SrcType.WIKI }
    val results = fetcher.fetchAll(feedSources)

    val md = StringBuilder()
    md.append("# Kaynak testi\n\nÇalışma: ${Text.fmtDateTime(System.currentTimeMillis())} · süre ${(System.currentTimeMillis() - t0) / 1000} sn\n\n")
    val okCount = results.count { it.report.ok }
    md.append("Çalışan kaynak: **$okCount / ${results.size}**\n\n")
    for (k in Kind.values()) {
        val rs = results.filter { r -> sources.first { it.id == r.report.sourceId }.kind == k }
        if (rs.isEmpty()) continue
        md.append("## ${k.label}\n\n")
        for (r in rs.sortedBy { it.report.ok }) {
            val rep = r.report
            md.append("- ${if (rep.ok) "✅" else "❌"} **${rep.name}** `${rep.sourceId}` — ")
            if (rep.ok) md.append("${rep.items} öğe, ${rep.withBody} metinli, ${rep.ms / 1000.0} sn") else md.append((rep.error ?: "hata") + if (rep.httpStatus > 0) " (HTTP ${rep.httpStatus})" else "")
            md.append("\n")
            r.items.take(3).forEach { i ->
                val words = i.paragraphs.sumOf { Text.wordCount(it) }
                md.append("  - ${i.title.take(90)} · ${Text.fmtDateTime(i.published)} · $words kelime · ${i.url.take(100)}\n")
            }
        }
        md.append("\n")
    }

    val ed = Pipeline(Settings(), EmptyHistory, log = { println(it) }, progress = { println("… $it") })
        .build(EditionType.SABAH, sources, prefetched = results)
    md.append("## Örnek sabah baskısı\n\n")
    md.append("- Haber: ${ed.news.size} (" + ed.news.groupBy { it.category }.entries.joinToString { "${it.key} ${it.value.size}" } + ")\n")
    md.append("- Metinli haber: ${ed.news.count { it.paragraphs.isNotEmpty() }}\n")
    md.append("- Köşe yazısı: ${ed.columns.size} (" + ed.columns.joinToString { it.author + ": " + it.title.take(50) + " [" + it.paragraphs.sumOf { p -> Text.wordCount(p) } + " kelime]" } + ")\n")
    md.append("- Makale: ${ed.articles.size} (tam metin ${ed.articles.count { it.fullText }}, alıntı ${ed.articles.count { !it.fullText }})\n")
    md.append("- Gündem: ${ed.gundem.size} · Etkinlik: ${ed.events.size} · Tema: ${ed.theme?.name} / ${ed.theme?.article?.title}\n")
    md.append("- Wiki raporu: " + ed.reports.filter { it.sourceId.startsWith("wiki") }.joinToString { it.line() } + "\n\n")
    md.append("### Eksikler\n\n"); ed.gaps.forEach { md.append("- $it\n") }

    val pdf = GazettePdf { name -> File(fontDir, name).inputStream() }
    for (part in GazettePdf.Part.values()) {
        val f = File(out, "ornek-sabah" + (if (part.fileTag.isNotEmpty()) "-" + part.name.lowercase() else "") + ".pdf")
        try {
            val pages = FileOutputStream(f).use { pdf.render(ed, it, part) }
            md.append("\nPDF ${part.title}: $pages sayfa, ${f.length() / 1024} KB")
            // doğrulama: metin çıkar, Türkçe karakter kontrolü
            if (part == GazettePdf.Part.TUMU) {
                org.apache.pdfbox.pdmodel.PDDocument.load(f).use { d ->
                    val text = org.apache.pdfbox.text.PDFTextStripper().apply { startPage = 1; endPage = 3 }.getText(d)
                    md.append("\n\nİlk 3 sayfadan metin örneği:\n\n```\n" + text.take(1500) + "\n```\n")
                    val links = d.pages.sumOf { p -> p.annotations.size }
                    md.append("\nToplam bağlantı: $links · Yer imi: ${d.documentCatalog.documentOutline?.children()?.count() ?: 0}\n")
                }
            }
        } catch (e: Throwable) {
            md.append("\nPDF ${part.title} HATA: ${e}\n```\n${e.stackTrace.take(12).joinToString("\n")}\n```\n")
        }
    }
    // ---- Kaynak bul: katalog ve site keşfi testi ----
    try {
        md.append("\n\n## Kaynak bul kataloğu\n\n")
        val cands = Discovery.probeAll(Discovery.CATALOG)
        md.append("Çalışan: ${cands.count { it.probe?.ok == true }} / ${cands.size} · taze: ${cands.count { it.probe?.fresh == true }}\n\n")
        cands.sortedBy { it.probe?.ok == true }.forEach { c -> md.append("- ${if (c.probe?.ok == true) "✅" else "❌"} ${c.entry.name} — ${c.probe?.summary()} · ${c.entry.url}\n") }
        md.append("\n### Siteden keşif\n\n")
        for (site in listOf("esgazete.com", "arkeofili.com", "www.hurriyet.com.tr/yazarlar/ertugrul-ozkok/")) {
            val r = Discovery.fromSite(site)
            md.append("- $site → " + r.joinToString(" | ") { "${it.entry.type} ${it.entry.url.take(70)} ${it.entry.pattern} [${it.probe?.summary()}]" } + "\n")
        }
        md.append("\n### Konu: Stoacılık\n\n")
        md.append("- Vikipedi: ${Discovery.wikiCandidate("Stoacılık")?.note}\n")
        md.append("- Konuyla ilgili siteler: ${Discovery.topicSites("Stoacılık")}\n")
        md.append("- Konu araması 'savunma': ${Discovery.search("savunma").map { it.name }}\n")
    } catch (e: Throwable) { md.append("\nKeşif testi HATA: $e\n") }
    // ---- Köşe yazarı dizini ----
    try {
        md.append("\n\n## Köşe yazarı dizini\n\n")
        val scans = Columnists.scanAll()
        val all = scans.flatMap { it.columnists }
        md.append("Toplam yazar: **${all.size}** · gazete: ${scans.count { it.columnists.isNotEmpty() }} / ${scans.size}\n\n")
        scans.forEach { r -> md.append("- ${if (r.columnists.isNotEmpty()) "✅" else "❌"} ${r.paper.name}: ${r.columnists.size} yazar" + (r.error?.let { " — $it" } ?: "") + " · örnek: " + r.columnists.take(6).joinToString { it.name } + "\n") }
        File(out, "yazarlar.tsv").writeText(all.joinToString("\n") { "${it.paper}\t${it.name}\t${it.page}" })
        md.append("\n### Favori çözümleme denemesi\n\n")
        val tries = scans.filter { it.columnists.isNotEmpty() }.take(8).map { it.columnists.first() }
        for (c in tries) {
            val (src, pr) = runCatching { Columnists.resolve(c) }.getOrElse { null to null } ?: (null to null)
            md.append("- ${c.name} (${c.paper}) → desen `${src?.linkPattern}` · ${pr?.summary()} · ${pr?.samples?.firstOrNull()}\n")
        }
    } catch (e: Throwable) { md.append("\nYazar dizini HATA: $e\n") }
    // ---- Haftanın konusu: 7 günlük bölme ----
    try {
        md.append("\n\n## Haftanın konusu: Hunlar (7 gün)\n\n")
        val td = Extras.THEME_ROTATION.first()
        val course = Weekly.build(td.name, td.titles)
        if (course == null) md.append("Alınamadı\n") else {
            md.append("Toplam: ${course.parts.sumOf { it.words }} kelime, kaynak: ${course.parts.flatMap { it.sources }.distinct().joinToString { it.first }}\n\n")
            course.parts.forEach { p -> md.append("- Gün ${p.day}: ${p.title} — ${p.words} kelime\n") }
        }
    } catch (e: Throwable) { md.append("\nHaftalık konu HATA: $e\n") }
    File(out, "kaynak-raporu.md").writeText(md.toString())
    println(md)
}
