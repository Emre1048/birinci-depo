package tr.emre.gazetem.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

data class Settings(
    val targetNews: Int = 60,
    val minNews: Int = 50,
    val newsWords: Int = 150,
    val articleTarget: Int = 20,
    val eveningNewsMax: Int = 40,
    val morningHour: Int = 6,
    val themeOverride: Pair<String, List<String>>? = null,
)

/** Daha önce basılmış içerik bilgisi (SQLite'tan gelir). */
interface History {
    fun seen(urlKey: String, titleKey: String): Boolean
    /** Son günlerde basılmış başlıklar (benzerlik denetimi için). */
    fun recentTitles(): List<String>
}

/** Haftalık konu metninin önbelleği (hafta boyunca aynı plan). */
interface CourseStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

object EmptyHistory : History {
    override fun seen(urlKey: String, titleKey: String) = false
    override fun recentTitles() = emptyList<String>()
}

class Pipeline(
    private val settings: Settings = Settings(),
    private val history: History = EmptyHistory,
    private val log: (String) -> Unit = {},
    private val progress: (String) -> Unit = {},
    private val courses: CourseStore? = null,
) {
    val fetcher = Fetcher(newsWords = settings.newsWords, log = log)

    companion object {
        /** Gece yarısından sonra (06.00'ya kadar) üretilen akşam eki bir önceki güne aittir. */
        fun editionDate(type: EditionType, now: ZonedDateTime, morningHour: Int = 6): LocalDate =
            if (type == EditionType.AKSAM && now.hour < morningHour) now.toLocalDate().minusDays(1) else now.toLocalDate()
    }

    fun build(type: EditionType, sources: List<Source>, nowMs: Long = System.currentTimeMillis(), prefetched: List<Fetcher.Result>? = null): Edition {
        val now = Instant.ofEpochMilli(nowMs).atZone(Text.ZONE)
        val date = editionDate(type, now, settings.morningHour)
        val enabled = sources.filter { it.enabled }
        val gaps = ArrayList<String>()
        val reports = ArrayList<FetchReport>()

        val morningStart = date.atTime(LocalTime.of(settings.morningHour, 0)).atZone(Text.ZONE).toInstant().toEpochMilli()
        val endOfDay = date.plusDays(1).atStartOfDay(Text.ZONE).toInstant().toEpochMilli()
        val (from, to) = when (type) {
            EditionType.SABAH -> nowMs - 30L * 3600_000 to nowMs + 3600_000
            EditionType.AKSAM -> morningStart - 3600_000 to minOf(nowMs + 3600_000, endOfDay)
        }

        // 1) Akışları çek
        val wanted = enabled.filter { s ->
            s.type != SrcType.WIKI && when (s.kind) {
                Kind.HABER, Kind.KOSE, Kind.MAKALE -> true
                Kind.GUNDEM, Kind.ETKINLIK -> type == EditionType.SABAH
            }
        }
        progress("Kaynaklar çekiliyor (${wanted.size})")
        var done = 0
        val results = prefetched?.filter { r -> wanted.any { it.id == r.report.sourceId } }
            ?: fetcher.fetchAll(wanted) { done++; progress("Kaynaklar çekiliyor: $done/${wanted.size}") }
        results.forEach { reports += it.report }
        val all = results.flatMap { it.items }

        // 2) Haberler
        progress("Haberler seçiliyor")
        val recent = history.recentTitles()
        fun fresh(i: Item) = !history.seen(i.urlKey, i.titleKey) && recent.none { Text.similarity(it, i.title) >= 0.75 }
        val newsPool = all.filter { it.kind == Kind.HABER && it.title.length > 8 && fresh(it) }
        fun inWindow(i: Item, f: Long, t: Long) = i.published == null || i.published in f..t
        var candidates = newsPool.filter { inWindow(it, from, to) }
        val news: List<Item>
        if (type == EditionType.SABAH) {
            var picked = selectNews(candidates, settings.targetNews)
            if (picked.size < settings.minNews) {
                candidates = newsPool.filter { inWindow(it, nowMs - 48L * 3600_000, to) }
                picked = selectNews(candidates, settings.targetNews)
            }
            news = picked
            if (news.size < settings.minNews) gaps += "Haber sayısı hedefin altında kaldı: ${news.size} (en az ${settings.minNews} isteniyordu). Kaynak raporuna bakın."
        } else {
            news = selectNews(candidates.filter { it.published != null }, settings.eveningNewsMax)
            if (news.isEmpty()) gaps += "Sabah baskısından bu yana kaynaklarda yeni haber bulunamadı."
        }
        DefaultSources.NEWS_CATEGORIES.forEach { c -> if (type == EditionType.SABAH && news.none { it.category == c }) gaps += "“$c” kategorisinde haber yok." }

        // 3) Köşe yazıları
        val colSources = enabled.filter { it.kind == Kind.KOSE }
        val columns = ArrayList<Item>()
        for (s in colSources) {
            val its = all.filter { it.sourceId == s.id && it.paragraphs.isNotEmpty() && fresh(it) && (it.published == null || it.published > nowMs - 4L * 86400_000) }
            val best = its.sortedByDescending { it.published ?: 0L }.firstOrNull()
            if (best != null) columns += best
            else if (type == EditionType.SABAH) {
                val rep = reports.firstOrNull { it.sourceId == s.id }
                val why = when { rep == null -> "kaynak çekilmedi"; !rep.ok -> rep.error ?: "erişilemedi"; else -> "yeni ve tam metni erişilebilir yazı yok" }
                gaps += "Köşe yazısı yok — ${s.author.ifBlank { s.name }}: $why."
            }
        }

        // 4) Makaleler
        progress("Makaleler hazırlanıyor")
        val articles = ArrayList<Item>()
        val feedArticles = all.filter { it.kind == Kind.MAKALE && it.paragraphs.isNotEmpty() && fresh(it) && (it.published == null || it.published > nowMs - 10L * 86400_000) }
            .groupBy { it.sourceId }.flatMap { (_, v) -> v.sortedByDescending { it.published ?: 0 }.take(if (type == EditionType.SABAH) 3 else 2) }
        fun newArticle(i: Item) = fresh(i) && articles.none {
            it.urlKey == i.urlKey || it.titleKey == i.titleKey || it.paragraphs == i.paragraphs
        }
        for (item in feedArticles) if (newArticle(item)) articles += item
        val wikiSrc = enabled.firstOrNull { it.id == DefaultSources.WIKI_ARTICLES.id && it.type == SrcType.WIKI && it.kind == Kind.MAKALE }
        val wikiTarget = if (type == EditionType.SABAH) maxOf(settings.articleTarget - articles.size, 14) else 3
        if (wikiSrc != null) {
            val got = wikiArticles(wikiSrc, date, wikiTarget, ::newArticle)
            articles += got.first; reports += got.second
        }
        // kullanıcının eklediği Vikipedi kaynakları: her gün listeden bir madde
        for (ws in enabled.filter { it.type == SrcType.WIKI && it.id != DefaultSources.WIKI_ARTICLES.id && it.extra.isNotBlank() }) {
            val titles = ws.extra.split('|').map { it.trim() }.filter { it.isNotEmpty() }
            val pick = titles.indices.map { (date.toEpochDay().toInt() + it) % titles.size }.map { titles[it] }
                .firstOrNull { !history.seen(Text.urlKey(ws.url + it.replace(' ', '_')), Text.titleKey(it)) } ?: continue
            val r = fetcher.fetch(ws, wikiTitles = listOf(pick))
            reports += r.report
            r.items.firstOrNull()?.let { if (newArticle(it)) articles += it.copy(category = ws.category) }
        }
        if (type == EditionType.SABAH && articles.size < settings.articleTarget) gaps += "Makale sayısı hedefin altında: ${articles.size}/${settings.articleTarget}."

        // 5) Ekler (yalnız sabah)
        val gundem = all.filter { it.kind == Kind.GUNDEM }.take(25)
        if (type == EditionType.SABAH) {
            gaps += "X gündemi: X'in gündem verisine ücretsiz ve izinli bir yoldan erişilemiyor; bu bölüm boş bırakıldı."
            if (gundem.isEmpty() && enabled.any { it.kind == Kind.GUNDEM }) gaps += "Ekşi Sözlük gündemi alınamadı (${reports.filter { r -> enabled.any { it.id == r.sourceId && it.kind == Kind.GUNDEM } }.joinToString { it.error ?: "hata" }})."
        }
        val events = all.filter { it.kind == Kind.ETKINLIK && fresh(it) }.distinctBy { it.titleKey }.take(10)

        var theme: ThemeOfWeek? = null
        var place: Place? = null
        var coach: Coach? = null
        var exercises = emptyList<Exercise>()
        if (type == EditionType.SABAH) {
            progress("Ek bölümler hazırlanıyor")
            val td = Extras.themeFor(date, settings.themeOverride)
            theme = weeklyTheme(td, date, gaps, reports)
            place = Extras.placeFor(date)
            coach = Extras.coachFor(date)
            exercises = Extras.exercises(date)
        }

        return Edition(type, date.toString(), nowMs, news, columns, articles, gundem, events, place, place?.let { Extras.mapUrl(it) } ?: "",
            coach, theme, exercises, gaps, reports)
    }

    fun courseKey(td: Extras.ThemeDef, date: LocalDate) = "course:" + Extras.weekStart(date) + "|" + td.name + "|" + td.titles.joinToString("|")

    /** Haftanın konusu: 7 güne bölünmüş uzun okuma; olmazsa günün tek maddesi. */
    fun weeklyTheme(td: Extras.ThemeDef, date: LocalDate, gaps: MutableList<String>, reports: MutableList<FetchReport>): ThemeOfWeek {
        val key = courseKey(td, date)
        val t0 = System.currentTimeMillis()
        progress("Haftanın konusu: ${td.name}")
        val course = courses?.get(key)?.let { Weekly.deserialize(it) }
            ?: runCatching { Weekly.build(td.name, td.titles) }.getOrNull()?.also { c -> courses?.put(key, Weekly.serialize(c)) }
        if (course != null && course.parts.isNotEmpty()) {
            val day = date.dayOfWeek.value
            val part = course.parts.getOrElse(day - 1) { course.parts.last() }
            reports += FetchReport("wiki-tema", "Vikipedi · Haftanın konusu", "https://tr.wikipedia.org/wiki/", true, 200, course.parts.size, course.parts.size, ms = System.currentTimeMillis() - t0)
            val item = Item("wiki-tema", "Vikipedi", Kind.MAKALE, td.name, "Gün $day/7 · ${part.title}", part.sources.firstOrNull()?.second ?: "https://tr.wikipedia.org/wiki/",
                author = "Vikipedi katkıcıları", paragraphs = part.paragraphs, license = "CC BY-SA 4.0", fullText = true)
            return ThemeOfWeek(td.name, Extras.weekStart(date).toString(), item, course.parts.flatMap { it.sources.map { s -> s.first } }.distinct(),
                day, course.parts.map { "${it.title} (${it.words} kelime)" }, part.sources)
        }
        // yedek: günün tek maddesi
        val title = Extras.themeTitleForDay(td, date)
        val r = fetcher.fetch(DefaultSources.WIKI_ARTICLES.copy(id = "wiki-tema", name = "Vikipedi · Haftanın konusu"), wikiTitles = listOf(title))
        reports += r.report
        if (r.items.isEmpty()) gaps += "Haftanın konusu için “$title” maddesi alınamadı."
        return ThemeOfWeek(td.name, Extras.weekStart(date).toString(), r.items.firstOrNull(), td.titles)
    }

    /** Kategori paylarıyla, benzer başlıkları eleyerek haber seç. */
    fun selectNews(cands: List<Item>, target: Int): List<Item> {
        val sorted = cands.sortedWith(compareByDescending<Item> { it.paragraphs.isNotEmpty() }.thenByDescending { it.published ?: 0L })
        val unique = ArrayList<Item>()
        for (c in sorted) if (unique.none { it.urlKey == c.urlKey || Text.similarity(it.title, c.title) >= 0.6 }) unique += c
        val byCat = unique.groupBy { it.category }.mapValues { (_, v) -> interleave(v).toMutableList() }
        val picked = ArrayList<Item>()
        val scale = target / 60.0
        for (c in DefaultSources.NEWS_CATEGORIES) {
            val q = maxOf(1, Math.round((DefaultSources.QUOTA[c] ?: 4) * scale).toInt())
            val l = byCat[c] ?: continue
            repeat(minOf(q, l.size)) { picked += l.removeAt(0) }
        }
        // eksik kalan kotaları diğer kategorilerden sırayla doldur
        var progressMade = true
        while (picked.size < target && progressMade) {
            progressMade = false
            for (c in DefaultSources.NEWS_CATEGORIES + byCat.keys.filter { it !in DefaultSources.NEWS_CATEGORIES }) {
                val l = byCat[c] ?: continue
                if (l.isNotEmpty() && picked.size < target) { picked += l.removeAt(0); progressMade = true }
            }
        }
        val order = DefaultSources.NEWS_CATEGORIES
        return picked.sortedWith(compareBy<Item> { order.indexOf(it.category).let { i -> if (i < 0) 99 else i } }.thenByDescending { it.published ?: 0L })
    }

    /** Aynı kaynaktan art arda haber gelmesin diye kaynakları sırayla karıştır. */
    private fun interleave(v: List<Item>): List<Item> {
        val groups = v.groupBy { it.sourceId }.values.map { it.toMutableList() }
        val out = ArrayList<Item>()
        while (groups.any { it.isNotEmpty() }) for (g in groups) if (g.isNotEmpty()) out += g.removeAt(0)
        return out
    }

    private val additionalTitles = mapOf(
        "Ekonomi" to listOf(
            "Döviz kuru", "Ödemeler dengesi", "Para politikası", "Gelir dağılımı",
            "Dış ticaret", "İşsizlik", "Verimlilik", "Maliye politikası",
            "Satın alma gücü paritesi", "Cari açık", "Deflasyon", "Stagflasyon",
            "Kamu borcu", "Gini katsayısı", "Reel faiz", "Serbest ticaret",
            "Durgunluk", "Vergi", "Tekel", "Ekonomik büyüme",
            "Fırsat maliyeti", "Devalüasyon", "Oligopol", "Bütçe açığı",
            "Tüketici fiyat endeksi", "Karşılaştırmalı üstünlükler", "Dışsallık", "Kayıt dışı ekonomi",
            "İktisadi kriz", "Altın standardı", "Refah devleti", "İthalat",
            "İhracat", "Para arzı", "Tüketici güven endeksi", "Asgari ücret",
            "Korumacılık", "Bretton Woods sistemi", "Büyük Buhran", "Petrol krizi",
            "Enflasyon hedeflemesi", "Monetarizm", "Keynesyen ekonomi", "Oyun teorisi",
            "Gümrük vergisi", "Mikroekonomi", "Makroekonomi", "Kıtlık",
            "Piyasa ekonomisi", "İş bölümü", "Sanayi Devrimi", "Ekonomik kalkınma",
            "Phillips eğrisi", "Ticaret dengesi",
        ),
        "Yapay zekâ" to listOf(
            "Doğal dil işleme", "Bilgisayarlı görü", "Pekiştirmeli öğrenme", "Uzman sistem",
            "Üretken yapay zekâ", "Robotik", "Makine çevirisi", "Genetik algoritma",
            "Konuşma tanıma", "Bilgi erişimi", "Otonom araba", "Bulanık mantık",
            "ChatGPT", "Karar ağacı", "Alan Turing", "Örüntü tanıma",
            "Veri madenciliği", "AlphaGo", "Yapay genel zekâ", "Optik karakter tanıma",
            "Destek vektör makinesi", "Yüz tanıma sistemi", "Sohbet robotu", "Yapay zekâ etiği",
            "Bayes ağı", "Denetimli öğrenme", "Deepfake", "Kümeleme analizi",
            "Deep Blue", "Bilgi grafiği", "Denetimsiz öğrenme", "Bilgisayar satrancı",
            "Yapay zekâ tarihi", "Duygu analizi", "Yapay zekâ felsefesi", "Öneri sistemi",
            "Dil modeli", "Yapay zekâ kışı", "Görüntü işleme", "Yapay yaşam",
            "A* arama algoritması", "Mantıksal programlama", "John McCarthy", "Veri bilimi",
            "Simüle tavlama", "Çin odası", "Teknolojik tekillik", "Yapay bilinç",
            "Bilgisayarlı dilbilim", "Sürü zekâsı", "Transformer (makine öğrenimi)", "Derin pekiştirmeli öğrenme",
            "Otomatik akıl yürütme", "Marvin Minsky",
        ),
        "Yatırım" to listOf(
            "Yatırım fonu", "Eurobond", "Borsa yatırım fonu", "Temettü",
            "Risk", "Borsa", "Bireysel emeklilik sistemi", "Altın",
            "Döviz", "Likidite", "Opsiyon", "Vadeli işlem sözleşmesi",
            "Kredi derecelendirme kuruluşu", "Finansal okuryazarlık", "Portföy yönetimi", "Volatilite",
            "Sermaye piyasası", "Halka arz", "Repo", "Menkul kıymet",
            "Borsa endeksi", "Arbitraj", "Gayrimenkul yatırım ortaklığı", "Finansal kriz",
        ),
        "Felsefe" to listOf(
            "Mantık", "Metafizik", "Ahlak felsefesi", "Determinizm",
            "Özgür irade", "Descartes", "İdealizm", "Deneycilik",
            "Rasyonalizm", "Kuşkuculuk", "Nihilizm", "Pragmatizm",
            "Aydınlanma Çağı", "Bilgi felsefesi", "Estetik", "Hümanizm",
            "Immanuel Kant", "Friedrich Nietzsche",
        ),
        "Stoacılık" to listOf(
            "Kinik felsefe", "Stoa", "Kleanthes", "Khrysippos",
            "Antik Yunan felsefesi", "Erdem", "Epikürcülük", "Helenistik felsefe",
            "Diogenes", "Mutluluk", "Bilgelik", "Ataraksi",
            "Roma felsefesi",
        ),
        "Psikoloji" to listOf(
            "Bilişsel uyumsuzluk", "Motivasyon", "Sosyal psikoloji", "Stres",
            "Empati", "Klasik koşullanma", "Edimsel koşullanma", "Kişilik",
            "Algı", "Plasebo etkisi", "Doğrulama yanlılığı", "Grup düşüncesi",
            "Öz saygı", "Bağlanma kuramı", "Beden dili", "Gelişim psikolojisi",
            "Karar verme", "Dikkat",
        ),
        "Nörobilim" to listOf(
            "Sinaps", "Nöron", "Serotonin", "Beyincik",
            "Amigdala", "Beyin sapı", "Beyin korteksi", "Merkezî sinir sistemi",
            "REM uykusu", "Melatonin", "Hipotalamus", "Nörotransmitter",
            "Ayna nöron", "Glia", "Aksiyon potansiyeli", "Elektroensefalografi",
            "Oksitosin", "Endorfin",
        ),
        "Hafıza ve öğrenme" to listOf(
            "Uzun süreli bellek", "Kısa süreli bellek", "Anlamsal bellek", "Biliş",
            "Anımsatıcı", "Üstbiliş", "Öğrenme kuramları", "Kavram haritası",
            "Zihin haritası", "Hermann Ebbinghaus", "Eğitim psikolojisi", "Okuma",
            "Eleştirel düşünme", "Problem çözme", "Unutma", "Bilişsel yük",
            "Bloom taksonomisi",
        ),
        "Tarih" to listOf(
            "Hunlar", "Uygur Kağanlığı", "Karahanlılar", "Gazneliler",
            "Büyük Selçuklu İmparatorluğu", "Anadolu Selçuklu Devleti", "Kurtuluş Savaşı", "İpek Yolu",
            "Orhun Yazıtları", "Tanzimat", "Türkiye Cumhuriyeti tarihi", "Rönesans",
            "Fransız Devrimi", "Soğuk Savaş", "Mezopotamya", "Sümerler",
            "Roma İmparatorluğu", "Moğol İmparatorluğu", "Malazgirt Meydan Muharebesi", "Eskişehir tarihi",
        ),
        "Kişisel gelişim" to listOf(
            "İletişim", "Liderlik", "Yaratıcılık", "Girişimcilik",
            "Özgüven", "Müzakere", "Duygudaşlık", "Planlama",
            "Erteleme", "Meditasyon", "Farkındalık", "Diksiyon",
            "Retorik", "İkna", "Kişilerarası iletişim", "Öz yeterlilik",
            "Pareto ilkesi",
        ),
        "Sağlık ve uzun yaşam" to listOf(
            "Mitokondri", "Yaşlanma", "Fiziksel aktivite", "Yürüyüş",
            "Kas", "Metabolizma", "Beslenme", "Bağışıklık sistemi",
            "D vitamini", "Protein", "Mikrobiyota", "Antioksidan",
            "Otofaji", "Aerobik egzersiz", "Kalp", "Solunum sistemi",
            "Kardiyovasküler sistem", "Hücre", "Genetik", "Biyolojik saat",
        ),
        "Havacılık" to listOf(
            "Aerodinamik", "Türbülans", "Havacılık tarihi", "Aviyonik",
            "Radar", "Kanat profili", "Helikopter", "İnsansız hava aracı",
            "Turbofan", "Turboprop", "Uçuş simülatörü", "Hava trafik kontrolü",
            "Altimetre", "Kara kutu", "Sabiha Gökçen", "Nuri Demirağ",
            "Concorde", "Planör", "Ses duvarı", "Otopilot",
            "Havaalanı", "Boeing 747", "Airbus A380", "Hava taşımacılığı",
        ),
    )

    private fun wikiArticles(src: Source, date: LocalDate, target: Int, accept: (Item) -> Boolean): Pair<List<Item>, FetchReport> {
        val topics = DefaultSources.WIKI_POOL.entries.toList()
        val start = (date.toEpochDay() % topics.size).toInt()
        val rotated = topics.drop(start) + topics.take(start)
        // her konudan sırayla, daha önce basılmamış başlıklar
        val queues = rotated.map { (topic, original) ->
            val titles = (original + additionalTitles[topic].orEmpty())
                .distinctBy { Text.titleKey(it) }
                .shuffled(kotlin.random.Random(topic.hashCode()))
            val off = (date.toEpochDay() % titles.size).toInt()
            topic to (titles.drop(off) + titles.take(off)).filter { t ->
                val path = java.net.URLEncoder.encode(t.replace(' ', '_'), "UTF-8").replace("%2F", "/")
                !history.seen(Text.urlKey(src.url.trimEnd('/') + "/" + path), Text.titleKey(t))
            }.toMutableList()
        }
        val items = ArrayList<Item>(); val errors = ArrayList<String>(); val t0 = System.currentTimeMillis()
        var attempts = 0
        while (items.size < target && queues.any { it.second.isNotEmpty() } && attempts < target + 12) {
            for ((topic, q) in queues) {
                if (items.size >= target || q.isEmpty()) continue
                val title = q.removeAt(0); attempts++
                progress("Vikipedi: $title")
                val r = fetcher.fetch(src, wikiTitles = listOf(title))
                if (r.items.isEmpty()) errors += "$title (${r.report.error ?: "boş"})"
                for (candidate in r.items) {
                    if (accept(candidate) && items.none {
                            it.urlKey == candidate.urlKey || it.titleKey == candidate.titleKey ||
                                it.paragraphs == candidate.paragraphs
                        }) {
                        items += candidate.copy(category = topic)
                    }
                }
            }
        }
        val rep = FetchReport(src.id, src.name, src.url, items.isNotEmpty(), 200, items.size, items.size,
            error = errors.takeIf { it.isNotEmpty() }?.joinToString("; ")?.take(500), ms = System.currentTimeMillis() - t0)
        return items to rep
    }
}
