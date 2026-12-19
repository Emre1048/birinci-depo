package tr.emre.gazetem.core

import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import kotlin.random.Random

/** Yapay zekâ kullanmadan, tarihe bağlı tohumla üretilen ek bölümler. */
object Extras {
    const val MAP_ORIGIN = "Vişnelik Mahallesi, Eskişehir"

    val PLACES = listOf(
        Place("Odunpazarı Evleri", "Odunpazarı", "Osmanlı dönemi sivil mimarisinin korunmuş örnekleri; dar sokaklar, cumbalı evler ve el sanatları atölyeleri."),
        Place("Kurşunlu Külliyesi", "Odunpazarı", "16. yüzyıl başında yapılmış külliye; cami, medrese ve imaret bölümleri bugün kültür merkezi olarak kullanılıyor."),
        Place("Odunpazarı Modern Müze (OMM)", "Odunpazarı", "Kengo Kuma'nın tasarladığı, ahşap blokları üst üste yığılmış gibi görünen çağdaş sanat müzesi."),
        Place("Yılmaz Büyükerşen Balmumu Heykeller Müzesi", "Odunpazarı", "Tarihî ve güncel kişilerin balmumu heykellerinin sergilendiği müze."),
        Place("Eti Arkeoloji Müzesi", "Odunpazarı", "Eskişehir ve çevresinden çıkarılan Frig, Roma ve Bizans dönemi eserlerinin sergilendiği müze."),
        Place("Atlıhan El Sanatları Çarşısı", "Odunpazarı", "Lületaşı ve diğer yerel el sanatlarının satıldığı, restore edilmiş tarihî han."),
        Place("Sazova Bilim, Kültür ve Sanat Parkı", "Tepebaşı", "Masal şatosu, korsan gemisi, Japon bahçesi ve bilim merkezini barındıran geniş park."),
        Place("Kentpark", "Tepebaşı", "Yapay plajı, gölleri ve yürüyüş yollarıyla şehrin büyük parklarından biri."),
        Place("Porsuk Çayı ve Adalar", "Tepebaşı / Odunpazarı", "Şehrin ortasından geçen çay boyunca köprüler, kafeler ve gondol/tekne turları."),
        Place("Hamamyolu", "Odunpazarı", "Porsuk'a paralel uzanan, su kanalları ve ağaçlarla çevrili yaya yolu."),
        Place("Şelale Parkı", "Odunpazarı", "Yapay şelalesi ve kademeli havuzlarıyla bilinen park."),
        Place("Kanlıkavak Parkı", "Tepebaşı", "Porsuk kıyısında, tekne iskelesi ve yürüyüş alanları olan park."),
        Place("Bilim Deney Merkezi", "Tepebaşı", "Çocuklar ve yetişkinler için dokunarak deneyerek öğrenmeye dayalı bilim merkezi."),
        Place("Tayfun Talipoğlu Daktilo Müzesi", "Odunpazarı", "Dünyanın farklı yerlerinden daktiloların sergilendiği müze."),
        Place("Lületaşı Müzesi", "Odunpazarı", "Eskişehir'e özgü lületaşının işlenmiş örneklerinin sergilendiği müze."),
        Place("Çağdaş Cam Sanatları Müzesi", "Odunpazarı", "Cam sanatçılarının eserlerinin sergilendiği, Odunpazarı'nda küçük bir müze."),
        Place("Midas Anıtı (Yazılıkaya)", "Han", "Frig dönemine ait, kayaya oyulmuş anıtsal cephe; Frig Vadisi'nin en bilinen yapısı."),
        Place("Frig Vadisi", "Han / Seyitgazi", "Kaya mezarları, kale kalıntıları ve yürüyüş rotalarıyla Frig uygarlığının izlerini taşıyan bölge."),
        Place("Seyyid Battal Gazi Külliyesi", "Seyitgazi", "Selçuklu ve Osmanlı dönemlerinde gelişmiş, tarihî külliye ve türbe."),
        Place("Sivrihisar Ulu Camii", "Sivrihisar", "Çok sayıda ahşap direğiyle bilinen Selçuklu dönemi camisi."),
        Place("Pessinus Antik Kenti", "Sivrihisar (Ballıhisar)", "Kibele kültüyle bilinen, Frig ve Roma dönemlerinden kalma antik kent."),
        Place("Sakarbaşı Kaynakları", "Çifteler", "Sakarya Nehri'nin kaynaklarından biri; berrak su gözeleri ve dinlenme alanı."),
        Place("İnönü Mağaraları", "İnönü", "Tarih öncesi dönemden beri kullanıldığı bilinen kaya sığınakları ve mağaralar."),
        Place("Anadolu Üniversitesi Yunus Emre Kampüsü", "Tepebaşı", "Geniş yeşil alanları, kültür merkezi ve etkinlikleriyle şehrin öğrenci kalbi."),
        Place("Eskişehir Haller Gençlik Merkezi", "Odunpazarı", "Eski hal binasından dönüştürülmüş gençlik ve etkinlik merkezi."),
    )

