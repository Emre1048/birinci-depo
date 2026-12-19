package tr.emre.gazetem.core

import org.jsoup.nodes.Document
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Kaynak keşfi (yapay zekâsız):
 * 1) Konu: yerleşik, etiketli Türkçe kaynak kataloğunda arama + canlı test.
 * 2) Site: sayfadaki RSS etiketleri, yaygın RSS adresleri; yoksa robots.txt izin veriyorsa sayfa tarama ve bağlantı deseni önerisi.
 */
object Discovery {
    data class Entry(val name: String, val url: String, val kind: Kind, val category: String, val tags: String, val type: SrcType = SrcType.RSS, val pattern: String = "", val author: String = "")

    data class Probe(
        val ok: Boolean, val status: Int = 0, val items: Int = 0, val lastPublished: Long? = null, val perDay: Double = 0.0,
        val withText: Int = 0, val samples: List<String> = emptyList(), val robotsBlocked: Boolean = false, val error: String? = null,
    ) {
        /** Taze: son 3 gün içinde yazı var. */
        val fresh: Boolean get() = ok && lastPublished != null && System.currentTimeMillis() - lastPublished < 3L * 86400_000
        fun summary(): String = when {
            robotsBlocked -> "robots.txt izin vermiyor"
            !ok -> (error ?: "hata") + if (status > 0) " (HTTP $status)" else ""
            else -> buildString {
                append(if (lastPublished != null) "son yazı ${ago(lastPublished)}" else "tarih bilgisi yok")
                if (perDay >= 0.5) append(" · günde ~${Math.round(perDay)} yazı")
                append(" · $items öğe")
                if (withText > 0) append(" · metin var")
            }
        }
    }

    data class Candidate(val entry: Entry, val probe: Probe?, val note: String = "")

    fun ago(ms: Long): String {
        val m = (System.currentTimeMillis() - ms) / 60000
        return when { m < 0 -> "az önce"; m < 60 -> "$m dk önce"; m < 48 * 60 -> "${m / 60} saat önce"; else -> "${m / 1440} gün önce" }
    }

    // ---------------- katalog ----------------
    private fun n(name: String, url: String, cat: String, tags: String) = Entry(name, url, Kind.HABER, cat, tags)
    private fun a(name: String, url: String, cat: String, tags: String) = Entry(name, url, Kind.MAKALE, cat, tags)

