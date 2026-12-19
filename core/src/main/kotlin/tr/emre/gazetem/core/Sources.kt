package tr.emre.gazetem.core

/**
 * Varsayılan kaynaklar. Hepsi uygulamada düzenlenebilir/silinebilir.
 * Çalışmayanlar kaynak raporunda görünür; uygulama hiçbir zaman içerik uydurmaz.
 */
object DefaultSources {
    /** Varsayılan liste değiştikçe artırılır; kurulu uygulama yeni kaynakları kendisi ekler. */
    const val VERSION = 2
    val RETIRED = setOf("t24", "paraanaliz", "ntv-sanat", "aa-kultur", "eskisehir-gn", "es-anadolu", "bilecik-gn", "psikolog-blog", "bilimfili", "fikriyat", "es-bel-etkinlik", "es-gn-etkinlik")
    val UPDATED = setOf("kose-atakli", "kose-mengu")

    val NEWS_CATEGORIES = listOf("Türkiye", "Dünya", "Ekonomi", "Yatırım", "Bilim", "Teknoloji", "Savunma Sanayii", "Havacılık", "Eskişehir", "Bilecik", "Kültür-Sanat")

    /** 60 haberlik hedef için kategori payları. */
    val QUOTA = mapOf("Türkiye" to 8, "Dünya" to 7, "Ekonomi" to 6, "Yatırım" to 5, "Bilim" to 5, "Teknoloji" to 6,
        "Savunma Sanayii" to 5, "Havacılık" to 5, "Eskişehir" to 6, "Bilecik" to 3, "Kültür-Sanat" to 4)

    private fun rss(id: String, name: String, cat: String, url: String) = Source(id, name, Kind.HABER, cat, SrcType.RSS, url)

    val NEWS = listOf(
        rss("aa-guncel", "Anadolu Ajansı · Güncel", "Türkiye", "https://www.aa.com.tr/tr/rss/default?cat=guncel"),
        rss("trt-gundem", "TRT Haber · Gündem", "Türkiye", "https://www.trthaber.com/gundem_articles.rss"),
        rss("ntv-turkiye", "NTV · Türkiye", "Türkiye", "https://www.ntv.com.tr/turkiye.rss"),
        rss("bbc-turkce", "BBC Türkçe", "Türkiye", "https://feeds.bbci.co.uk/turkce/rss.xml"),
        rss("aa-dunya", "Anadolu Ajansı · Dünya", "Dünya", "https://www.aa.com.tr/tr/rss/default?cat=dunya"),
        rss("ntv-dunya", "NTV · Dünya", "Dünya", "https://www.ntv.com.tr/dunya.rss"),
        rss("dw-turkce", "DW Türkçe", "Dünya", "https://rss.dw.com/xml/rss-tur-all"),
        rss("euronews-tr", "Euronews Türkçe", "Dünya", "https://tr.euronews.com/rss"),
        rss("aa-ekonomi", "Anadolu Ajansı · Ekonomi", "Ekonomi", "https://www.aa.com.tr/tr/rss/default?cat=ekonomi"),
        rss("ntv-ekonomi", "NTV · Ekonomi", "Ekonomi", "https://www.ntv.com.tr/ekonomi.rss"),
        rss("bloomberght", "Bloomberg HT", "Yatırım", "https://www.bloomberght.com/rss"),
        rss("ekonomim", "Ekonomim", "Yatırım", "https://www.ekonomim.com/rss"),
        rss("aa-bilim", "Anadolu Ajansı · Bilim-Teknoloji", "Bilim", "https://www.aa.com.tr/tr/rss/default?cat=bilim-teknoloji"),
        rss("evrimagaci-haber", "Evrim Ağacı", "Bilim", "https://evrimagaci.org/rss.xml"),
        rss("ntv-bilim", "NTV · Bilim-Teknoloji", "Bilim", "https://www.ntv.com.tr/teknoloji.rss"),
        rss("webtekno", "Webtekno", "Teknoloji", "https://www.webtekno.com/rss.xml"),
        rss("shiftdelete", "ShiftDelete.Net", "Teknoloji", "https://shiftdelete.net/feed"),
        rss("donanimhaber", "DonanımHaber", "Teknoloji", "https://www.donanimhaber.com/rss/tum/"),
        rss("savunmasanayist", "SavunmaSanayiST", "Savunma Sanayii", "https://www.savunmasanayist.com/feed/"),
        rss("defenceturk", "DefenceTurk", "Savunma Sanayii", "https://www.defenceturk.net/feed"),
        rss("airporthaber", "Airporthaber", "Havacılık", "https://www.airporthaber.com/rss/"),
        rss("havayolu101", "Havayolu 101", "Havacılık", "https://www.havayolu101.com/feed/"),
        rss("es-sakarya", "Sakarya Gazetesi (Eskişehir)", "Eskişehir", "https://www.sakaryagazetesi.com.tr/rss"),
        rss("esgazete", "Esgazete", "Eskişehir", "https://www.esgazete.com/rss"),
        rss("bilecik-yarin", "Bilecik Yarın Gazetesi", "Bilecik", "https://yarin11.com/rss/bilecik"),
        rss("bilecik-olay", "Bilecik Olay", "Bilecik", "https://bilecikolay.com/rss"),
        rss("bilecik-haber", "Bilecik Haber", "Bilecik", "https://bilecikhaber.com.tr/service/rss.php"),
        rss("esgazete-bilecik", "Esgazete · Bilecik", "Bilecik", "https://www.esgazete.com/rss/bilecik"),
        rss("trt-kultur", "TRT Haber · Kültür-Sanat", "Kültür-Sanat", "https://www.trthaber.com/kultur_sanat_articles.rss"),
        rss("cnnturk-kultur", "CNN Türk · Kültür-Sanat", "Kültür-Sanat", "https://www.cnnturk.com/feed/rss/kultur-sanat/news"),
        rss("sabah-kultur", "Sabah · Kültür-Sanat", "Kültür-Sanat", "https://www.sabah.com.tr/rss/kultur-sanat.xml"),
        rss("ntvpara", "NTV Para", "Yatırım", "https://www.ntv.com.tr/ntvpara.rss"),
        rss("sozcu-finans", "Sözcü · Finans", "Yatırım", "https://www.sozcu.com.tr/feeds-rss-category-finans"),
    )

