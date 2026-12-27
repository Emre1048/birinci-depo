package tr.emre.gazetem.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import tr.emre.gazetem.core.*
import tr.emre.gazetem.core.Text as T
import androidx.compose.material3.Text
import tr.emre.gazetem.pdf.GazettePdf
import java.awt.Desktop
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

// ---------------- üretim ----------------
object Gen {
    val running = MutableStateFlow(false)
    val text = MutableStateFlow("")
    val version = MutableStateFlow(0)
    var notify: (String, String) -> Unit = { _, _ -> }

    @Synchronized
    fun run(repo: DeskRepo, type: EditionType): Long? {
        running.value = true
        try {
            val today = LocalDate.now(T.ZONE)
            val settings = repo.settings(Extras.weekStart(today).toString())
            val ed = Pipeline(settings, repo.history(), progress = { text.value = it }, courses = repo.courses).build(type, repo.sources())
            text.value = "PDF dizgisi"
            val pdf = GazettePdf { name -> GazettePdf::class.java.getResourceAsStream("/$name") ?: error("Yazı tipi yok: $name") }
            val label = if (type == EditionType.SABAH) "Sabah" else "Akşam"
            val base = "${ed.date} $label - Benim Gazetem"
            val dir = repo.outDir
            val files = ArrayList<File>(); var pages = 0
            val parts = if (repo.getBool("split", true)) GazettePdf.Part.values().toList() else listOf(GazettePdf.Part.TUMU)
            for (part in parts) {
                if (part == GazettePdf.Part.KOSE && ed.columns.isEmpty() || part == GazettePdf.Part.MAKALE && ed.articles.isEmpty() || part == GazettePdf.Part.HABER && ed.news.isEmpty()) continue
                val f = File(dir, if (part == GazettePdf.Part.TUMU) "$base.pdf" else "$base - ${part.fileTag}.pdf")
                if (f.exists()) continue // eski dosyalara dokunma
                val n = f.outputStream().use { pdf.render(ed, it, part) }
                if (part == GazettePdf.Part.TUMU) pages = n
                files += f
            }
            val id = repo.saveEdition(ed, pages, files.map { it.absolutePath })
            repo.markSeen(ed.news + ed.columns + ed.articles + listOfNotNull(ed.theme?.article), id)
            notify("${type.label} hazır", "${ed.news.size} haber · ${ed.columns.size} köşe · ${ed.articles.size} makale · $pages sayfa")
            text.value = "Hazır"
            return id
        } catch (e: Throwable) {
            text.value = "Hata: ${e.message}"; notify("Baskı üretilemedi", e.message ?: e.toString()); return null
        } finally { running.value = false; version.value++ }
    }

    /** Uygulama açıkken her dakika bakar; kaçırılan baskıyı da (bilgisayar kapalıydıysa) üretir. */
    fun scheduler(repo: DeskRepo, scope: CoroutineScope) = scope.launch(Dispatchers.IO) {
        while (isActive) {
            runCatching {
                val now = ZonedDateTime.now(T.ZONE)
                val eds = repo.editions(20)
                fun due(type: EditionType, hhmm: String, enabled: Boolean): Boolean {
                    if (!enabled) return false
                    val d = Pipeline.editionDate(type, now)
                    val t = runCatching { LocalTime.parse(hhmm.padStart(5, '0')) }.getOrDefault(LocalTime.of(6, 0))
                    if (now.isBefore(d.atTime(t).atZone(T.ZONE))) return false
                    if (type == EditionType.SABAH && d != now.toLocalDate()) return false
                    return eds.none { it.date == d.toString() && it.type == type }
                }
                if (!running.value) {
                    if (due(EditionType.SABAH, repo.get("morning", "06:00"), repo.getBool("autoMorning", true))) run(repo, EditionType.SABAH)
                    else if (due(EditionType.AKSAM, repo.get("evening", "19:00"), repo.getBool("autoEvening", true))) run(repo, EditionType.AKSAM)
                }
            }
            delay(60_000)
        }
    }
}