    val CATALOG: List<Entry> = listOf(
        // Genel / Türkiye
        n("Anadolu Ajansı · Güncel", "https://www.aa.com.tr/tr/rss/default?cat=guncel", "Türkiye", "gündem türkiye son dakika ajans"),
        n("Anadolu Ajansı · Politika", "https://www.aa.com.tr/tr/rss/default?cat=politika", "Türkiye", "siyaset politika meclis"),
        n("Anadolu Ajansı · Spor", "https://www.aa.com.tr/tr/rss/default?cat=spor", "Türkiye", "spor futbol basketbol"),
        n("Anadolu Ajansı · Sağlık", "https://www.aa.com.tr/tr/rss/default?cat=saglik", "Bilim", "sağlık tıp hastalık"),
        n("Anadolu Ajansı · Eğitim", "https://www.aa.com.tr/tr/rss/default?cat=egitim", "Türkiye", "eğitim okul üniversite öğrenme"),
        n("TRT Haber · Gündem", "https://www.trthaber.com/gundem_articles.rss", "Türkiye", "gündem türkiye"),
        n("TRT Haber · Son dakika", "https://www.trthaber.com/sondakika_articles.rss", "Türkiye", "son dakika gündem"),
        n("TRT Haber · Ekonomi", "https://www.trthaber.com/ekonomi_articles.rss", "Ekonomi", "ekonomi piyasa"),
        n("TRT Haber · Dünya", "https://www.trthaber.com/dunya_articles.rss", "Dünya", "dünya uluslararası"),
        n("TRT Haber · Bilim-Teknoloji", "https://www.trthaber.com/bilim_teknoloji_articles.rss", "Teknoloji", "bilim teknoloji"),
        n("TRT Haber · Sağlık", "https://www.trthaber.com/saglik_articles.rss", "Bilim", "sağlık tıp"),
        n("TRT Haber · Kültür-Sanat", "https://www.trthaber.com/kultur_sanat_articles.rss", "Kültür-Sanat", "kültür sanat kitap sinema müzik"),
        n("TRT Haber · Eğitim", "https://www.trthaber.com/egitim_articles.rss", "Türkiye", "eğitim okul"),
        n("NTV · Gündem", "https://www.ntv.com.tr/gundem.rss", "Türkiye", "gündem"),
        n("NTV · Türkiye", "https://www.ntv.com.tr/turkiye.rss", "Türkiye", "türkiye gündem"),
        n("NTV · Dünya", "https://www.ntv.com.tr/dunya.rss", "Dünya", "dünya"),
        n("NTV · Ekonomi", "https://www.ntv.com.tr/ekonomi.rss", "Ekonomi", "ekonomi"),
        n("NTV Para", "https://www.ntv.com.tr/ntvpara.rss", "Yatırım", "yatırım borsa para finans"),
        n("NTV · Teknoloji", "https://www.ntv.com.tr/teknoloji.rss", "Teknoloji", "teknoloji bilim"),
        n("NTV · Sağlık", "https://www.ntv.com.tr/saglik.rss", "Bilim", "sağlık tıp beslenme uzun yaşam"),
        n("NTV · Yaşam", "https://www.ntv.com.tr/yasam.rss", "Türkiye", "yaşam"),
        n("NTV · Eğitim", "https://www.ntv.com.tr/egitim.rss", "Türkiye", "eğitim"),
        n("NTV · Otomobil", "https://www.ntv.com.tr/otomobil.rss", "Teknoloji", "otomobil araba otomotiv"),
        n("CNN Türk · Türkiye", "https://www.cnnturk.com/feed/rss/turkiye/news", "Türkiye", "türkiye gündem"),
        n("CNN Türk · Dünya", "https://www.cnnturk.com/feed/rss/dunya/news", "Dünya", "dünya"),
        n("CNN Türk · Ekonomi", "https://www.cnnturk.com/feed/rss/ekonomi/news", "Ekonomi", "ekonomi"),
        n("CNN Türk · Bilim-Teknoloji", "https://www.cnnturk.com/feed/rss/bilim-teknoloji/news", "Teknoloji", "bilim teknoloji"),
        n("CNN Türk · Kültür-Sanat", "https://www.cnnturk.com/feed/rss/kultur-sanat/news", "Kültür-Sanat", "kültür sanat"),
        n("CNN Türk · Sağlık", "https://www.cnnturk.com/feed/rss/saglik/news", "Bilim", "sağlık"),
        n("CNN Türk · Seyahat", "https://www.cnnturk.com/feed/rss/seyahat/news", "Kültür-Sanat", "seyahat gezi turizm"),
        n("BBC Türkçe", "https://feeds.bbci.co.uk/turkce/rss.xml", "Türkiye", "gündem dünya bbc"),
        n("DW Türkçe", "https://rss.dw.com/xml/rss-tur-all", "Dünya", "dünya avrupa almanya"),
        n("Euronews Türkçe", "https://tr.euronews.com/rss", "Dünya", "dünya avrupa"),
        n("Habertürk", "https://www.haberturk.com/rss", "Türkiye", "gündem"),
        n("Sözcü · Gündem", "https://www.sozcu.com.tr/feeds-rss-category-gundem", "Türkiye", "gündem"),
        n("Sözcü · Ekonomi", "https://www.sozcu.com.tr/feeds-rss-category-ekonomi", "Ekonomi", "ekonomi"),
        n("Sözcü · Finans", "https://www.sozcu.com.tr/feeds-rss-category-finans", "Yatırım", "finans yatırım borsa"),
        n("Sözcü · Borsa", "https://www.sozcu.com.tr/feeds-rss-category-borsa", "Yatırım", "borsa hisse yatırım"),
        n("Cumhuriyet · Son dakika", "https://www.cumhuriyet.com.tr/rss/son_dakika.xml", "Türkiye", "gündem son dakika"),
        n("Ensonhaber · Gündem", "https://www.ensonhaber.com/rss/gundem.xml", "Türkiye", "gündem"),
        n("Ensonhaber · Kültür-Sanat", "https://www.ensonhaber.com/rss/kultur-sanat.xml", "Kültür-Sanat", "kültür sanat"),
        n("Ensonhaber · Teknoloji", "https://www.ensonhaber.com/rss/teknoloji.xml", "Teknoloji", "teknoloji"),
        n("Sabah · Kültür-Sanat", "https://www.sabah.com.tr/rss/kultur-sanat.xml", "Kültür-Sanat", "kültür sanat"),
        n("Sabah · Sağlık", "https://www.sabah.com.tr/rss/saglik.xml", "Bilim", "sağlık"),
        n("Medyascope", "https://medyascope.tv/feed/", "Türkiye", "gündem analiz siyaset"),
        n("Serbestiyet", "https://serbestiyet.com/feed/", "Türkiye", "gündem analiz yorum"),
        // Ekonomi / yatırım
        n("Bloomberg HT", "https://www.bloomberght.com/rss", "Yatırım", "yatırım borsa ekonomi piyasa"),
        n("Ekonomim", "https://www.ekonomim.com/rss", "Yatırım", "ekonomi yatırım"),
        n("Dünya Gazetesi", "https://www.dunya.com/rss?dunya", "Ekonomi", "ekonomi iş dünyası"),
        n("Capital · Ekonomi", "https://www.capital.com.tr/rss/ekonomi", "Ekonomi", "ekonomi iş dünyası"),
        n("Capital · Finans", "https://www.capital.com.tr/rss/finans", "Yatırım", "finans yatırım"),
        n("Uzmanpara", "https://uzmanpara.milliyet.com.tr/haber_rss/", "Yatırım", "yatırım borsa altın döviz"),
        // Teknoloji / yapay zekâ
        n("Webtekno", "https://www.webtekno.com/rss.xml", "Teknoloji", "teknoloji yapay zeka telefon"),
        n("ShiftDelete.Net", "https://shiftdelete.net/feed", "Teknoloji", "teknoloji yapay zeka"),
        n("DonanımHaber", "https://www.donanimhaber.com/rss/tum/", "Teknoloji", "teknoloji donanım"),
        n("Webrazzi", "https://webrazzi.com/feed/", "Teknoloji", "girişim teknoloji yapay zeka internet"),
        n("Technopat", "https://www.technopat.net/feed/", "Teknoloji", "teknoloji donanım"),
        n("LOG", "https://www.log.com.tr/feed/", "Teknoloji", "teknoloji bilim oyun"),
        n("Chip Online", "https://www.chip.com.tr/rss", "Teknoloji", "teknoloji"),
        // Bilim
        n("Evrim Ağacı", "https://evrimagaci.org/rss.xml", "Bilim", "bilim evrim biyoloji nörobilim psikoloji"),
        n("Anadolu Ajansı · Bilim-Teknoloji", "https://www.aa.com.tr/tr/rss/default?cat=bilim-teknoloji", "Bilim", "bilim teknoloji"),
        n("Arkeofili", "https://arkeofili.com/feed/", "Bilim", "arkeoloji tarih antik kazı"),
        n("Herkese Bilim Teknoloji", "https://www.herkesebilimteknoloji.com/feed", "Bilim", "bilim teknoloji"),
        // Savunma / havacılık
        n("SavunmaSanayiST", "https://www.savunmasanayist.com/feed/", "Savunma Sanayii", "savunma sanayii askeri"),
        n("DefenceTurk", "https://www.defenceturk.net/feed", "Savunma Sanayii", "savunma askeri"),
        n("Airporthaber", "https://www.airporthaber.com/rss/", "Havacılık", "havacılık havayolu uçak havalimanı"),
        n("Havayolu 101", "https://www.havayolu101.com/feed/", "Havacılık", "havacılık havayolu uçak"),
        // Yerel
        n("Sakarya Gazetesi (Eskişehir)", "https://www.sakaryagazetesi.com.tr/rss", "Eskişehir", "eskişehir yerel"),
        n("Esgazete", "https://www.esgazete.com/rss", "Eskişehir", "eskişehir yerel"),
        n("Esgazete · Bilecik", "https://www.esgazete.com/rss/bilecik", "Bilecik", "bilecik yerel"),
        n("Bilecik Yarın Gazetesi", "https://yarin11.com/rss/bilecik", "Bilecik", "bilecik yerel"),
        n("Bilecik Yarın · Bozüyük", "https://yarin11.com/rss/bozuyuk", "Bilecik", "bilecik bozüyük yerel"),
        n("Bilecik Olay", "https://bilecikolay.com/rss", "Bilecik", "bilecik yerel"),
        n("Bilecik Haber", "https://bilecikhaber.com.tr/service/rss.php", "Bilecik", "bilecik yerel"),
        // Kültür
        n("Kültür Emek-Sen · Canlı gündem", "https://kulturemeksen.org.tr/api/feed/akis", "Kültür-Sanat", "kültür sanat tiyatro müze sinema yayıncılık"),
        n("Kültür Emek-Sen · Tiyatro", "https://kulturemeksen.org.tr/api/feed/akis?sektor=tiyatro", "Kültür-Sanat", "tiyatro sahne"),
        n("Kültür Emek-Sen · Müzik", "https://kulturemeksen.org.tr/api/feed/akis?sektor=muzik", "Kültür-Sanat", "müzik konser"),
        n("Kültür Emek-Sen · Sinema", "https://kulturemeksen.org.tr/api/feed/akis?sektor=sinema", "Kültür-Sanat", "sinema film"),
        n("Kültür Emek-Sen · Yayıncılık", "https://kulturemeksen.org.tr/api/feed/akis?sektor=yayincilik", "Kültür-Sanat", "kitap yayıncılık edebiyat okuma"),
        n("Kültür Emek-Sen · Müzeler", "https://kulturemeksen.org.tr/api/feed/akis?sektor=muze", "Kültür-Sanat", "müze sergi tarih"),
        // Doğrulama
        n("AA Teyit Hattı", "https://aa.com.tr/tr/teyithatti/rss/news?cat=0", "Türkiye", "teyit doğrulama yanlış bilgi"),
        // Makale akışları (sınırlı alıntı)
        a("Evrim Ağacı · Makaleler", "https://evrimagaci.org/rss.xml", "Bilim", "bilim evrim nörobilim psikoloji hafıza beyin felsefe"),
        a("Arkeofili · Makaleler", "https://arkeofili.com/feed/", "Tarih", "tarih arkeoloji antik"),
        a("Herkese Bilim Teknoloji · Makaleler", "https://www.herkesebilimteknoloji.com/feed", "Bilim", "bilim sağlık uzay"),
        // Köşe yazarları
        Entry("Murat Yetkin · Yetkin Report", "https://yetkinreport.com/feed/", Kind.KOSE, "Köşe yazısı", "köşe siyaset analiz yorum", author = "Murat Yetkin"),
        Entry("Ahmet Hakan · Hürriyet", "https://www.hurriyet.com.tr/yazarlar/ahmet-hakan/", Kind.KOSE, "Köşe yazısı", "köşe yorum", SrcType.HTML, "/yazarlar/ahmet-hakan/[a-z0-9-]+-\\d+", "Ahmet Hakan"),
        Entry("Abdulkadir Selvi · Hürriyet", "https://www.hurriyet.com.tr/yazarlar/abdulkadir-selvi/", Kind.KOSE, "Köşe yazısı", "köşe siyaset", SrcType.HTML, "/yazarlar/abdulkadir-selvi/[a-z0-9-]+-\\d+", "Abdulkadir Selvi"),
        Entry("Ertuğrul Özkök · Hürriyet", "https://www.hurriyet.com.tr/yazarlar/ertugrul-ozkok/", Kind.KOSE, "Köşe yazısı", "köşe yorum", SrcType.HTML, "/yazarlar/ertugrul-ozkok/[a-z0-9-]+-\\d+", "Ertuğrul Özkök"),
        Entry("Taha Akyol · Karar", "https://www.karar.com/yazarlar/taha-akyol", Kind.KOSE, "Köşe yazısı", "köşe siyaset tarih", SrcType.HTML, "karar\\.com/yazarlar/taha-akyol/.+", "Taha Akyol"),
        Entry("Fatih Altaylı", "https://www.fatihaltayli.com.tr/", Kind.KOSE, "Köşe yazısı", "köşe yorum", SrcType.HTML, "fatihaltayli\\.com\\.tr/.+/.+-\\d+|fatihaltayli\\.com\\.tr/yazi", "Fatih Altaylı"),
        // Etkinlik
        Entry("Eskişehir Fuar Kongre Merkezi", "https://www.efkm.com.tr/etkinlikler", Kind.ETKINLIK, "Eskişehir", "eskişehir etkinlik konser tiyatro", SrcType.HTML, "efkm\\.com\\.tr/etkinlikler/[a-z0-9-]+"),
    )

