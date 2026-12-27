package tr.emre.gazetem.core

/** İçerik türü: hangi bölüme gideceğini belirler. */
enum class Kind(val label: String) {
    HABER("Haber"), KOSE("Köşe yazısı"), MAKALE("Makale"), GUNDEM("Gündem"), ETKINLIK("Etkinlik");
    companion object { fun of(s: String) = values().firstOrNull { it.name == s } ?: HABER }
}

/** Kaynak tipi. WIKI: Vikipedi maddeleri (CC BY-SA), başlıklar `extra` alanında | ile ayrılır. */
enum class SrcType { RSS, HTML, WIKI;
    companion object { fun of(s: String) = values().firstOrNull { it.name == s } ?: RSS }
}

data class Source(
    val id: String,
    val name: String,
    val kind: Kind,
    val category: String,
    val type: SrcType,
    val url: String,
    /** Köşe yazarı adı (KOSE için). */
    val author: String = "",
    /** HTML liste sayfalarında makale bağlantılarını seçen düzenli ifade. Boşsa sezgisel seçim. */
    val linkPattern: String = "",
    /** true: tam metin göster (izinli/açık lisans ya da köşe yazısı); false: sınırlı alıntı. */
    val fullText: Boolean = true,
    /** Lisans/atıf notu, ör. "CC BY-SA 4.0". */
    val license: String = "",
    val enabled: Boolean = true,
    /** Ek ayar: WIKI başlık listesi vb. */
    val extra: String = "",
)

data class Item(
    val sourceId: String,
    val sourceName: String,
    val kind: Kind,
    val category: String,
    val title: String,
    val url: String,
    val author: String = "",
    /** epoch ms; bilinmiyorsa null */
    val published: Long? = null,
    val summary: String = "",
    /** Paragraflar. "## " ile başlayan satır ara başlıktır. */
    val paragraphs: List<String> = emptyList(),
    val license: String = "",
    val fullText: Boolean = false,
    /** Gündem için giri sayısı vb. */
    val note: String = "",
) {
    val urlKey: String get() = Text.urlKey(url)
    val titleKey: String get() = Text.titleKey(title)
}

data class FetchReport(
    val sourceId: String,
    val name: String,
    val url: String,
    val ok: Boolean,
    val httpStatus: Int = 0,
    val items: Int = 0,
    val withBody: Int = 0,
    val robotsBlocked: Boolean = false,
    val error: String? = null,
    val ms: Long = 0,
) {
    fun line(): String = buildString {
        append(if (ok) "✓ " else "✗ ")
        append(name)
        append(" — ")
        when {
            robotsBlocked -> append("robots.txt izin vermiyor")
            !ok -> append(error ?: "hata").also { if (httpStatus > 0) append(" (HTTP $httpStatus)") }
            else -> append("$items öğe, $withBody tam/özet metin")
        }
    }
}

enum class EditionType(val label: String) { SABAH("Sabah baskısı"), AKSAM("Akşam eki") }

data class Exercise(val title: String, val intro: String, val lines: List<String>, val answer: List<String>, val grid: List<List<String>>? = null)

data class Place(val name: String, val area: String, val about: String)

data class Coach(val title: String, val text: String, val question: String)

data class ThemeOfWeek(val name: String, val weekStart: String, val article: Item?, val related: List<String>,
                       val day: Int = 0, val plan: List<String> = emptyList(), val sources: List<Pair<String, String>> = emptyList())

data class Edition(
    val type: EditionType,
    /** yyyy-MM-dd (baskının ait olduğu gün) */
    val date: String,
    val generatedAt: Long,
    val news: List<Item>,
    val columns: List<Item>,
    val articles: List<Item>,
    val gundem: List<Item>,
    val events: List<Item>,
    val place: Place?,
    val placeMapUrl: String,
    val coach: Coach?,
    val theme: ThemeOfWeek?,
    val exercises: List<Exercise>,
    val gaps: List<String>,
    val reports: List<FetchReport>,
) {
    val newsCategories: List<String> get() = news.map { it.category }.distinct()
}