    fun placeFor(date: LocalDate): Place = PLACES[(date.toEpochDay() % PLACES.size).toInt()]

    fun mapUrl(place: Place): String {
        fun e(s: String) = URLEncoder.encode(s, "UTF-8")
        return "https://www.google.com/maps/dir/?api=1&origin=${e(MAP_ORIGIN)}&destination=${e(place.name + ", " + place.area + ", Eskişehir")}"
    }

    val COACH = listOf(
        Coach("Kontrol ikiliği", "Bugün karşılaştığın her durumu iki sütuna ayır: elimde olan ve olmayan. Enerjini yalnızca ilk sütuna harca.", "Bugün elimde olmayan neyi kafamda gereğinden fazla taşıyorum?"),
        Coach("Tek önemli iş", "Günü, bitirdiğinde rahatlayacağın tek bir işle başlat. Diğer her şey onun ardından gelir.", "Bugün yalnızca bir şey yapabilseydim, hangisi olurdu?"),
        Coach("Enerji yoklaması", "Öğleden önce ve sonra enerjini 1–10 arasında not et. Neyin yükselttiğini, neyin düşürdüğünü yaz.", "Dün enerjimi en çok ne düşürdü, bugün onu nasıl azaltabilirim?"),
        Coach("İki dakika kuralı", "İki dakikadan kısa sürecek işleri hemen yap; daha uzunları listeye al.", "Ertelediğim hangi küçük iş zihnimde yer kaplıyor?"),
        Coach("Akşam muhasebesi", "Gün sonunda üç soru: Ne iyi gitti? Ne aksadı? Yarın neyi farklı yapacağım?", "Bugün kendime karşı hangi sözümü tuttum?"),
        Coach("Önceden düşünme", "Güne başlarken karşılaşabileceğin zorlukları önceden düşün; hazırlıklı olunca tepki değil seçim yaparsın.", "Bugün beni sinirlendirebilecek bir durum olursa nasıl karşılık vereceğim?"),
        Coach("Odak blokları", "25 dakikalık bir odak bloğu kur; telefon başka odada, tek sekme açık.", "Hangi işe bugün kesintisiz bir blok ayıracağım?"),
        Coach("Küçük ilerleme", "Büyük hedefler küçük, görünür adımlarla ilerler. Bugünkü adımı somut yaz.", "Hedefime bugün atacağım en küçük adım ne?"),
        Coach("Dikkatli dinleme", "Bugün bir konuşmada karşındakinin cümlesini bitirmesini bekle ve kendi cevabını sonra kur.", "Kimi gerçekten dinlemeye ihtiyacım var?"),
        Coach("Sınır koymak", "Her 'evet', başka bir şeye 'hayır' demektir. Takvimini koru.", "Bugün neye nazikçe hayır diyeceğim?"),
        Coach("Hareket molası", "Her 90 dakikada bir kalk, birkaç dakika yürü veya esne.", "Bugün hareketi günüme nereye yerleştireceğim?"),
        Coach("Şükran", "Gün içinde fark ettiğin üç iyi şeyi kısaca yaz; küçük olmaları sorun değil.", "Bugün kime teşekkür etmeliyim?"),
        Coach("Zor olanı önce", "En çok kaçındığın işi günün ilk saatlerine al; gerisi hafifler.", "Bugün kaçtığım iş hangisi?"),
        Coach("Yavaş okuma", "Bugün okuduğun bir metinden tek bir fikri seç ve kendi cümlelerinle yaz.", "Bugün öğrendiğim tek fikri bir cümleyle nasıl anlatırım?"),
        Coach("Dijital sadelik", "Bildirimleri bir saatliğine kapat ve ne hissettiğine bak.", "Hangi uygulama dikkatimi en çok bölüyor?"),
        Coach("Yeniden çerçeveleme", "Bir aksilik yaşadığında 'Bu bana ne öğretiyor?' diye sor.", "Son yaşadığım aksilikten ne öğrenebilirim?"),
        Coach("Uyku hazırlığı", "Yatmadan bir saat önce ekranları azalt, ertesi günün ilk işini not et.", "Bu akşam uyku saatimi korumak için neyi bırakacağım?"),
        Coach("Merak", "Bugün bilmediğin bir konuda bir soru sor ve cevabını araştır.", "Bugün neyi merak ediyorum?"),
        Coach("Ölçülülük", "Yemekte, ekranda ve konuşmada 'yeterince' noktasını fark etmeye çalış.", "Bugün neyin fazlasını bırakabilirim?"),
        Coach("Hatayı sahiplenmek", "Bir hata yaptığında savunma yerine düzeltmeye odaklan.", "Düzeltmem gereken küçük bir şey var mı?"),
        Coach("Tekrar gücü", "Öğrendiğin bir şeyi bugün, yarın ve bir hafta sonra kısaca tekrar et.", "Bu hafta öğrendiğim neyi tekrar etmeliyim?"),
        Coach("Ortam tasarımı", "İyi alışkanlığı kolaylaştır, kötüsünü zorlaştır: ortamını buna göre düzenle.", "Ortamımda bugün değiştirebileceğim tek şey ne?"),
        Coach("Sessiz on dakika", "Günün bir anında on dakika hiçbir şey yapmadan otur; zihninin nereye gittiğini izle.", "Sessizlikte aklıma ilk ne geliyor?"),
        Coach("Başkasına yardım", "Bugün birine karşılık beklemeden küçük bir iyilik yap.", "Kimin işini kolaylaştırabilirim?"),
        Coach("Haftalık bakış", "Haftanın ilerleyişine bak: hedeflerinin ne kadarı yolunda?", "Bu hafta neyi bitirmezsem huzursuz olurum?"),
        Coach("Ölümü hatırlamak", "Zamanın sınırlı olduğunu hatırlamak, önemsizi elemeye yardım eder.", "Bugün gerçekten önemli olan ne?"),
        Coach("Beden sinyalleri", "Yorgunluk, açlık ve gerginlik işaretlerini fark et; zorlamak yerine düzenle.", "Bedenim bugün bana ne söylüyor?"),
        Coach("Söz ve eylem", "Bugün kimseye söz vermeden önce takvimine bak.", "Tutamayacağım bir söz verdim mi?"),
    )