fun open(f: File) { runCatching { Desktop.getDesktop().open(f) } }
fun browse(u: String) { runCatching { Desktop.getDesktop().browse(java.net.URI(u)) } }

private val Paper = lightColorScheme(primary = Color(0xFF1F1F1F), onPrimary = Color.White, secondary = Color(0xFF5E5E5E),
    background = Color(0xFFFAF8F4), surface = Color(0xFFFAF8F4), surfaceVariant = Color(0xFFEFECE6), error = Color(0xFFA32D2D))

private fun trayIcon(): BitmapPainter {
    val img = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.color = java.awt.Color(0x1F, 0x1F, 0x1F); g.fillRoundRect(3, 4, 24, 24, 6, 6)
    g.color = java.awt.Color(0xFA, 0xF8, 0xF4); g.fillRect(7, 8, 16, 5); g.fillRect(7, 16, 7, 2); g.fillRect(7, 20, 7, 2); g.fillRect(16, 16, 7, 6)
    g.dispose(); return BitmapPainter(img.toComposeImageBitmap())
}

fun main() = application {
    val repo = remember { DeskRepo(File(System.getProperty("user.home"), ".benimgazetem")) }
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(true) }
    val tray = rememberTrayState()
    val icon = remember { trayIcon() }
    LaunchedEffect(Unit) {
        Gen.notify = { t, m -> tray.sendNotification(Notification(t, m, Notification.Type.Info)) }
        Gen.scheduler(repo, this)
    }
    Tray(state = tray, icon = icon, tooltip = "Benim Gazetem", onAction = { visible = true }, menu = {
        Item("Aç", onClick = { visible = true })
        Item("Sabah baskısını üret", onClick = { scope.launch(Dispatchers.IO) { Gen.run(repo, EditionType.SABAH) } })
        Item("Akşam ekini üret", onClick = { scope.launch(Dispatchers.IO) { Gen.run(repo, EditionType.AKSAM) } })
        Item("Klasörü aç", onClick = { open(repo.outDir) })
        Separator()
        Item("Çıkış", onClick = ::exitApplication)
    })
    Window(onCloseRequest = { visible = false }, visible = visible, title = "Benim Gazetem", icon = icon,
        state = rememberWindowState(size = DpSize(1000.dp, 760.dp))) {
        MaterialTheme(colorScheme = Paper) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Root(repo, scope) } }
    }
}

private enum class Tab(val label: String) { BUGUN("Bugün"), ARSIV("Arşiv"), KAYNAK("Kaynaklar"), YAZAR("Köşe yazarları"), BUL("Kaynak bul"), AYAR("Ayarlar") }

@Composable
private fun Root(repo: DeskRepo, scope: CoroutineScope) {
    var tab by remember { mutableStateOf(Tab.BUGUN) }
    Row(Modifier.fillMaxSize()) {
        NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
            Spacer(Modifier.height(12.dp))
            Tab.values().forEach { t ->
                NavigationRailItem(selected = tab == t, onClick = { tab = t }, label = { Text(t.label, fontSize = 11.sp) }, icon = {
                    Icon(when (t) { Tab.BUGUN -> Icons.Default.Home; Tab.ARSIV -> Icons.Default.DateRange; Tab.KAYNAK -> Icons.Default.List; Tab.YAZAR -> Icons.Default.Star; Tab.BUL -> Icons.Default.Search; Tab.AYAR -> Icons.Default.Settings }, null)
                })
            }
        }
        Box(Modifier.weight(1f).padding(24.dp)) {
            when (tab) {
                Tab.BUGUN -> Today(repo, scope)
                Tab.ARSIV -> Archive(repo)
                Tab.KAYNAK -> SourcesTab(repo, scope)
                Tab.YAZAR -> Writers(repo, scope)
                Tab.BUL -> Discover(repo, scope)
                Tab.AYAR -> SettingsTab(repo, scope)
            }
        }
    }
}

