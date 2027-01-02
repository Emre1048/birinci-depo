package tr.emre.gazetem.pdf

import tr.emre.gazetem.core.*
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/**
 * Kobo Sage (8", 3:4 dikey) için tek sütunlu, siyah-beyaz gazete PDF'i.
 * Bu dosya hem Android (pdfbox-android) hem masaüstü (Apache PDFBox) ile derlenir;
 * kütüphane türleri PdfLib.kt içindeki typealias'larla bağlanır.
 */
class GazettePdf(private val fontLoader: (String) -> InputStream) {

    enum class Part(val title: String, val fileTag: String) {
        TUMU("Tam baskı", ""), HABER("Haberler", "Haberler"), KOSE("Köşe yazıları", "Köşe Yazıları"), MAKALE("Makaleler", "Makaleler")
    }

    companion object {
        const val W = 360f
        const val H = 480f
        const val ML = 24f
        const val MR = 24f
        const val MT = 34f
        const val MB = 30f
    }

    // ---- çizim işlemleri ----
    private sealed class Op {
        class Txt(val x: Float, val y: Float, val font: Int, val size: Float, val s: String, val gray: Float = 0f) : Op()
        class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val w: Float, val gray: Float = 0f) : Op()
        class Curve(val x: Float, val y: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x3: Float, val y3: Float) : Op()
        class Box(val x: Float, val y: Float, val w: Float, val h: Float) : Op()
        class Uri(val x: Float, val y: Float, val w: Float, val h: Float, val uri: String) : Op()
        class Go(val x: Float, val y: Float, val w: Float, val h: Float, val anchor: String) : Op()
    }

    private class Anchor(val page: Int, val y: Float)
    private class Outline(val title: String, val anchor: String, val level: Int)

    // yazı tipleri
    private val F_SERIF = 0; private val F_SERIF_B = 1; private val F_SERIF_I = 2; private val F_SANS = 3; private val F_SANS_B = 4; private val F_HAND = 5
    private val fontFiles = listOf("DejaVuSerif.ttf", "DejaVuSerif-Bold.ttf", "DejaVuSerif-Italic.ttf", "DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "PatrickHand-Regular.ttf")

    private inner class Layout(val fonts: List<PdFont>) {
        val pages = ArrayList<MutableList<Op>>()
        val anchors = HashMap<String, Anchor>()
        val outline = ArrayList<Outline>()
        var y = 0f
        val width get() = W - ML - MR
        private val glyphCache = HashMap<Long, Boolean>()

        init { newPage() }

        fun newPage() { pages.add(ArrayList()); y = H - MT }
        fun cur() = pages.last()
        fun ensure(h: Float) { if (y - h < MB) newPage() }
        fun space(h: Float) { y -= h; if (y < MB) newPage() }
        fun pageBreak() { if (cur().isNotEmpty() || y < H - MT - 1) newPage() }

        fun anchor(name: String, title: String? = null, level: Int = 0) {
            anchors[name] = Anchor(pages.size - 1, y + 14)
            if (title != null) outline += Outline(title, name, level)
        }

        fun safe(font: Int, s: String): String {
            val f = fonts[font]
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i); val ch = String(Character.toChars(cp)); i += ch.length
                val key = (font.toLong() shl 32) or cp.toLong()
                val ok = glyphCache.getOrPut(key) { runCatching { f.encode(ch); f.getStringWidth(ch); true }.getOrDefault(false) }
                sb.append(if (ok) ch else when (ch) { "’", "‘" -> "'"; "“", "”" -> "\""; "–", "—" -> "-"; "…" -> "..."; else -> "" })
            }
            return sb.toString()
        }

        fun w(font: Int, size: Float, s: String): Float = runCatching { fonts[font].getStringWidth(s) / 1000f * size }.getOrDefault(s.length * size * 0.5f)

        fun wrap(text: String, font: Int, size: Float, maxW: Float): List<String> {
            val words = safe(font, text).split(' ').filter { it.isNotEmpty() }
            val lines = ArrayList<String>(); var line = ""
            for (word0 in words) {
                var word = word0
                // çok uzun kelimeleri (URL vb.) böl
                while (w(font, size, word) > maxW) {
                    var cut = word.length - 1
                    while (cut > 1 && w(font, size, word.substring(0, cut)) > maxW) cut--
                    if (line.isNotEmpty()) { lines += line; line = "" }
                    lines += word.substring(0, cut); word = word.substring(cut)
                }
                val cand = if (line.isEmpty()) word else "$line $word"
                if (w(font, size, cand) <= maxW) line = cand else { lines += line; line = word }
            }
            if (line.isNotEmpty()) lines += line
            return lines
        }

        /** Paragraf yaz. keep: bu bloğun ardından en az kaç satır daha aynı sayfada kalmalı. */
        fun text(s: String, font: Int, size: Float, lead: Float = size * 1.38f, indent: Float = 0f, center: Boolean = false,
                 uri: String? = null, go: String? = null, keep: Int = 0, after: Float = 0f, firstIndent: Float = 0f) {
            val lines = wrap(s, font, size, width - indent - firstIndent)
            if (lines.isEmpty()) return
            ensure(lead * minOf(lines.size, 2) + keep * 14f)
            for ((i, l) in lines.withIndex()) {
                ensure(lead)
                val lw = w(font, size, l)
                val x = if (center) ML + (width - lw) / 2 else ML + indent + if (i == 0) firstIndent else 0f
                val by = y - size
                cur() += Op.Txt(x, by, font, size, l)
                if (uri != null) { cur() += Op.Line(x, by - 1.5f, x + lw, by - 1.5f, 0.4f); cur() += Op.Uri(x, by - 3f, lw, size + 4f, uri) }
                if (go != null) cur() += Op.Go(ML, by - 3f, width, size + 5f, go)
                y -= lead
            }
            if (after > 0) space(after)
        }

        fun rule(weight: Float = 0.5f, gap: Float = 6f) { ensure(gap * 2); y -= gap; cur() += Op.Line(ML, y, W - MR, y, weight); y -= gap }

        /** İçindekiler satırı: solda başlık, sağda sayfa no; tüm satır tıklanabilir. */
        fun tocLine(title: String, page: String, anchor: String, level: Int) {
            val size = if (level == 0) 10.5f else 9.5f
            val font = if (level == 0) F_SANS_B else F_SERIF
            val indent = level * 12f
            val numW = 24f
            val lines = wrap(title, font, size, width - indent - numW - 6)
            ensure(size * 1.35f * lines.size + 2)
            for ((i, l) in lines.withIndex()) {
                val by = y - size
                cur() += Op.Txt(ML + indent, by, font, size, l)
                if (i == lines.lastIndex) { val pw = w(F_SANS, size, page); cur() += Op.Txt(W - MR - pw, by, F_SANS, size, page) }
                cur() += Op.Go(ML, by - 3f, width, size + 5f, anchor)
                y -= size * 1.35f
            }
            y -= if (level == 0) 3f else 1f
        }

        // Yaklaşık 16 mm'lik kalem satırı: üst çizgi, kesik orta çizgi, taban çizgisi.
        fun handRow(sample: String = "", size: Float = 23f) {
            ensure(46f)
            val base = y - 34f
            cur() += Op.Line(ML, base + 25f, W - MR, base + 25f, 0.45f, 0.57f)
            for (i in 0 until (width / 8f).toInt()) {
                val x = ML + i * 8f
                cur() += Op.Line(x, base + 13f, x + 4f, base + 13f, 0.45f, 0.65f)
            }
            cur() += Op.Line(ML, base, W - MR, base, 0.65f, 0.35f)
            if (sample.isNotBlank()) {
                val str = safe(F_HAND, sample)
                val fitted = minOf(size, size * (width - 8f) / maxOf(1f, w(F_HAND, size, str)))
                cur() += Op.Txt(ML + 4f, base + 1f, F_HAND, fitted, str, 0.57f)
            }
            y -= 46f
        }

        /** İlk yarıya örnek çizilir, ikinci yarıyı okur kalemiyle tamamlar. */
        fun warmRow(pattern: Int) {
            ensure(46f)
            val top = y - 9f; val base = y - 34f; val mid = (top + base) / 2f
            cur() += Op.Line(ML, top, W - MR, top, .45f, .57f)
            cur() += Op.Line(ML, base, W - MR, base, .65f, .35f)
            for (i in 0 until 5) {
                val x = ML + 4f + i * 27f
                when (pattern) {
                    0 -> cur() += Op.Line(x, base + 2f, x + 14f, top - 2f, 1.25f, .57f)
                    1 -> cur() += Op.Curve(x, mid, x + 8f, top + 3f, x + 18f, base - 3f, x + 27f, mid)
                    else -> {
                        cur() += Op.Curve(x, mid, x, top + 4f, x + 20f, top + 4f, x + 20f, mid)
                        cur() += Op.Curve(x + 20f, mid, x + 20f, base - 4f, x, base - 4f, x, mid)
                    }
                }
            }
            y -= 46f
        }

        fun grid(rows: List<List<String>>) {
            val n = rows.size; val cell = minOf(width / n, 54f); val gw = cell * n
            ensure(gw + 10)
            val x0 = ML + (width - gw) / 2; val top = y - 4
            for (r in 0..n) cur() += Op.Line(x0, top - r * cell, x0 + gw, top - r * cell, 1f)
            for (c in 0..n) cur() += Op.Line(x0 + c * cell, top, x0 + c * cell, top - gw, 1f)
            for ((ri, row) in rows.withIndex()) for ((ci, v) in row.withIndex()) {
                val size = 18f; val tw = w(F_SANS_B, size, v)
                cur() += Op.Txt(x0 + ci * cell + (cell - tw) / 2, top - ri * cell - cell / 2 - size * 0.35f, F_SANS_B, size, v)
            }
            y = top - gw - 10
        }
    }

    // ---------------- içerik ----------------
    private fun title(L: Layout, text: String, anchor: String, level: Int = 0) {
        if (level == 0) {
            L.pageBreak()
            L.anchor(anchor, text, 0)
            L.text(text, F_SANS_B, 19f, 23f)
            L.rule(1.2f, 4f)
            L.space(4f)
        } else {
            L.ensure(70f)
            L.space(6f)
            L.anchor(anchor, text, 1)
            L.text(text.uppercase(Text.TR), F_SANS_B, 11f, 14f)
            L.rule(0.6f, 3f)
        }
    }

    private fun linkLine(L: Layout, url: String, label: String = "Kaynağa git") {
        val host = Text.host(url)
        L.text("$label › $host", F_SANS, 8f, 11f, uri = url)
    }

    private fun meta(it: Item): String {
        val parts = ArrayList<String>()
        if (it.author.isNotBlank() && it.kind != Kind.HABER) parts += it.author
        parts += it.sourceName
        parts += Text.fmtDateTime(it.published)
        return parts.joinToString(" · ")
    }

    private fun body(L: Layout, paras: List<String>) {
        for (p in paras) {
            when {
                p.startsWith("## ") -> { L.space(3f); L.text(p.removePrefix("## "), F_SERIF_B, 10.5f, 14f, keep = 2) }
                p.startsWith("• ") -> L.text(p, F_SERIF, 10.5f, 14.5f, indent = 8f, after = 2f)
                else -> L.text(p, F_SERIF, 10.5f, 14.5f, after = 4f)
            }
        }
    }

    private fun item(L: Layout, it: Item, idx: Int, showTitlePrefix: String = "") {
        L.ensure(60f)
        L.space(4f)
        L.anchor("i$idx")
        L.text(showTitlePrefix + it.title, F_SANS_B, 12f, 15f, keep = 2)
        L.text(meta(it), F_SERIF_I, 8.5f, 11.5f, after = 3f)
        if (it.paragraphs.isEmpty()) L.text("(Metin alınamadı; yalnızca başlık ve bağlantı mevcut.)", F_SERIF_I, 9f, 12f)
        else body(L, it.paragraphs)
        when {
            it.kind == Kind.MAKALE && it.fullText && it.license.isNotBlank() ->
                L.text("Bu metin ${it.sourceName} kaynağından ${it.license} lisansıyla, ${it.author.ifBlank { "yazarlarına" }} atfedilerek alınmıştır. Kısaltılmış olabilir.", F_SERIF_I, 8f, 10.5f)
            (it.kind == Kind.MAKALE || it.kind == Kind.KOSE) && !it.fullText ->
                L.text("Sınırlı alıntıdır; metnin tamamı yayıncının sayfasındadır.", F_SERIF_I, 8f, 10.5f)
            it.kind == Kind.HABER -> L.text("Haberin özeti/ilk bölümüdür; tamamı kaynaktadır.", F_SERIF_I, 7.5f, 10f)
        }
        linkLine(L, it.url)
        L.rule(0.3f, 5f)
    }

    private fun handwriting(L: Layout, ed: Edition) {
        val day = LocalDate.parse(ed.date).toEpochDay()
        val morning = ed.type == EditionType.SABAH
        val letters = listOf(
            "a a a   A A A", "e e e   E E E", "ı i ı i   I İ I İ", "o ö o ö   O Ö O Ö",
            "u ü u ü   U Ü U Ü", "c ç c ç   C Ç C Ç", "g ğ g ğ   G Ğ G Ğ", "s ş s ş   S Ş S Ş",
            "b d p b d p   B D P", "m n r m n r   M N R", "k l t k l t   K L T",
            "f h j v y z   F H J V Y Z"
        )
        val words = listOf(
            "özgüven   düşünce   özen", "çalışma   düzen   öğrenme", "süreç   sabır   zaman",
            "ışık   bilgi   gelişim", "güç   anlayış   çözüm", "gözlem   yöntem   üretim",
            "şükür   ölçü   güven", "denge   özgürlük   irade", "keşif   kültür   tarih",
            "doğa   bilim   merak", "sağlık   yürüyüş   huzur", "hedef   çaba   başarı"
        )
        val sentences = listOf(
            "Özen gösterdiğim her iş gelişir.", "Bugün bir adım daha ileri.",
            "Düşüncelerimi açıkça ifade ederim.", "Öğrenmek sabır ve merak ister.",
            "Küçük adımlar güçlü alışkanlıklar kurar.", "Zamanımı bilinçli kullanırım.",
            "Bilgi, uygulandığında değer kazanır.", "Düzenli çalışma ilerleme sağlar.",
            "Her gün yeni bir şey öğrenebilirim.", "Gözlem, anlamanın ilk adımıdır.",
            "Zorluklar yeni yollar öğretir.", "Sakin ve kararlı biçimde ilerlerim."
        )
        val i = Math.floorMod(day + if (morning) 0L else 5L, letters.size.toLong()).toInt()
        title(L, "El yazısı çalışmaları", "s-elyazisi")
        L.text("1. Kalem ısınması", F_SANS_B, 14f, 18f, after = 4f)
        L.text("Soluk örneklerin üzerinden geç, sonra satırı aynı ritimle tamamla. Kalemi fazla bastırma.", F_SERIF, 10.5f, 14f, after = 8f)
        for (p in 0..2) L.warmRow((p + i) % 3)
        L.text("Harf geçişleri", F_SANS_B, 10f, 14f)
        L.handRow(letters[i])
        L.handRow()
        if (morning) {
            L.pageBreak()
            L.anchor("el-harf", "Harfler ve kelimeler", 1)
            L.text("2. Harfler ve kelimeler", F_SANS_B, 16f, 21f, after = 4f)
            L.text("Harf boyunu, eğimini ve kelimeler arasındaki boşluğu eşit tut.", F_SERIF, 10.5f, 14f, after = 8f)
            L.handRow(letters[(i + 1) % letters.size]); L.handRow()
            L.handRow(letters[(i + 3) % letters.size]); L.handRow()
            L.handRow(words[i]); L.handRow()
        }
        L.pageBreak()
        L.anchor("el-cumle", "Cümle ve serbest yazı", 1)
        L.text(if (morning) "3. Cümle ve serbest yazı" else "2. Cümle ve serbest yazı", F_SANS_B, 16f, 21f, after = 4f)
        L.text("Soluk el yazısının üzerinden geç; alt satıra aynı cümleyi kendi el yazınla yaz.", F_SERIF, 10.5f, 14f, after = 8f)
        val sentence = sentences[i]
        L.wrap(sentence, F_HAND, 21f, L.width - 8f).forEach { L.handRow(it, 21f) }
        L.handRow()
        L.text("Bugün ne öğrendim? Kendi cümleni yaz.", F_SANS_B, 10f, 14f, after = 4f)
        repeat(3) { L.handRow() }
        L.text("Kendini değerlendir: okunaklılık · hizalama · harf aralığı", F_SERIF_I, 9f, 12f)
    }

    private fun content(L: Layout, ed: Edition, part: Part) {
        var idx = 0
        val all = part == Part.TUMU
        if (all || part == Part.HABER) {
            title(L, if (ed.type == EditionType.AKSAM) "Akşamın gelişmeleri" else "Haberler", "s-haber")
            if (ed.news.isEmpty()) L.text("Bu baskı için yeni haber bulunamadı.", F_SERIF_I, 10f)
            for ((cat, list) in ed.news.groupBy { it.category }) {
                title(L, "$cat (${list.size})", "c-$cat", 1)
                list.forEach { item(L, it, idx++) }
            }
        }
        if (all || part == Part.KOSE) {
            title(L, "Köşe yazıları", "s-kose")
            if (ed.columns.isEmpty()) L.text("Bu baskıda tam metni erişilebilir yeni köşe yazısı yok. Ayrıntı “Eksikler” bölümünde.", F_SERIF_I, 10f)
            ed.columns.forEach { L.anchor("k$idx", it.author.ifBlank { it.sourceName } + ": " + it.title, 1); item(L, it, idx++, if (it.author.isNotBlank()) it.author + " — " else "") }
        }
        if (all || part == Part.MAKALE) {
            title(L, "Makaleler", "s-makale")
            for ((cat, list) in ed.articles.groupBy { it.category }) {
                title(L, cat, "m-$cat", 1)
                list.forEach { item(L, it, idx++) }
            }
        }
        if (!all) return

        if (ed.type == EditionType.SABAH || ed.gundem.isNotEmpty()) {
            title(L, "Gündem: Ekşi Sözlük ve X", "s-gundem")
            if (ed.gundem.isEmpty()) L.text("Ekşi Sözlük gündemi bu baskıda alınamadı.", F_SERIF_I, 10f)
            else {
                L.text("Ekşi Sözlük'te sabah saatlerinde gündemde olan başlıklar (sayfadan doğrudan alınmıştır):", F_SERIF_I, 9f, 12f, after = 4f)
                ed.gundem.forEachIndexed { i, g -> L.text("${i + 1}. ${g.title}" + if (g.note.isNotBlank()) "  (${g.note})" else "", F_SERIF, 10f, 13.5f, uri = g.url) }
            }
            L.space(6f)
            L.text("X: Gündem verisi ücretsiz ve izinli bir yoldan alınamadığı için bu bölüm boş bırakıldı.", F_SERIF_I, 9f, 12f)
        }
        if (ed.place != null || ed.events.isNotEmpty()) {
            title(L, "Eskişehir'i keşfet", "s-eskisehir")
            ed.place?.let { p ->
                L.text(p.name, F_SANS_B, 13f, 16f)
                L.text(p.area + " · Eskişehir", F_SERIF_I, 9f, 12f, after = 3f)
                L.text(p.about, F_SERIF, 10.5f, 14.5f, after = 4f)
                L.text("Yol tarifi (Vişnelik Mahallesi merkez noktasından) › Google Haritalar", F_SANS, 8.5f, 11.5f, uri = ed.placeMapUrl, after = 8f)
            }
            if (ed.events.isNotEmpty()) {
                title(L, "Bu aralar Eskişehir'de", "e-etkinlik", 1)
                ed.events.forEach { e ->
                    L.text(e.title, F_SANS_B, 10.5f, 13.5f, keep = 1)
                    L.text(meta(e), F_SERIF_I, 8f, 10.5f)
                    e.paragraphs.firstOrNull()?.let { L.text(Text.truncateWords(it, 60), F_SERIF, 9.5f, 13f) }
                    linkLine(L, e.url, "Ayrıntı"); L.space(4f)
                }
            } else L.text("Etkinlik kaynaklarından bu sabah yeni duyuru alınamadı.", F_SERIF_I, 9f, 12f)
        }
        ed.coach?.let { c ->
            title(L, "Günün kişisel rehberi", "s-koc")
            L.text(c.title, F_SANS_B, 13f, 16f, after = 4f)
            L.text(c.text, F_SERIF, 11f, 15.5f, after = 6f)
            L.text("Sorum: " + c.question, F_SERIF_I, 11f, 15.5f, after = 10f)
            L.text("Not alanı:", F_SANS, 9f, 12f)
            repeat(5) { L.space(20f); L.cur() += Op.Line(ML, L.y, W - MR, L.y, 0.3f) }
        }
        ed.theme?.let { t ->
            title(L, "Haftanın konusu: ${t.name}" + if (t.day > 0) " · Gün ${t.day}/7" else "", "s-tema")
            if (t.plan.isNotEmpty()) {
                L.text("Haftanın planı (${t.weekStart} haftası)", F_SANS_B, 10f, 13f)
                t.plan.forEachIndexed { i, p -> L.text((if (i + 1 == t.day) "▶ " else "   ") + "${i + 1}. $p", if (i + 1 == t.day) F_SANS_B else F_SERIF, 9f, 12.5f) }
                L.space(6f)
            } else L.text("Hafta başlangıcı: ${t.weekStart}. Okuma sırası: ${t.related.joinToString(" → ")}", F_SERIF_I, 9f, 12f, after = 6f)
            val a = t.article
            if (a != null) item(L, a, idx++) else L.text("Bugünün bölümü alınamadı.", F_SERIF_I, 10f)
            if (t.sources.size > 1) { L.text("Bugünün kaynakları", F_SANS_B, 9f, 12f); t.sources.forEach { (n, u) -> L.text("$n › tr.wikipedia.org", F_SANS, 8f, 11f, uri = u) } }
        }
        if (ed.exercises.isNotEmpty()) {
            title(L, "Zihin egzersizleri", "s-egzersiz")
            for (ex in ed.exercises) {
                L.ensure(90f)
                L.anchor("x-${ex.title}", ex.title, 1)
                L.text(ex.title, F_SANS_B, 12.5f, 16f)
                L.text(ex.intro, F_SERIF_I, 9.5f, 13f, after = 4f)
                ex.lines.forEach { L.text(it, if (ex.title.startsWith("Hafıza")) F_SANS_B else F_SERIF, if (ex.title.startsWith("Hafıza")) 13f else 10.5f, if (ex.title.startsWith("Hafıza")) 19f else 15f) }
                ex.grid?.let { L.space(4f); L.grid(it) }
                if (ex.title.startsWith("Hafıza: 15")) { L.pageBreak(); L.text("Hafıza: hatırladığın kelimeleri yaz", F_SANS_B, 12f, 16f); repeat(8) { L.space(22f); L.cur() += Op.Line(ML, L.y, W - MR, L.y, 0.3f) }; L.space(6f) }
                else L.space(10f)
            }
            title(L, "Cevap anahtarı", "s-cevap")
            for (ex in ed.exercises) {
                L.text(ex.title, F_SANS_B, 10.5f, 14f)
                ex.answer.forEach { L.text(it, F_SERIF, 9.5f, 13f) }
                L.space(6f)
            }
        }
        title(L, "Eksikler ve kaynak raporu", "s-rapor")
        if (ed.gaps.isEmpty()) L.text("Bu baskıda bilinen bir eksik yok.", F_SERIF_I, 10f)
        ed.gaps.forEach { L.text("• $it", F_SERIF, 9.5f, 13f, indent = 0f, after = 2f) }
        L.space(8f)
        L.text("Kaynak durumu", F_SANS_B, 10.5f, 14f)
        ed.reports.sortedBy { it.ok }.forEach { r -> L.text(r.line(), F_SANS, 7.5f, 10f) }
        handwriting(L, ed)
    }

    // ---------------- belge ----------------
    fun render(ed: Edition, out: OutputStream, part: Part = Part.TUMU): Int {
        val doc = PdDocument()
        try {
            val fonts = fontFiles.map { f -> fontLoader(f).use { PdFont.load(doc, it, true) } }
            val date = LocalDate.parse(ed.date)
            // 1) içerik
            val C = Layout(fonts)
            content(C, ed, part)
            if (C.pages.last().isEmpty() && C.pages.size > 1) C.pages.removeAt(C.pages.size - 1)

            // 2) içindekiler (sayfa sayısını öğrenmek için iki kez dizilir)
            fun buildToc(offset: Int): Layout {
                val T = Layout(fonts)
                T.text("İçindekiler", F_SANS_B, 19f, 23f); T.rule(1.2f, 4f); T.space(4f)
                for (o in C.outline) {
                    val a = C.anchors[o.anchor] ?: continue
                    T.tocLine(o.title, (a.page + offset + 1).toString(), o.anchor, o.level)
                }
                return T
            }
            var toc = buildToc(2)
            val offset = 1 + toc.pages.size
            toc = buildToc(offset)

            // 3) kapak
            val K = Layout(fonts)
            K.space(70f)
            K.text("Benim Gazetem", F_SERIF_B, 30f, 36f, center = true)
            K.rule(1.5f, 6f)
            K.text(Text.fmtLongDate(date), F_SANS, 12f, 16f, center = true)
            K.text(ed.type.label + if (part != Part.TUMU) " · ${part.title}" else "", F_SANS_B, 13f, 18f, center = true, after = 24f)
            val stats = listOf("${ed.news.size} haber", "${ed.columns.size} köşe yazısı", "${ed.articles.size} makale")
            K.text(stats.joinToString("  ·  "), F_SERIF, 11f, 15f, center = true, after = 10f)
            if (ed.type == EditionType.SABAH && ed.theme != null) K.text("Haftanın konusu: ${ed.theme?.name}", F_SERIF_I, 11f, 15f, center = true)
            K.space(20f)
            if (part == Part.TUMU) K.text("Eksikler ve kaynak durumu içindekilerde (${ed.gaps.size} not).", F_SERIF_I, 8.5f, 12f, center = true)
            K.text("Yapay zekâ kullanılmadan RSS ve yayıncı sayfalarından derlenmiştir.", F_SERIF_I, 8.5f, 12f, center = true)
            K.text("Üretim: " + Text.fmtDateTime(ed.generatedAt), F_SERIF_I, 8.5f, 12f, center = true)

            val allPages = ArrayList<MutableList<Op>>()
            allPages += K.pages.first()
            allPages += toc.pages
            allPages += C.pages
            val pdPages = allPages.map { PdPage(PdRect(W, H)).also { doc.addPage(it) } }
            fun anchorTarget(name: String): Pair<PdPage, Float>? = C.anchors[name]?.let { pdPages[it.page + offset] to it.y }
            val header = "Benim Gazetem · ${Text.fmtLongDate(date)} · ${ed.type.label}"

            for ((pi, ops) in allPages.withIndex()) {
                val page = pdPages[pi]
                val annots = ArrayList<PdLink>()
                PdStream(doc, page).use { cs ->
                    fun txt(x: Float, y: Float, f: Int, size: Float, s: String) { cs.beginText(); cs.setFont(fonts[f], size); cs.newLineAtOffset(x, y); cs.showText(s); cs.endText() }
                    if (pi > 0) {
                        val hs = C.safe(F_SANS, header)
                        txt(ML, H - 18f, F_SANS, 7f, hs)
                        cs.setLineWidth(0.4f); cs.moveTo(ML, H - 22f); cs.lineTo(W - MR, H - 22f); cs.stroke()
                        val pn = (pi + 1).toString(); val pw = C.w(F_SANS, 8f, pn)
                        txt((W - pw) / 2, 14f, F_SANS, 8f, pn)
                    }
                    for (op in ops) when (op) {
                        is Op.Txt -> { cs.setNonStrokingColor(op.gray); txt(op.x, op.y, op.font, op.size, op.s); cs.setNonStrokingColor(0f) }
                        is Op.Line -> { cs.setStrokingColor(op.gray); cs.setLineWidth(op.w); cs.moveTo(op.x1, op.y1); cs.lineTo(op.x2, op.y2); cs.stroke(); cs.setStrokingColor(0f) }
                        is Op.Curve -> { cs.setStrokingColor(.57f); cs.setLineWidth(1.25f); cs.moveTo(op.x, op.y); cs.curveTo(op.x1, op.y1, op.x2, op.y2, op.x3, op.y3); cs.stroke(); cs.setStrokingColor(0f) }
                        is Op.Box -> { cs.setLineWidth(0.8f); cs.addRect(op.x, op.y, op.w, op.h); cs.stroke() }
                        is Op.Uri -> annots += PdLink().apply {
                            rectangle = PdRect(op.x, op.y, op.w, op.h)
                            borderStyle = PdBorder().apply { width = 0f }
                            action = PdUri().apply { uri = op.uri }
                        }
                        is Op.Go -> anchorTarget(op.anchor)?.let { (tp, ty) ->
                            annots += PdLink().apply {
                                rectangle = PdRect(op.x, op.y, op.w, op.h)
                                borderStyle = PdBorder().apply { width = 0f }
                                action = PdGoTo().apply { destination = PdDest().apply { setPage(tp); top = ty.toInt(); left = 0 } }
                            }
                        }
                    }
                }
                if (annots.isNotEmpty()) page.annotations = annots.map { it as PdAnnotation }
            }

            // yer imleri (Kobo'da içindekiler menüsü)
            val outline = PdOutline()
            var parent: PdOutlineItem? = null
            for (o in C.outline) {
                val (tp, ty) = anchorTarget(o.anchor) ?: continue
                val itm = PdOutlineItem().apply { title = o.title; destination = PdDest().apply { setPage(tp); top = ty.toInt(); left = 0 } }
                if (o.level == 0 || parent == null) { outline.addLast(itm); parent = itm } else parent.addLast(itm)
            }
            doc.documentCatalog.documentOutline = outline
            doc.documentInformation.title = "Benim Gazetem — ${ed.date} ${ed.type.label}" + if (part != Part.TUMU) " (${part.title})" else ""
            doc.documentInformation.author = "Benim Gazetem"
            doc.save(out)
            return allPages.size
        } finally {
            doc.close()
        }
    }
}