    fun coachFor(date: LocalDate): Coach = COACH[(date.dayOfYear * 7 % COACH.size)]

    // --------- Haftanın konusu ---------
    data class ThemeDef(val name: String, val titles: List<String>)

    val THEME_ROTATION = listOf(
        ThemeDef("Hunlar", listOf("Hunlar", "Asya Hun İmparatorluğu", "Avrupa Hun İmparatorluğu", "Attila", "Mete Han", "Akhunlar", "Kavimler Göçü")),
        ThemeDef("Frigler", listOf("Frigler", "Midas", "Gordion", "Frig dili", "Midas Anıtı", "Kibele", "Pessinus")),
        ThemeDef("Stoacılık", listOf("Stoacılık", "Marcus Aurelius", "Seneca", "Epiktetos", "Zenon (Kıbrıslı)", "Kontrol ikiliği", "Düşünceler (Marcus Aurelius)")),
        ThemeDef("Hafıza", listOf("Bellek", "Hipokampus", "Unutma eğrisi", "Aralıklı tekrar", "Hafıza sarayı", "Çalışma belleği", "Uzun süreli bellek")),
        ThemeDef("Göktürkler", listOf("Göktürkler", "Orhun Yazıtları", "Bilge Kağan", "Kül Tigin", "Tonyukuk", "Bumin Kağan", "Göktürk alfabesi")),
        ThemeDef("Havacılığın tarihi", listOf("Havacılık tarihi", "Wright kardeşler", "Hezârfen Ahmed Çelebi", "Vecihi Hürkuş", "Jet motoru", "Concorde", "Nuri Demirağ")),
        ThemeDef("Selçuklular", listOf("Selçuklu Hanedanı", "Büyük Selçuklu İmparatorluğu", "Anadolu Selçuklu Devleti", "Malazgirt Muharebesi", "Alp Arslan", "Melikşah", "Nizamülmülk")),
        ThemeDef("Nörobilim", listOf("Nörobilim", "Nöron", "Nöroplastisite", "Dopamin", "Prefrontal korteks", "Sinaps", "Uyku")),
    )

    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Ayar yoksa ISO haftasına göre sırayla döner; 14 Aralık 2026 haftası Hunlar'dır. */
    fun themeFor(d: LocalDate, override: Pair<String, List<String>>?): ThemeDef {
        if (override != null && override.first.isNotBlank()) return ThemeDef(override.first, override.second.ifEmpty { listOf(override.first) })
        val anchor = LocalDate.of(2026, 12, 14)
        val weeks = java.time.temporal.ChronoUnit.WEEKS.between(anchor, weekStart(d)).toInt()
        val n = THEME_ROTATION.size
        return THEME_ROTATION[((weeks % n) + n) % n]
    }