@Composable private fun H1(s: String) = Text(s, fontFamily = FontFamily.Serif, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
@Composable private fun Sub(s: String) = Text(s, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
@Composable private fun Pill(text: String, ok: Boolean) {
    Surface(color = if (ok) Color(0xFFEAF3DE) else Color(0xFFFCEBEB), shape = RoundedCornerShape(8.dp)) {
        Text(text, color = if (ok) Color(0xFF27500A) else Color(0xFF791F1F), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
private fun <T> load(key: Any?, block: () -> T): T? {
    val v by Gen.version.collectAsState()
    var x by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(key, v) { x = withContext(Dispatchers.IO) { block() } }
    return x
}

// ---------------- Bugün ----------------
@Composable
private fun Today(repo: DeskRepo, scope: CoroutineScope) {
    val running by Gen.running.collectAsState()
    val text by Gen.text.collectAsState()
    val eds = load("e") { repo.editions(30) } ?: emptyList()
    val runs = load("r") { repo.latestRuns() } ?: emptyMap()
    val today = LocalDate.now(T.ZONE).toString()
    Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = 720.dp)) {
        Row(verticalAlignment = Alignment.Bottom) { H1("Benim Gazetem"); Spacer(Modifier.weight(1f)); Sub(T.fmtLongDate(LocalDate.now(T.ZONE))) }
        HorizontalDivider(thickness = 1.5.dp, color = Color(0xFF1F1F1F))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (type in EditionType.values()) {
                val e = eds.firstOrNull { it.date == today && it.type == type }
                Card(Modifier.weight(1f).clickable(enabled = e != null) { e?.files?.firstOrNull()?.let { open(File(it)) } }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(14.dp)) {
                        Sub(if (type == EditionType.SABAH) "Sabah ${repo.get("morning", "06:00")}" else "Akşam ${repo.get("evening", "19:00")}")
                        Text(if (e != null) "${e.news} haber · ${e.pages} s." else "Bekliyor", fontWeight = FontWeight.Medium, fontSize = 17.sp)
                        Sub(if (e != null) "Hazır · açmak için tıkla" else "Uygulama açıkken saatinde üretilir")
                    }
                }
            }
        }
        if (running) { Spacer(Modifier.height(12.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()); Sub(text) }
        val last = eds.firstOrNull()
        if (last != null) {
            Text("Son baskı · ${last.date} ${if (last.type == EditionType.SABAH) "Sabah" else "Akşam"}", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { last.files.forEach { f -> OutlinedButton({ open(File(f)) }) { Text(File(f).nameWithoutExtension.substringAfterLast(" - ").let { if (it == "Benim Gazetem") "Tam baskı" else it }) } } }
            Sub("${last.news} haber · ${last.columns} köşe yazısı · ${last.articles} makale · ${last.pages} sayfa")
            if (last.gaps.isNotEmpty()) { Text("Eksikler", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp)); last.gaps.forEach { Text("• $it", fontSize = 13.sp) } }
        }
        val fails = runs.values.count { !it.ok }
        if (fails > 0) Text("$fails kaynak son denemede hata verdi (Kaynaklar sekmesi).", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ scope.launch(Dispatchers.IO) { Gen.run(repo, EditionType.SABAH) } }, enabled = !running) { Text("Sabah üret") }
            Button({ scope.launch(Dispatchers.IO) { Gen.run(repo, EditionType.AKSAM) } }, enabled = !running) { Text("Akşam üret") }
            OutlinedButton({ open(repo.outDir) }) { Text("Klasörü aç") }
        }
        Sub("Pencereyi kapatınca uygulama menü çubuğunda / sistem tepsisinde çalışmaya devam eder; baskılar saatinde üretilir ve bildirim gelir.")
    }
}