    private fun col(id: String, author: String, site: String, type: SrcType, url: String, pattern: String = "") =
        Source(id, "$author · $site", Kind.KOSE, "Köşe yazısı", type, url, author = author, linkPattern = pattern, fullText = true)

    val COLUMNS = listOf(
        col("kose-altayli", "Fatih Altaylı", "fatihaltayli.com.tr", SrcType.HTML, "https://www.fatihaltayli.com.tr/", "fatihaltayli\\.com\\.tr/.+/.+-\\d+|fatihaltayli\\.com\\.tr/yazi"),
        col("kose-hakan", "Ahmet Hakan", "Hürriyet", SrcType.HTML, "https://www.hurriyet.com.tr/yazarlar/ahmet-hakan/", "/yazarlar/ahmet-hakan/[a-z0-9-]+-\\d+"),
        col("kose-atakli", "Can Ataklı", "Nefes", SrcType.HTML, "https://www.nefes.com.tr/yazarlar/can-atakli", "/yazarlar/can-atakli/[a-z0-9-]+-\\d+"),
        col("kose-mengu", "Nevşin Mengü", "Nefes", SrcType.HTML, "https://www.nefes.com.tr/yazarlar/nevsin-mengu", "/yazarlar/nevsin-mengu/[a-z0-9-]+-\\d+"),
        col("kose-yetkin", "Murat Yetkin", "Yetkin Report", SrcType.RSS, "https://yetkinreport.com/feed/"),
        col("kose-selvi", "Abdulkadir Selvi", "Hürriyet", SrcType.HTML, "https://www.hurriyet.com.tr/yazarlar/abdulkadir-selvi/", "/yazarlar/abdulkadir-selvi/[a-z0-9-]+-\\d+"),
        col("kose-akyol", "Taha Akyol", "Karar", SrcType.HTML, "https://www.karar.com/yazarlar/taha-akyol", "karar\\.com/yazarlar/taha-akyol/.+"),
    )