    /** Türkçe büyük/küçük harf ve ek farklarına dayanıklı konu araması. */
    fun search(query: String): List<Entry> {
        val q = Text.words(query).map { it.take(5) }
        if (q.isEmpty()) return emptyList()
        return CATALOG.map { e ->
            val hay = Text.words(e.name + " " + e.tags + " " + e.category)
            val score = q.sumOf { w -> hay.count { it.startsWith(w) } }
            e to score
        }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.url + it.kind }
    }

    // ---------------- canlı test ----------------
    fun probe(e: Entry): Probe {
        val src = Source("probe", e.name, e.kind, e.category, e.type, e.url, e.author, e.pattern, fullText = e.kind != Kind.MAKALE)
        return probe(src)
    }

    fun probe(src: Source): Probe {
        val f = Fetcher(maxPagesPerSource = 1)
        val r = f.fetch(src, wantBodies = src.type == SrcType.HTML && src.kind != Kind.GUNDEM)
        val rep = r.report
        if (!rep.ok) return Probe(false, rep.httpStatus, robotsBlocked = rep.robotsBlocked, error = rep.error)
        val dates = r.items.mapNotNull { it.published }.sortedDescending()
        val week = dates.filter { it > System.currentTimeMillis() - 7L * 86400_000 }
        val perDay = if (week.size >= 2) week.size / maxOf(1.0, (week.first() - week.last()) / 86400_000.0).coerceAtMost(7.0) else week.size.toDouble()
        return Probe(true, rep.httpStatus, r.items.size, dates.firstOrNull(), perDay, r.items.count { it.paragraphs.isNotEmpty() || it.summary.length > 80 },
            r.items.take(3).map { it.title })
    }

    fun probeAll(entries: List<Entry>, threads: Int = 6, onEach: (Int) -> Unit = {}): List<Candidate> {
        val pool = Executors.newFixedThreadPool(threads)
        var n = 0
        val fs = entries.map { e -> pool.submit(Callable { Candidate(e, runCatching { probe(e) }.getOrElse { Probe(false, error = it.message) }).also { synchronized(this) { n++; onEach(n) } } }) }
        val out = fs.map { runCatching { it.get(90, TimeUnit.SECONDS) }.getOrNull() }.mapIndexed { i, c -> c ?: Candidate(entries[i], Probe(false, error = "zaman aşımı")) }
        pool.shutdownNow()
        return out
    }

    // ---------------- siteden keşif ----------------
    private val COMMON = listOf("/rss", "/feed", "/rss.xml", "/feed.xml", "/atom.xml", "/index.xml", "/feed/", "/rss/", "/feeds/posts/default", "/service/rss.php", "/rss/anasayfa", "/rss/gundem")

    /** Bir site adresinden aday kaynakları çıkarır. */
    fun fromSite(input: String, kind: Kind = Kind.HABER, category: String = "Türkiye"): List<Candidate> {
        var url = input.trim()
        if (!url.startsWith("http")) url = "https://$url"
        val out = ArrayList<Candidate>()
        val name0 = Text.host(url)
        if (!Robots.allowed(url)) return listOf(Candidate(Entry(name0, url, kind, category, ""), Probe(false, robotsBlocked = true), "Site robots.txt ile otomatik erişime izin vermiyor."))
        val r = Http.get(url, "text/html, application/xml;q=0.9")
        if (!r.ok) return listOf(Candidate(Entry(name0, url, kind, category, ""), Probe(false, r.status, error = r.error), "Sayfa açılamadı."))
        // adresin kendisi akışsa
        if (Feed.looksLikeFeed(r.body!!, r.contentType)) {
            val e = Entry(name0, r.url, kind, category, "")
            return listOf(Candidate(e, probe(e), "Verilen adres zaten bir RSS/Atom akışı."))
        }
        val doc = Html.parse(r.body, r.url)
        val siteName = Text.clean(Html.meta(doc, "og:site_name").ifEmpty { doc.title().substringBefore(" - ").substringBefore(" | ") }).ifBlank { name0 }.take(60)
        val feeds = LinkedHashMap<String, String>()
        doc.select("link[rel=alternate][type*=rss], link[rel=alternate][type*=atom]").forEach { l -> val h = l.absUrl("href"); if (h.startsWith("http")) feeds.putIfAbsent(h, Text.clean(l.attr("title"))) }
        doc.select("a[href]").forEach { a -> val h = a.absUrl("href"); if (Regex("(rss|feed|atom)", RegexOption.IGNORE_CASE).containsMatchIn(h) && Text.host(h) == Text.host(r.url) && feeds.size < 15) feeds.putIfAbsent(h, Text.clean(a.text()).take(40)) }
        if (feeds.isEmpty()) {
            val origin = URI(r.url).let { "${it.scheme}://${it.host}" }
            for (p in COMMON) { val u = origin + p; val t = Http.get(u, "application/rss+xml, application/xml"); if (t.ok && Feed.looksLikeFeed(t.body!!, t.contentType)) { feeds[t.url] = ""; break } }
        }
        val feedEntries = feeds.entries.take(12).map { (u, t) -> Entry(if (t.isNotBlank() && !t.equals("rss", true)) "$siteName · $t" else siteName, u, kind, category, "") }
        out += probeAll(feedEntries)
        // HTML tarama önerisi
        val pattern = suggestPattern(doc)
        if (pattern != null) {
            val e = Entry("$siteName (sayfa tarama)", r.url, kind, category, "", SrcType.HTML, pattern.first)
            out += Candidate(e, Probe(true, r.status, pattern.second.size, samples = pattern.second.take(3)), "RSS yerine sayfa taranır; ${pattern.second.size} yazı bağlantısı bulundu.")
        } else if (out.isEmpty()) out += Candidate(Entry(siteName, r.url, kind, category, ""), Probe(false, r.status, error = "RSS ya da yazı bağlantısı bulunamadı"))
        return out.filter { it.probe?.ok == true }.sortedByDescending { it.probe?.fresh == true } + out.filter { it.probe?.ok != true }
    }

    /** Sayfadaki yazı bağlantılarından en kalabalık adres kalıbını bulup düzenli ifade önerir. */
    fun suggestPattern(doc: Document): Pair<String, List<String>>? {
        val host = Text.host(doc.location())
        val groups = HashMap<String, MutableList<Pair<String, String>>>()
        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").substringBefore('#').substringBefore('?')
            if (!href.startsWith("http") || Text.host(href) != host) continue
            val text = Text.clean(a.text()); if (text.length < 25) continue
            val path = runCatching { URI(href).path }.getOrNull() ?: continue
            val segs = path.trim('/').split('/').filter { it.isNotEmpty() }
            if (segs.isEmpty()) continue
            val tpl = segs.mapIndexed { i, s ->
                when {
                    s.matches(Regex("\\d+")) -> "\\d+"
                    i == segs.lastIndex && s.contains('-') -> if (Regex("-\\d+$").containsMatchIn(s)) "[a-z0-9-]+-\\d+" else if (Regex("-[a-z]?\\d+$").containsMatchIn(s)) "[a-z0-9-]+" else "[a-z0-9-]+"
                    s.length > 30 -> "[a-z0-9-]+"
                    else -> esc(s)
                }
            }.joinToString("/")
            groups.getOrPut(tpl) { ArrayList() } += href to text
        }
        val best = groups.entries.filter { it.value.distinctBy { p -> p.first }.size >= 4 && it.key.contains("[a-z0-9-]") }.maxByOrNull { it.value.size } ?: return null
        val rx = esc(host) + "/" + best.key
        return rx to best.value.distinctBy { it.first }.map { it.second }
    }

    /** Konunun Vikipedi maddesi (varsa) tam metin makale kaynağı olarak önerilir. */
    fun wikiCandidate(query: String): Candidate? {
        val t = Text.clean(query).replaceFirstChar { it.titlecase(Text.TR) }
        if (t.length < 2) return null
        val src = Source("probe-wiki", "Vikipedi · $t", Kind.MAKALE, t, SrcType.WIKI, "https://tr.wikipedia.org/wiki/", fullText = true, license = "CC BY-SA 4.0", extra = t)
        val r = Fetcher().fetch(src, wikiTitles = listOf(t))
        val it = r.items.firstOrNull() ?: return null
        return Candidate(Entry("Vikipedi · ${it.title}", "https://tr.wikipedia.org/wiki/", Kind.MAKALE, t, "vikipedi", SrcType.WIKI, "", ""),
            Probe(true, 200, 1, null, 0.0, 1, listOf(it.title)), "Tam metin, CC BY-SA. Madde: ${it.title}")
    }

    /** Konunun Vikipedi maddesindeki dış bağlantılardan konuyla ilgili siteleri çıkarır (taramak için). */
    fun topicSites(query: String, max: Int = 8): List<String> {
        val t = Text.clean(query).replaceFirstChar { it.titlecase(Text.TR) }.replace(' ', '_')
        val url = "https://tr.wikipedia.org/wiki/" + java.net.URLEncoder.encode(t, "UTF-8").replace("+", "_")
        if (!Robots.allowed(url)) return emptyList()
        val r = Http.get(url, "text/html"); if (!r.ok) return emptyList()
        val doc = Html.parse(r.body!!, r.url)
        val skip = listOf("wikipedia", "wikimedia", "wikidata", "archive.org", "doi.org", "jstor", "google.", "worldcat", "isbn", "youtube", "facebook", "twitter", "x.com", "instagram", "openstreetmap", "geohack", "wmflabs")
        return doc.select("#mw-content-text a.external[href]").map { it.absUrl("href") }
            .filter { h -> h.startsWith("http") && skip.none { h.contains(it) } }
            .map { h -> runCatching { URI(h).let { "${it.scheme}://${it.host}" } }.getOrDefault(h) }.distinct().take(max)
    }

    private fun esc(s: String) = s.replace(Regex("[.\\\\+*?\\[\\]^$(){}|]")) { "\\" + it.value }

    fun toSource(e: Entry): Source {
        val id = (e.kind.name.lowercase() + "-" + Text.urlKey(e.url).replace(Regex("[^a-z0-9]+"), "-")).take(60).trimEnd('-')
        val wiki = e.type == SrcType.WIKI
        return Source(if (wiki) "wiki-" + Text.titleKey(e.category).replace(' ', '-').take(40) else id, e.name, e.kind, e.category, e.type, e.url, e.author, e.pattern,
            fullText = wiki || e.kind != Kind.MAKALE, license = if (wiki) "CC BY-SA 4.0" else "", extra = if (wiki) e.category else "")
    }
}