    fun themeTitleForDay(t: ThemeDef, d: LocalDate): String = t.titles[(d.dayOfWeek.value - 1) % t.titles.size]

    // --------- Egzersizler ---------
    val WORDS = ("elma kalem köprü bulut kitap pencere deniz dağ kedi saat anahtar şemsiye bardak tren yaprak çanta ayna yastık mum fener " +
            "zeytin limon karpuz sandal gemi uçak kale nehir orman taş tuz bal ekmek peynir çay kahve fincan tabak kaşık bıçak masa sandalye kapı " +
            "merdiven çatı baca bahçe gül lale papatya çınar söğüt kartal serçe martı balık yunus at deve fil aslan kaplan zürafa tavşan kaplumbağa " +
            "gitar keman davul piyano zil düdük top uçurtma bisiklet kayak eldiven atkı şapka çizme gömlek ceket düğme iğne iplik makas cetvel pergel " +
            "harita pusula dürbün mikroskop mıknatıs pil ampul kablo telefon radyo kamera mektup pul zarf defter silgi tebeşir tahta yüzük kolye " +
            "taç kılıç kalkan zırh ok yay çadır kamp ateş odun kömür buz kar yağmur şimşek gökkuşağı güneş ay yıldız gezegen kuyruklu").split(" ")