// ---------------- Arşiv ----------------
@Composable
private fun Archive(repo: DeskRepo) {
    val eds = load("a") { repo.editions() } ?: emptyList()
    var report by remember { mutableStateOf<EditionRow?>(null) }
    LazyColumn(Modifier.widthIn(max = 760.dp)) {
        item { H1("Arşiv") }
        if (eds.isEmpty()) item { Sub("Henüz baskı yok.") }
        items(eds, key = { it.id }) { e ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { e.files.firstOrNull()?.let { open(File(it)) } }) {
                    Text("${e.date} · ${if (e.type == EditionType.SABAH) "Sabah" else "Akşam"}", fontWeight = FontWeight.Medium)
                    Sub("${e.news} haber · ${e.columns} köşe · ${e.articles} makale · ${e.pages} sayfa")
                }
                e.files.drop(1).forEach { f -> TextButton({ open(File(f)) }) { Text(File(f).nameWithoutExtension.substringAfterLast(" - "), fontSize = 12.sp) } }
                IconButton({ report = e }) { Icon(Icons.Default.Info, "Rapor") }
            }
            HorizontalDivider()
        }
    }
    report?.let { e ->
        val runs = load(e.id) { repo.runsFor(e.id) } ?: emptyList()
        AlertDialog({ report = null }, confirmButton = { TextButton({ report = null }) { Text("Kapat") } }, title = { Text("Baskı raporu") }, text = {
            LazyColumn(Modifier.heightIn(max = 500.dp)) {
                items(e.gaps) { Text("• $it", fontSize = 13.sp) }
                items(runs) { r -> Text(r.line(), fontSize = 12.sp, color = if (r.ok) Color.Unspecified else MaterialTheme.colorScheme.error) }
            }
        })
    }
}

// ---------------- Kaynaklar ----------------
@Composable
private fun SourcesTab(repo: DeskRepo, scope: CoroutineScope) {
    var reload by remember { mutableStateOf(0) }
    val sources = load(reload) { repo.sources() } ?: emptyList()
    val runs = load("r$reload") { repo.latestRuns() } ?: emptyMap()
    var filter by remember { mutableStateOf(Kind.HABER) }
    var editing by remember { mutableStateOf<Source?>(null) }
    var testing by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 820.dp)) {
        H1("Kaynaklar")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Kind.values().forEach { k -> FilterChip(filter == k, { filter = k }, { Text(k.label) }) } }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({ editing = Source("yeni-" + System.currentTimeMillis(), "", filter, if (filter == Kind.HABER) "Türkiye" else filter.label, SrcType.RSS, "https://") }) { Text("Kaynak ekle") }
            OutlinedButton({
                scope.launch(Dispatchers.IO) {
                    val list = sources.filter { it.enabled && it.kind == filter }
                    var n = 0
                    val res = Fetcher(maxPagesPerSource = 2).fetchAll(list.filter { it.type != SrcType.WIKI }) { n++; testing = "Test: $n/${list.size}" }.map { it.report }
                    repo.saveRuns(0, res); testing = ""; reload++
                }
            }, enabled = testing.isEmpty()) { Text("Bunları test et") }
            if (testing.isNotEmpty()) Sub(testing)
        }
        LazyColumn {
            items(sources.filter { it.kind == filter }, key = { it.id }) { s ->
                val r = runs[s.id]
                Row(Modifier.fillMaxWidth().clickable { editing = s }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium, color = if (s.enabled) Color.Unspecified else MaterialTheme.colorScheme.secondary)
                        Sub("${s.type} · ${s.category} · ${s.url}" + (r?.let { " · " + if (it.ok) "${it.items} öğe" else (it.error ?: "hata") } ?: ""))
                    }
                    when { !s.enabled -> Pill("Kapalı", false); r == null -> {}; r.ok -> Pill("Çalışıyor", true); else -> Pill(if (r.robotsBlocked) "robots" else "Hata", false) }
                }
                HorizontalDivider()
            }
        }
    }
    editing?.let { s -> SourceEditor(s, { editing = null }, { n -> repo.upsert(n); editing = null; reload++ }, { repo.delete(s.id); editing = null; reload++ }) }
}