    val WIKI_POOL: Map<String, List<String>> = mapOf(
        "Felsefe" to listOf("Felsefe", "Sokrates", "Platon", "Aristoteles", "Varoluşçuluk", "Epistemoloji", "Etik", "Bilim felsefesi"),
        "Stoacılık" to listOf("Stoacılık", "Marcus Aurelius", "Seneca", "Epiktetos", "Zenon (Kıbrıslı)", "Düşünceler (Marcus Aurelius)"),
        "Psikoloji" to listOf("Bilişsel psikoloji", "Bilişsel çarpıtma", "Bilişsel davranışçı terapi", "Akış (psikoloji)", "Öğrenilmiş çaresizlik", "Duygusal zekâ", "Alışkanlık"),
        "Nörobilim" to listOf("Nörobilim", "Nöroplastisite", "Dopamin", "Prefrontal korteks", "Hipokampus", "Uyku"),
        "Hafıza ve öğrenme" to listOf("Bellek", "Unutma eğrisi", "Aralıklı tekrar", "Hafıza sarayı", "Çalışma belleği", "Öğrenme", "Ebbinghaus"),
        "Tarih" to listOf("Frigler", "Midas", "Hititler", "Selçuklu Hanedanı", "Osmanlı İmparatorluğu", "Göktürkler", "Kavimler Göçü", "Bizans İmparatorluğu"),
        "Kişisel gelişim" to listOf("Zaman yönetimi", "Pomodoro tekniği", "Getting Things Done", "Öz disiplin", "Hedef belirleme"),
        "Ekonomi" to listOf("Enflasyon", "Faiz", "Merkez bankası", "Davranışsal iktisat", "Arz ve talep", "Gayri safi yurt içi hasıla"),
        "Yatırım" to listOf("Bileşik faiz", "Endeks fonu", "Hisse senedi", "Tahvil", "Portföy çeşitlendirmesi", "Borsa İstanbul"),
        "Yapay zekâ" to listOf("Yapay zekâ", "Makine öğrenimi", "Derin öğrenme", "Yapay sinir ağı", "Büyük dil modeli", "Turing testi"),
        "Sağlık ve uzun yaşam" to listOf("Uzun ömürlülük", "Egzersiz", "Akdeniz diyeti", "Sirkadiyen ritim", "Mavi Bölgeler", "Telomer"),
        "Havacılık" to listOf("Havacılık", "Wright kardeşler", "Jet motoru", "Hezârfen Ahmed Çelebi", "Bayraktar TB2", "Kaan (savaş uçağı)", "Vecihi Hürkuş"),
    )

    val WIKI_ARTICLES = Source("wiki-makale", "Vikipedi (Türkçe)", Kind.MAKALE, "Makale", SrcType.WIKI, "https://tr.wikipedia.org/wiki/",
        fullText = true, license = "CC BY-SA 4.0", extra = "")

    /** Sınırlı alıntı + bağlantı ile sunulan makale akışları. */
    val ARTICLE_FEEDS = listOf(
        Source("evrim-makale", "Evrim Ağacı · Makaleler", Kind.MAKALE, "Bilim", SrcType.RSS, "https://evrimagaci.org/rss.xml", fullText = false),
        Source("ttb-saglik", "Herkese Bilim Teknoloji", Kind.MAKALE, "Bilim", SrcType.RSS, "https://www.herkesebilimteknoloji.com/feed", fullText = false),
    )

    val GUNDEM = listOf(
        Source("eksi-gundem", "Ekşi Sözlük · Gündem", Kind.GUNDEM, "Ekşi Sözlük", SrcType.HTML, "https://eksisozluk.com/basliklar/gundem", linkPattern = "eksisozluk\\.com/[^/]+--\\d+"),
    )

    val EVENTS = listOf(
        Source("etkinlik-io", "etkinlik.io · Eskişehir", Kind.ETKINLIK, "Eskişehir", SrcType.HTML, "https://etkinlik.io/eskisehir", linkPattern = "etkinlik\\.io/etkinlik/\\d+"),
        Source("efkm", "Eskişehir Fuar Kongre Merkezi", Kind.ETKINLIK, "Eskişehir", SrcType.HTML, "https://www.efkm.com.tr/etkinlikler", linkPattern = "efkm\\.com\\.tr/etkinlikler/[a-z0-9-]+"),
    )

    fun all(): List<Source> = NEWS + COLUMNS + listOf(WIKI_ARTICLES) + ARTICLE_FEEDS + GUNDEM + EVENTS
}