    fun exercises(d: LocalDate): List<Exercise> {
        val rnd = Random(d.toEpochDay() * 31 + 7)
        val list = ArrayList<Exercise>()

        // Hafıza: kelime listesi
        val words = WORDS.shuffled(rnd).take(15)
        list += Exercise("Hafıza: 15 kelime",
            "Aşağıdaki kelimeleri 2 dakika boyunca çalış; aklında canlı bir hikâye kurarak birbirine bağla. Sonra sayfayı çevir, kâğıda hatırladıklarını yaz. Cevap anahtarı en sonda.",
            words.chunked(5).map { it.joinToString(" · ") }, listOf(words.joinToString(", ")))
        // Hafıza: sayı dizisi
        val digits = (1..12).map { rnd.nextInt(10) }.joinToString("")
        list += Exercise("Hafıza: Sayı dizisi", "Diziyi 30 saniye incele, üçerli gruplara ayırarak ezberle; sonra kapatıp yaz.",
            listOf(digits.chunked(3).joinToString(" ")), listOf(digits.chunked(3).joinToString(" ")))

        // Matematik
        val q = ArrayList<String>(); val a = ArrayList<String>()
        repeat(3) { val x = rnd.nextInt(12, 99); val y = rnd.nextInt(12, 99); q += "$x × $y = ?"; a += "${x * y}" }
        repeat(2) { val p = listOf(5, 10, 15, 20, 25, 30, 40)[rnd.nextInt(7)]; val n = rnd.nextInt(4, 60) * 20; q += "%$p × $n = ?"; a += fmt(n * p / 100.0) }
        repeat(2) { val x = rnd.nextInt(101, 999); val y = rnd.nextInt(101, 999); q += "$x + $y − ${x / 3} = ?"; a += "${x + y - x / 3}" }
        run {
            val price = rnd.nextInt(8, 40) * 50; val disc = listOf(10, 15, 20, 25, 30)[rnd.nextInt(5)]
            q += "$price TL'lik bir ürüne %$disc indirim yapılıyor. Yeni fiyat kaç TL?"; a += fmt(price * (100 - disc) / 100.0) + " TL"
        }
        run {
            val v = rnd.nextInt(6, 13) * 10; val t = rnd.nextInt(2, 6)
            q += "Saatte $v km hızla giden bir araç $t saat 30 dakikada kaç km yol alır?"; a += fmt(v * (t + 0.5)) + " km"
        }
        run {
            val base = rnd.nextInt(2, 10) * 1000; val r = listOf(5, 8, 10, 12)[rnd.nextInt(4)]
            q += "$base TL yıllık %$r bileşik faizle 2 yıl sonra kaç TL olur? (Kuruşa yuvarla)"; a += fmt(Math.round(base * Math.pow(1 + r / 100.0, 2.0) * 100) / 100.0) + " TL"
        }
        list += Exercise("Matematik", "Kâğıt kalemle ya da zihinden çöz.", q.mapIndexed { i, s -> "${i + 1}. $s" }, a.mapIndexed { i, s -> "${i + 1}. $s" })

        // Mantık
        val lq = ArrayList<String>(); val la = ArrayList<String>()
        run { val s = rnd.nextInt(2, 9); val k = rnd.nextInt(3, 8); val seq = (0..5).map { s + it * k }; lq += "Diziyi sürdür: ${seq.take(5).joinToString(", ")}, ?"; la += "${seq[5]} (her adımda +$k)" }
        run { val s = rnd.nextInt(1, 4); val k = rnd.nextInt(2, 4); val seq = (0..5).map { s * Math.pow(k.toDouble(), it.toDouble()).toInt() }; lq += "Diziyi sürdür: ${seq.take(5).joinToString(", ")}, ?"; la += "${seq[5]} (her adımda ×$k)" }
        run { val a0 = rnd.nextInt(1, 5); val b0 = rnd.nextInt(1, 5); val seq = ArrayList(listOf(a0, b0)); while (seq.size < 7) seq += seq[seq.size - 1] + seq[seq.size - 2]; lq += "Diziyi sürdür: ${seq.take(6).joinToString(", ")}, ?"; la += "${seq[6]} (her terim önceki ikisinin toplamı)" }
        run {
            val groups = listOf(listOf("elma", "armut", "kiraz", "erik") to listOf("havuç", "patates", "soğan"),
                listOf("kartal", "serçe", "martı", "baykuş") to listOf("yunus", "balina", "fok"),
                listOf("keman", "gitar", "bağlama", "viyolonsel") to listOf("davul", "trampet", "zil"),
                listOf("Ankara", "Eskişehir", "Bilecik", "Konya") to listOf("Bakü", "Atina", "Sofya"),
                listOf("kare", "üçgen", "beşgen", "altıgen") to listOf("küre", "küp", "silindir"))
            val (main, odd) = groups[rnd.nextInt(groups.size)]
            val pick = main.shuffled(rnd).take(4); val o = odd[rnd.nextInt(odd.size)]
            val all = (pick + o).shuffled(rnd)
            lq += "Hangisi gruba uymuyor? ${all.joinToString(", ")}"; la += o
        }
        run {
            val names = listOf("Ayşe", "Burak", "Cem", "Deniz", "Elif", "Fırat").shuffled(rnd).take(4)
            val order = names.shuffled(rnd) // en uzundan en kısaya
            val clues = (0 until 3).map { "${order[it]} ile ${order[it + 1]} karşılaştırıldığında ${order[it]} daha uzun." }.shuffled(rnd)
            lq += "Boy sıralaması: ${clues.joinToString(" ")} En kısa kim?"; la += "${order.last()} (sıra: ${order.joinToString(" > ")})"
        }
        list += Exercise("Mantık", "Her soruyu kısa bir gerekçeyle cevapla.", lq.mapIndexed { i, s -> "${i + 1}. $s" }, la.mapIndexed { i, s -> "${i + 1}. $s" })

        // Schulte tablosu
        val nums = (1..25).shuffled(rnd)
        val grid = nums.chunked(5).map { r -> r.map { it.toString() } }
        val cols = "ABCDE"
        val pos = (1..25).map { n -> val i = nums.indexOf(n); "$n:${cols[i % 5]}${i / 5 + 1}" }
        list += Exercise("Schulte tablosu", "Gözünü ortadaki kareye sabitle ve 1'den 25'e kadar sayıları sırayla bul. Süreni not et; 25 saniyenin altı çok iyidir.",
            emptyList(), listOf("Konumlar (sütun harf, satır sayı): " + pos.joinToString("  ")), grid)
        return list
    }

    private fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.forLanguageTag("tr-TR"), "%.2f", v)

    fun isoWeek(d: LocalDate) = d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
}
