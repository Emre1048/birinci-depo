package tr.emre.gazetem.core

import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale

object Text {
    val TR: Locale = Locale.forLanguageTag("tr-TR")
    val ZONE: ZoneId = ZoneId.of("Europe/Istanbul")

    fun clean(s: String?): String =
        (s ?: "").replace('\u00A0', ' ').replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
            .replace(Regex("[ \\t\\r\\n]+"), " ").trim()

    fun lowerTr(s: String) = s.lowercase(TR)

    /** Türkçe harfleri ASCII karşılığına indirger (slug karşılaştırması için). */
    fun asciiFold(s: String): String = lowerTr(s).map { when (it) { 'ç' -> 'c'; 'ğ' -> 'g'; 'ı' -> 'i'; 'ö' -> 'o'; 'ş' -> 's'; 'ü' -> 'u'; 'â' -> 'a'; 'î' -> 'i'; 'û' -> 'u'; else -> it } }.joinToString("")

    /** Düzenli ifade için kaçış (\\Q…\\E kullanmadan). */
    fun rxEscape(s: String) = s.replace(Regex("[.\\\\+*?\\[\\]^$(){}|]")) { "\\" + it.value }

    fun titleKey(t: String): String =
        lowerTr(t).replace(Regex("[^\\p{L}\\p{Nd} ]"), " ").replace(Regex(" +"), " ").trim()

    fun urlKey(u: String): String {
        var s = u.trim().substringBefore('#')
        s = s.replace(Regex("^https?://"), "").replace(Regex("^www\\."), "")
        val q = s.indexOf('?')
        if (q >= 0) {
            val kept = s.substring(q + 1).split('&').filter { p ->
                val k = p.substringBefore('=').lowercase()
                !(k.startsWith("utm_") || k in setOf("fbclid", "gclid", "ref", "source", "from"))
            }
            s = s.substring(0, q) + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        }
        return s.trimEnd('/').lowercase()
    }

    private val STOP = setOf("ve", "ile", "bir", "bu", "da", "de", "için", "mi", "mı", "ne", "o", "şu", "the", "a", "of", "to", "in")

    fun words(t: String): Set<String> = titleKey(t).split(' ').filter { it.length > 1 && it !in STOP }.toSet()

    /** Başlık benzerliği (Jaccard). */
    fun similarity(a: String, b: String): Double {
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        val inter = x.intersect(y).size.toDouble()
        return inter / (x.size + y.size - inter)
    }

    fun wordCount(s: String) = s.split(Regex("\\s+")).count { it.isNotBlank() }

    /** Kelime sınırında kısalt; kısaltıldıysa "…" ekler. */
    fun truncateWords(s: String, max: Int): String {
        val w = s.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (w.size <= max) return s.trim()
        return w.take(max).joinToString(" ").trimEnd(',', ';', ':') + " …"
    }

    /** Paragrafları toplam kelime sınırına göre kes. */
    fun limitParagraphs(ps: List<String>, maxWords: Int): Pair<List<String>, Boolean> {
        val out = ArrayList<String>(); var n = 0
        for (p in ps) {
            if (p.startsWith("## ")) { if (n < maxWords) out += p; continue }
            val c = wordCount(p)
            if (n + c <= maxWords) { out += p; n += c }
            else { val rest = maxWords - n; if (rest > 15) out += truncateWords(p, rest); return dropTrailingHeads(out) to true }
        }
        return dropTrailingHeads(out) to false
    }
    private fun dropTrailingHeads(l: MutableList<String>): List<String> { while (l.isNotEmpty() && l.last().startsWith("## ")) l.removeAt(l.size - 1); return l }

    // ---------- Tarih ayrıştırma ----------
    private val rfc: List<DateTimeFormatter> = listOf(
        "EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss z", "EEE, d MMM yyyy HH:mm Z", "EEE, d MMM yyyy HH:mm z",
        "d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss z", "EEE, d MMM yyyy HH:mm:ss", "EEE, dd MMM yyyy HH:mm:ss 'GMT'XXX"
    ).map { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.ENGLISH) }

    private val local: List<DateTimeFormatter> = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "dd.MM.yyyy HH:mm:ss", "dd.MM.yyyy HH:mm", "dd.MM.yyyy", "yyyy-MM-dd")
        .map { DateTimeFormatter.ofPattern(it) }

    private val TR_MONTHS = listOf("ocak", "şubat", "mart", "nisan", "mayıs", "haziran", "temmuz", "ağustos", "eylül", "ekim", "kasım", "aralık")

    fun parseDate(raw: String?): Long? {
        val s = clean(raw).replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(s).toEpochMilli() }
        // +0300 biçimi ISO
        runCatching { return OffsetDateTime.parse(s, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")).toInstant().toEpochMilli() }
        runCatching { return OffsetDateTime.parse(s, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")).toInstant().toEpochMilli() }
        val fixed = s.replace(Regex(" (UT|UTC)$"), " GMT").replace(Regex(",(\\S)"), ", $1")
        for (f in rfc) runCatching { return ZonedDateTime.parse(fixed, f).toInstant().toEpochMilli() }
        for (f in rfc) runCatching { return LocalDateTime.parse(fixed, f).atZone(ZONE).toInstant().toEpochMilli() }
        for (f in local) {
            runCatching { return LocalDateTime.parse(s, f).atZone(ZONE).toInstant().toEpochMilli() }
            runCatching { return LocalDate.parse(s, f).atStartOfDay(ZONE).toInstant().toEpochMilli() }
        }
        // "19 Aralık 2026 08:30" / "19 Aralık 2026"
        val m = Regex("(\\d{1,2})\\s+(\\p{L}+)\\s+(\\d{4})(?:[^\\d]+(\\d{1,2})[:.](\\d{2}))?").find(lowerTr(s))
        if (m != null) {
            val mon = TR_MONTHS.indexOf(m.groupValues[2])
            if (mon >= 0) runCatching {
                val d = LocalDate.of(m.groupValues[3].toInt(), mon + 1, m.groupValues[1].toInt())
                val t = if (m.groupValues[4].isNotEmpty()) LocalTime.of(m.groupValues[4].toInt(), m.groupValues[5].toInt()) else LocalTime.NOON
                return d.atTime(t).atZone(ZONE).toInstant().toEpochMilli()
            }
        }
        return null
    }

    fun fmtDateTime(ms: Long?): String {
        if (ms == null) return "tarih yok"
        return DateTimeFormatter.ofPattern("d MMMM yyyy, HH.mm", TR).format(Instant.ofEpochMilli(ms).atZone(ZONE))
    }

    fun fmtLongDate(d: LocalDate): String = DateTimeFormatter.ofPattern("d MMMM yyyy EEEE", TR).format(d)

    fun host(u: String): String = runCatching { java.net.URI(u).host?.removePrefix("www.") ?: "" }.getOrDefault("")
}