@Composable
private fun SourceEditor(s: Source, onDismiss: () -> Unit, onSave: (Source) -> Unit, onDelete: () -> Unit) {
    var name by remember { mutableStateOf(s.name) }; var url by remember { mutableStateOf(s.url) }; var cat by remember { mutableStateOf(s.category) }
    var author by remember { mutableStateOf(s.author) }; var pattern by remember { mutableStateOf(s.linkPattern) }; var extra by remember { mutableStateOf(s.extra) }
    var type by remember { mutableStateOf(s.type) }; var kind by remember { mutableStateOf(s.kind) }; var full by remember { mutableStateOf(s.fullText) }; var en by remember { mutableStateOf(s.enabled) }
    AlertDialog(onDismiss, confirmButton = { TextButton({ onSave(s.copy(name = name.ifBlank { T.host(url) }, url = url.trim(), category = cat, author = author, linkPattern = pattern, extra = extra, type = type, kind = kind, fullText = full, enabled = en)) }) { Text("Kaydet") } },
        dismissButton = { TextButton(onDelete) { Text("Sil", color = MaterialTheme.colorScheme.error) } }, title = { Text("Kaynak") }, text = {
            Column(Modifier.width(520.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Ad") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, label = { Text("Adres") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { SrcType.values().forEach { t -> FilterChip(type == t, { type = t }, { Text(t.name) }) } }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { Kind.values().forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k.label) }) } }
                if (kind == Kind.HABER) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { DefaultSources.NEWS_CATEGORIES.forEach { c -> FilterChip(cat == c, { cat = c }, { Text(c) }) } }
                else OutlinedTextField(cat, { cat = it }, label = { Text("Kategori") }, modifier = Modifier.fillMaxWidth())
                if (kind == Kind.KOSE) OutlinedTextField(author, { author = it }, label = { Text("Yazar") }, modifier = Modifier.fillMaxWidth())
                if (type == SrcType.HTML) OutlinedTextField(pattern, { pattern = it }, label = { Text("Bağlantı deseni (regex)") }, modifier = Modifier.fillMaxWidth())
                if (type == SrcType.WIKI) OutlinedTextField(extra, { extra = it }, label = { Text("Madde başlıkları (| ile)") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(full, { full = it }); Spacer(Modifier.width(8.dp)); Text("Tam metin / sayfadan metin al") }
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(en, { en = it }); Spacer(Modifier.width(8.dp)); Text("Etkin") }
            }
        })
}

// ---------------- Köşe yazarları ----------------
@Composable
private fun Writers(repo: DeskRepo, scope: CoroutineScope) {
    val list = remember { mutableStateListOf<Columnists.Columnist>() }
    val favs = remember { mutableStateMapOf<String, String>() }
    var q by remember { mutableStateOf("") }
    var paper by remember { mutableStateOf<String?>("★") }
    var busy by remember { mutableStateOf("") }
    fun loadFavs() { favs.clear(); repo.sources().filter { it.kind == Kind.KOSE }.forEach { favs[T.urlKey(it.url)] = "" } }
    fun refresh() = scope.launch(Dispatchers.IO) {
        busy = "Gazetelerin yazar sayfaları taranıyor…"
        val all = Columnists.scanAll { busy = "Tarandı: ${it.paper.name} (${it.columnists.size})" }.flatMap { it.columnists }
        repo.saveColumnists(all); val l = repo.columnists(); list.clear(); list += l; loadFavs(); busy = ""
    }
    LaunchedEffect(Unit) { val l = withContext(Dispatchers.IO) { repo.columnists() }; list += l; withContext(Dispatchers.IO) { loadFavs() }; if (l.isEmpty()) refresh() }
    fun toggle(c: Columnists.Columnist) {
        val k = T.urlKey(c.page)
        if (k in favs) { scope.launch(Dispatchers.IO) { repo.deleteSourceByUrl(c.page); favs.remove(k) }; return }
        favs[k] = "deneniyor…"
        scope.launch(Dispatchers.IO) {
            val res = runCatching { Columnists.resolve(c) }.getOrNull()
            if (res != null) { repo.upsert(res.first); favs[k] = if (res.second.ok) "son yazı: ${res.second.samples.firstOrNull() ?: ""}" else "eklendi ama: ${res.second.summary()}" } else favs[k] = "eklenemedi"
        }
    }
    val papers = list.map { it.paper }.distinct()
    Column(Modifier.widthIn(max = 820.dp)) {
        H1("Köşe yazarları"); Sub("${list.size} yazar · ${papers.size} gazete · ${favs.size} favori · yalnız ★ olanlar baskıda çekilir")
        OutlinedTextField(q, { q = it }, label = { Text("Yazar ya da gazete ara") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(paper == "★", { paper = "★" }, { Text("★ Favoriler") }); FilterChip(paper == null, { paper = null }, { Text("Tümü") })
            papers.forEach { p -> FilterChip(paper == p, { paper = p }, { Text(p) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { OutlinedButton({ refresh() }, enabled = busy.isEmpty()) { Text("Listeyi yenile") }; Spacer(Modifier.width(10.dp)); Sub(busy) }
        val favSources = load(favs.size) { repo.sources().filter { it.kind == Kind.KOSE } } ?: emptyList()
        LazyColumn {
            if (paper == "★") items(favSources.filter { s -> list.none { T.urlKey(it.page) == T.urlKey(s.url) } }, key = { "x" + it.id }) { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(s.author.ifBlank { s.name }, fontWeight = FontWeight.Medium); Sub(s.name.substringAfter(" · ") + " · elle tanımlı") }
                    IconButton({ scope.launch(Dispatchers.IO) { repo.delete(s.id); loadFavs() } }) { Icon(Icons.Default.Star, null, tint = Color(0xFFBA7517)) }
                }
            }
            items(list.filter { c -> (paper == null || (paper == "★" && T.urlKey(c.page) in favs) || c.paper == paper) && (q.isBlank() || T.asciiFold(c.name + " " + c.paper).contains(T.asciiFold(q.trim()))) }, key = { it.page }) { c ->
                val k = T.urlKey(c.page)
                Row(Modifier.fillMaxWidth().clickable { toggle(c) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(c.name, fontWeight = FontWeight.Medium); Sub(c.paper + (favs[k]?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")) }
                    IconButton({ toggle(c) }) { Icon(Icons.Default.Star, null, tint = if (k in favs) Color(0xFFBA7517) else Color(0xFFB3B3B3)) }
                }
                HorizontalDivider()
            }
        }
    }
}

// ---------------- Kaynak bul ----------------
@Composable
private fun Discover(repo: DeskRepo, scope: CoroutineScope) {
    var site by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    val results = remember { mutableStateListOf<Discovery.Candidate>() }
    val sites = remember { mutableStateListOf<String>() }
    val selected = remember { mutableStateListOf<String>() }
    var info by remember { mutableStateOf("") }
    fun key(c: Discovery.Candidate) = c.entry.url + "|" + c.entry.kind + "|" + c.entry.type + "|" + c.entry.pattern
    fun scan(u: String) = scope.launch(Dispatchers.IO) {
        busy = "Taranıyor: ${T.host(u)}"
        val f = runCatching { Discovery.fromSite(u) }.getOrDefault(emptyList()); val ks = results.map { key(it) }.toSet()
        results += f.filter { key(it) !in ks }; busy = ""; if (f.none { it.probe?.ok == true }) info = "${T.host(u)}: kullanılabilir RSS ya da yazı bağlantısı yok."
    }
    fun search() = scope.launch(Dispatchers.IO) {
        results.clear(); sites.clear(); selected.clear(); info = ""
        if (site) { scan(q); return@launch }
        val es = Discovery.search(q)
        if (es.isNotEmpty()) results += Discovery.probeAll(es) { busy = "Test: $it/${es.size}" }.sortedByDescending { it.probe?.fresh == true }
        busy = "Vikipedi"; runCatching { Discovery.wikiCandidate(q) }.getOrNull()?.let { results += it }
        sites += runCatching { Discovery.topicSites(q) }.getOrDefault(emptyList()); busy = ""
        if (results.isEmpty() && sites.isEmpty()) info = "Katalogda bu konu yok; bildiğin bir siteyi “Site adresinden” ile tara."
    }
    val have = load(results.size) { repo.sources().map { T.urlKey(it.url) + it.kind }.toSet() } ?: emptySet()
    Column(Modifier.widthIn(max = 820.dp)) {
        H1("Kaynak bul")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { FilterChip(!site, { site = false }, { Text("Konuya göre") }); FilterChip(site, { site = true }, { Text("Site adresinden") }) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, singleLine = true, label = { Text(if (site) "Site adresi" else "Konu") }, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp)); Button({ search() }, enabled = q.isNotBlank() && busy.isEmpty()) { Text("Ara") }
        }
        if (busy.isNotEmpty()) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp)); Sub(busy) }
        if (info.isNotEmpty()) Sub(info)
        LazyColumn(Modifier.weight(1f)) {
            items(results, key = { key(it) }) { c ->
                val p = c.probe; val k = key(c); val added = (T.urlKey(c.entry.url) + c.entry.kind) in have && c.entry.type != SrcType.WIKI
                val ok = p?.ok == true && !added
                Row(Modifier.fillMaxWidth().clickable(enabled = ok) { if (k in selected) selected.remove(k) else selected.add(k) }.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                    val onC: ((Boolean) -> Unit)? = if (ok) ({ v: Boolean -> if (v) selected.add(k) else selected.remove(k); Unit }) else null
                    Checkbox(k in selected || added, onC, enabled = ok)
                    Column(Modifier.weight(1f)) {
                        Text(c.entry.name, fontWeight = FontWeight.Medium)
                        Sub("${c.entry.type} · ${c.entry.kind.label} · ${c.entry.category} · ${p?.summary() ?: ""}")
                        if (c.note.isNotEmpty()) Sub(c.note)
                        p?.samples?.firstOrNull()?.let { Text("“$it”", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    when { added -> Pill("Ekli", true); p == null -> {}; !p.ok -> Pill(if (p.robotsBlocked) "robots" else "Hata", false); p.fresh || p.lastPublished == null -> Pill("Taze", true); else -> Pill("Durgun", false) }
                }
                HorizontalDivider()
            }
            if (sites.isNotEmpty()) {
                item { Text("Konuyla ilgili siteler (Vikipedi dış bağlantıları)", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp)) }
                items(sites, key = { "s$it" }) { u -> Row(verticalAlignment = Alignment.CenterVertically) { Text(T.host(u), Modifier.weight(1f)); TextButton({ scan(u) }, enabled = busy.isEmpty()) { Text("Tara") } } }
            }
        }
        Button({ scope.launch(Dispatchers.IO) { results.filter { key(it) in selected }.forEach { repo.upsert(Discovery.toSource(it.entry)) }; selected.clear(); info = "Eklendi." } },
            enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Seçilenleri kaynaklara ekle (${selected.size})") }
    }
}

// ---------------- Ayarlar ----------------
@Composable
private fun SettingsTab(repo: DeskRepo, scope: CoroutineScope) {
    val today = remember { LocalDate.now(T.ZONE) }
    val week = remember { Extras.weekStart(today).toString() }
    var morning by remember { mutableStateOf(repo.get("morning", "06:00")) }
    var evening by remember { mutableStateOf(repo.get("evening", "19:00")) }
    var autoM by remember { mutableStateOf(repo.getBool("autoMorning", true)) }
    var autoE by remember { mutableStateOf(repo.getBool("autoEvening", true)) }
    var split by remember { mutableStateOf(repo.getBool("split", true)) }
    var target by remember { mutableStateOf(repo.getInt("targetNews", 60).toString()) }
    var out by remember { mutableStateOf(repo.outDir.absolutePath) }
    val cur = remember { repo.theme(week) }
    var tName by remember { mutableStateOf(cur?.first ?: "") }
    var tTitles by remember { mutableStateOf(cur?.second?.joinToString(" | ") ?: "") }
    var saved by remember { mutableStateOf(false) }
    var course by remember { mutableStateOf<Weekly.Course?>(null) }
    var cbusy by remember { mutableStateOf(false) }
    fun def() = Extras.themeFor(today, if (tName.isBlank()) null else tName.trim() to tTitles.split('|').map { it.trim() }.filter { it.isNotEmpty() })
    LaunchedEffect(tName, tTitles) { course = withContext(Dispatchers.IO) { repo.courses.get(Pipeline().courseKey(def(), today))?.let { Weekly.deserialize(it) } } }
    Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = 720.dp)) {
        H1("Ayarlar")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(morning, { morning = it; saved = false }, label = { Text("Sabah") }, modifier = Modifier.weight(1f))
            OutlinedTextField(evening, { evening = it; saved = false }, label = { Text("Akşam") }, modifier = Modifier.weight(1f))
            OutlinedTextField(target, { target = it.filter(Char::isDigit); saved = false }, label = { Text("Hedef haber") }, modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(autoM, { autoM = it; saved = false }); Text(" Sabahı otomatik üret   "); Switch(autoE, { autoE = it; saved = false }); Text(" Akşamı otomatik üret   "); Switch(split, { split = it; saved = false }); Text(" Ayrı PDF'ler") }
        Text("Kayıt klasörü", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
        Sub("Google Drive masaüstü uygulamasının klasörünü seçersen (ör. Google Drive/Rakuten Kobo/Benim Gazetem) PDF'ler Drive'a kendiliğinden gider.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(out, { out = it; saved = false }, modifier = Modifier.weight(1f), singleLine = true)
            Spacer(Modifier.width(8.dp))
            OutlinedButton({
                val ch = javax.swing.JFileChooser(out).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Kayıt klasörü" }
                if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) { out = ch.selectedFile.absolutePath; saved = false }
            }) { Text("Seç…") }
        }
        Text("Haftanın konusu ($week haftası)", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
        OutlinedTextField(tName, { tName = it; saved = false }, label = { Text("Konu (boşsa sıradaki: ${Extras.themeFor(today, null).name})") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(tTitles, { tTitles = it; saved = false }, label = { Text("Vikipedi maddeleri (| ile; boşsa konu ve ilgili maddeler)") }, modifier = Modifier.fillMaxWidth())
        Card(Modifier.fillMaxWidth().padding(top = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(12.dp)) {
                val c = course
                Text(if (c != null) "${c.theme} · ${c.parts.sumOf { it.words }} kelime" else "${def().name} · bu hafta henüz derlenmedi", fontWeight = FontWeight.Medium)
                c?.parts?.forEach { p -> Text("${p.day}. ${p.title} · ${p.words}" + if (p.day == today.dayOfWeek.value) "  ← bugün" else "", fontSize = 13.sp, fontWeight = if (p.day == today.dayOfWeek.value) FontWeight.Medium else FontWeight.Normal) }
                OutlinedButton({
                    cbusy = true
                    scope.launch(Dispatchers.IO) {
                        val k = Pipeline().courseKey(def(), today); repo.dropCourse(k)
                        course = runCatching { Weekly.build(def().name, def().titles) }.getOrNull()?.also { repo.courses.put(k, Weekly.serialize(it)) }; cbusy = false
                    }
                }, enabled = !cbusy) { Text(if (cbusy) "Derleniyor…" else if (course == null) "Şimdi derle" else "Yeniden derle") }
            }
        }
        Spacer(Modifier.height(14.dp))
        Button({
            repo.set("morning", morning.trim()); repo.set("evening", evening.trim()); repo.setBool("autoMorning", autoM); repo.setBool("autoEvening", autoE); repo.setBool("split", split)
            target.toIntOrNull()?.let { repo.set("targetNews", it.coerceIn(10, 150).toString()) }; repo.set("outDir", out.trim())
            repo.setTheme(week, tName, tTitles.split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("|")); saved = true
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "Kaydedildi" else "Kaydet") }
        Sub("Veriler: ${repo.home.absolutePath} · yapay zekâ kullanmaz; robots.txt ve yayıncı engellerine uyar.")
    }
}
