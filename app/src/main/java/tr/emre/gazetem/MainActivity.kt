package tr.emre.gazetem

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tr.emre.gazetem.core.*
import tr.emre.gazetem.core.Text as T
import androidx.compose.material3.Text
import androidx.compose.foundation.horizontalScroll
import tr.emre.gazetem.data.EditionRow
import tr.emre.gazetem.data.Repo
import tr.emre.gazetem.work.Drive
import tr.emre.gazetem.work.Generator
import tr.emre.gazetem.work.Progress
import tr.emre.gazetem.work.Scheduler
import java.io.File
import java.time.LocalDate

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Generator.channels(this)
        runCatching { Scheduler.scheduleAll(this) }
    }
}

private val Paper = lightColorScheme(
    primary = Color(0xFF1F1F1F), onPrimary = Color.White, secondary = Color(0xFF5E5E5E),
    background = Color(0xFFFAF8F4), surface = Color(0xFFFAF8F4), surfaceVariant = Color(0xFFEFECE6),
    primaryContainer = Color(0xFFE9E5DD), onPrimaryContainer = Color(0xFF1F1F1F), error = Color(0xFFA32D2D),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = Paper) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Root() } } }
    }
}

private enum class Tab(val label: String) { BUGUN("Bugün"), ARSIV("Arşiv"), KAYNAK("Kaynaklar"), AYAR("Ayarlar") }

@Composable
private fun Root() {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(Tab.BUGUN) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS) }
    Scaffold(bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
            Tab.values().forEach { t ->
                NavigationBarItem(selected = tab == t, onClick = { tab = t }, label = { Text(t.label) }, icon = {
                    Icon(when (t) { Tab.BUGUN -> Icons.Default.Home; Tab.ARSIV -> Icons.Default.DateRange; Tab.KAYNAK -> Icons.Default.List; Tab.AYAR -> Icons.Default.Settings }, null)
                })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                Tab.BUGUN -> TodayScreen { tab = Tab.KAYNAK }
                Tab.ARSIV -> ArchiveScreen()
                Tab.KAYNAK -> SourcesScreen()
                Tab.AYAR -> SettingsScreen()
            }
        }
    }
}

// ---------------- ortak ----------------
@Composable
private fun <T> loadState(key: Any?, block: suspend () -> T): T? {
    val version by Progress.version.collectAsState()
    var v by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(key, version) { v = withContext(Dispatchers.IO) { block() } }
    return v
}

private fun openPdf(ctx: Context, path: String) {
    val f = File(path); if (!f.exists()) return
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(i, "PDF'i aç")) }
}

private fun sharePdf(ctx: Context, path: String) {
    val f = File(path); if (!f.exists()) return
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(i, "Paylaş / Drive'a kaydet")) }
}

@Composable
private fun SectionTitle(s: String) = Text(s, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))

@Composable
private fun Pill(text: String, ok: Boolean) {
    val bg = if (ok) Color(0xFFEAF3DE) else Color(0xFFFCEBEB); val fg = if (ok) Color(0xFF27500A) else Color(0xFF791F1F)
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) { Text(text, color = fg, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) }
}

// ---------------- Bugün ----------------
@Composable
private fun TodayScreen(goSources: () -> Unit) {
    val ctx = LocalContext.current
    val running by Progress.running.collectAsState()
    val ptext by Progress.text.collectAsState()
    val err by Progress.lastError.collectAsState()
    val editions = loadState("ed") { Repo.get(ctx).editions(20) } ?: emptyList()
    val runs = loadState("runs") { Repo.get(ctx).latestRuns() } ?: emptyMap()
    val repo = remember { Repo.get(ctx) }
    val today = LocalDate.now(T.ZONE).toString()
    val morning = editions.firstOrNull { it.date == today && it.type == EditionType.SABAH }
    val evening = editions.firstOrNull { it.date == today && it.type == EditionType.AKSAM }
    val last = editions.firstOrNull()
    val failing = runs.values.count { !it.first.ok }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Benim Gazetem", fontFamily = FontFamily.Serif, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(T.fmtLongDate(LocalDate.now(T.ZONE)).substringBeforeLast(' '), fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), thickness = 1.5.dp, color = Color(0xFF1F1F1F))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EditionCard("Sabah ${repo.morningTime()}", morning, Modifier.weight(1f))
            EditionCard("Akşam ${repo.eveningTime()}", evening, Modifier.weight(1f))
        }
        if (running) {
            Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Hazırlanıyor", fontWeight = FontWeight.Medium); Text(ptext, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        }
        err?.let { Text("Son hata: $it", color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        if (last != null) {
            SectionTitle("Son baskı · ${if (last.type == EditionType.SABAH) "Sabah" else "Akşam"} ${last.date}")
            Row2("Haberler", "${last.news}"); Row2("Köşe yazıları", "${last.columns}"); Row2("Makaleler", "${last.articles}"); Row2("Sayfa", "${last.pages}")
            if (last.drive.isNotBlank()) Row2("Drive", last.drive)
            if (last.gaps.isNotEmpty()) {
                var open by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp)) { Text("Eksikler (${last.gaps.size})", Modifier.weight(1f)); Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null) }
                if (open) last.gaps.forEach { Text("• $it", fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp)) }
            }
        }
        if (failing > 0) Row(Modifier.fillMaxWidth().clickable { goSources() }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(8.dp))
            Text("$failing kaynak son denemede hata verdi", color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f)); Icon(Icons.Default.KeyboardArrowRight, null)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { last?.files?.firstOrNull()?.let { openPdf(ctx, it) } }, enabled = last != null, modifier = Modifier.weight(1f)) { Text("PDF'i aç") }
            OutlinedButton(onClick = { last?.files?.firstOrNull()?.let { sharePdf(ctx, it) } }, enabled = last != null, modifier = Modifier.weight(1f)) { Text("Paylaş") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { Scheduler.enqueue(ctx, EditionType.SABAH, true) }, enabled = !running, modifier = Modifier.weight(1f)) { Text("Sabah üret") }
            Button(onClick = { Scheduler.enqueue(ctx, EditionType.AKSAM, true) }, enabled = !running, modifier = Modifier.weight(1f)) { Text("Akşam üret") }
        }
        Text("Akşam eki gece yarısından sonra üretilirse bir önceki günün gelişmelerini getirir.", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Row2(a: String, b: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text(a, Modifier.weight(1f)); Text(b, color = MaterialTheme.colorScheme.secondary) }

@Composable
private fun EditionCard(title: String, e: EditionRow?, modifier: Modifier) {
    val ctx = LocalContext.current
    Card(modifier.clickable(enabled = e != null) { e?.files?.firstOrNull()?.let { openPdf(ctx, it) } }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
            if (e != null) {
                Text("${e.news} haber · ${e.pages} s.", fontWeight = FontWeight.Medium, fontSize = 16.sp)
                Text(if (e.drive.startsWith("Drive'a")) "Hazır · Drive'da" else "Hazır", fontSize = 12.sp, color = Color(0xFF3B6D11))
            } else {
                Text("Bekliyor", fontWeight = FontWeight.Medium, fontSize = 16.sp)
                Text("Henüz üretilmedi", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

// ---------------- Arşiv ----------------
@Composable
private fun ArchiveScreen() {
    val ctx = LocalContext.current
    val editions = loadState("arsiv") { Repo.get(ctx).editions() } ?: emptyList()
    var report by remember { mutableStateOf<EditionRow?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item { Text("Arşiv", fontFamily = FontFamily.Serif, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 14.dp)) }
        if (editions.isEmpty()) item { Text("Henüz baskı yok. Bugün sekmesinden ilk baskıyı üretebilirsin.", color = MaterialTheme.colorScheme.secondary) }
        items(editions, key = { it.id }) { e ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { e.files.firstOrNull()?.let { openPdf(ctx, it) } }) {
                        Text("${e.date} · ${if (e.type == EditionType.SABAH) "Sabah" else "Akşam"}", fontWeight = FontWeight.Medium)
                        Text("${e.news} haber · ${e.columns} köşe · ${e.articles} makale · ${e.pages} sayfa", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                    }
                    IconButton(onClick = { report = e }) { Icon(Icons.Default.Info, "Rapor") }
                    IconButton(onClick = { e.files.firstOrNull()?.let { sharePdf(ctx, it) } }) { Icon(Icons.Default.Share, "Paylaş") }
                }
                if (e.files.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    e.files.drop(1).forEach { f ->
                        AssistChip(onClick = { openPdf(ctx, f) }, label = { Text(File(f).nameWithoutExtension.substringAfterLast(" - "), fontSize = 12.sp) })
                    }
                }
                HorizontalDivider(Modifier.padding(top = 6.dp))
            }
        }
    }
    report?.let { e ->
        val runs = loadState(e.id) { Repo.get(ctx).runsFor(e.id) } ?: emptyList()
        AlertDialog(onDismissRequest = { report = null }, confirmButton = { TextButton({ report = null }) { Text("Kapat") } },
            title = { Text("Baskı raporu") }, text = {
                LazyColumn(Modifier.heightIn(max = 480.dp)) {
                    if (e.gaps.isNotEmpty()) item { Text("Eksikler", fontWeight = FontWeight.Medium) }
                    items(e.gaps) { Text("• $it", fontSize = 13.sp) }
                    item { Text("Kaynaklar", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp)) }
                    items(runs) { r -> Text(r.line(), fontSize = 12.sp, color = if (r.ok) Color.Unspecified else MaterialTheme.colorScheme.error) }
                }
            })
    }
}

// ---------------- Kaynaklar ----------------
@Composable
private fun SourcesScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { Repo.get(ctx) }
    var reload by remember { mutableStateOf(0) }
    val sources = loadState(reload) { repo.sources() } ?: emptyList()
    val runs = loadState("r$reload") { repo.latestRuns() } ?: emptyMap()
    var filter by remember { mutableStateOf(Kind.HABER) }
    var editing by remember { mutableStateOf<Source?>(null) }
    val running by Progress.running.collectAsState()
    val ptext by Progress.text.collectAsState()
    var testResult by remember { mutableStateOf<List<FetchReport>?>(null) }
    var discover by remember { mutableStateOf(false) }
    var writers by remember { mutableStateOf(false) }
    if (discover) DiscoverDialog(sources, onClose = { discover = false; reload++ })
    if (writers) ColumnistsDialog(onClose = { writers = false; reload++ })

    fun test(list: List<Source>) = scope.launch {
        testResult = withContext(Dispatchers.IO) { Generator.testSources(ctx, list) }; reload++
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            item {
                Text("Kaynaklar", fontFamily = FontFamily.Serif, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 14.dp))
                Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Kind.values().forEach { k -> FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(k.label) }) }
                }
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { editing = Source("yeni-" + System.currentTimeMillis(), "", filter, if (filter == Kind.HABER) "Türkiye" else filter.label, SrcType.RSS, "https://") }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Kaynak ekle")
                    }
                    OutlinedButton(onClick = { test(sources.filter { it.enabled && it.kind == filter }) }, enabled = !running, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(4.dp)); Text("Bunları test et")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { discover = true }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Search, null); Spacer(Modifier.width(4.dp)); Text("Kaynak bul") }
                    Button(onClick = { writers = true }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Star, null); Spacer(Modifier.width(4.dp)); Text("Köşe yazarları") }
                }
                if (running) Text(ptext, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
            }
            items(sources.filter { it.kind == filter }, key = { it.id }) { s ->
                val r = runs[s.id]?.first
                Row(Modifier.fillMaxWidth().clickable { editing = s }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (s.enabled) Color.Unspecified else MaterialTheme.colorScheme.secondary)
                        Text("${s.type} · ${s.category}" + (r?.let { " · " + if (it.ok) "${it.items} öğe" else (it.error ?: "hata") } ?: " · henüz denenmedi"),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    when { !s.enabled -> Pill("Kapalı", false); r == null -> {}; r.ok -> Pill("Çalışıyor", true); r.robotsBlocked -> Pill("robots", false); else -> Pill("Hata", false) }
                }
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
    editing?.let { s ->
        SourceDialog(s, onDismiss = { editing = null },
            onSave = { n -> scope.launch { withContext(Dispatchers.IO) { repo.upsert(n) }; editing = null; reload++ } },
            onDelete = { scope.launch { withContext(Dispatchers.IO) { repo.delete(s.id) }; editing = null; reload++ } },
            onTest = { n -> scope.launch { withContext(Dispatchers.IO) { repo.upsert(n) }; editing = null; test(listOf(n)) } })
    }
    testResult?.let { res ->
        AlertDialog(onDismissRequest = { testResult = null }, confirmButton = { TextButton({ testResult = null }) { Text("Tamam") } },
            title = { Text("Test sonucu") }, text = {
                LazyColumn(Modifier.heightIn(max = 480.dp)) { items(res) { r -> Text(r.line(), fontSize = 13.sp, modifier = Modifier.padding(vertical = 3.dp), color = if (r.ok) Color.Unspecified else MaterialTheme.colorScheme.error) } }
            })
    }
}

@Composable
private fun Modifier.horizontalScrollCompat(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceDialog(s: Source, onDismiss: () -> Unit, onSave: (Source) -> Unit, onDelete: () -> Unit, onTest: (Source) -> Unit) {
    var name by remember { mutableStateOf(s.name) }
    var url by remember { mutableStateOf(s.url) }
    var category by remember { mutableStateOf(s.category) }
    var author by remember { mutableStateOf(s.author) }
    var pattern by remember { mutableStateOf(s.linkPattern) }
    var extra by remember { mutableStateOf(s.extra) }
    var license by remember { mutableStateOf(s.license) }
    var type by remember { mutableStateOf(s.type) }
    var kind by remember { mutableStateOf(s.kind) }
    var full by remember { mutableStateOf(s.fullText) }
    var enabled by remember { mutableStateOf(s.enabled) }
    fun build() = s.copy(name = name.trim().ifEmpty { T.host(url) }, url = url.trim(), category = category.trim(), author = author.trim(), linkPattern = pattern.trim(),
        extra = extra.trim(), license = license.trim(), type = type, kind = kind, fullText = full, enabled = enabled)
    AlertDialog(onDismissRequest = onDismiss,
        confirmButton = { TextButton({ onSave(build()) }, enabled = url.startsWith("http")) { Text("Kaydet") } },
        dismissButton = { Row { TextButton(onDelete) { Text("Sil", color = MaterialTheme.colorScheme.error) }; TextButton({ onTest(build()) }) { Text("Kaydet ve test et") } } },
        title = { Text(if (s.name.isEmpty()) "Yeni kaynak" else "Kaynağı düzenle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("Ad") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, label = { Text("Adres (RSS/Atom ya da HTML sayfa)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Tür", fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { SrcType.values().forEach { t -> FilterChip(type == t, { type = t }, { Text(t.name) }) } }
                Text("Bölüm", fontSize = 12.sp)
                Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { Kind.values().forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k.label) }) } }
                if (kind == Kind.HABER) {
                    Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { DefaultSources.NEWS_CATEGORIES.forEach { c -> FilterChip(category == c, { category = c }, { Text(c) }) } }
                } else OutlinedTextField(category, { category = it }, label = { Text("Kategori") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (kind == Kind.KOSE) OutlinedTextField(author, { author = it }, label = { Text("Yazar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (type == SrcType.HTML) OutlinedTextField(pattern, { pattern = it }, label = { Text("Bağlantı deseni (regex, boşsa otomatik)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (type == SrcType.WIKI) OutlinedTextField(extra, { extra = it }, label = { Text("Madde başlıkları (| ile)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(license, { license = it }, label = { Text("Lisans / izin notu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(full, { full = it }); Spacer(Modifier.width(8.dp)); Text(if (kind == Kind.HABER) "Haber sayfasını açıp metin al" else "Tam metin (izinli/açık lisans)", fontSize = 13.sp) }
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(enabled, { enabled = it }); Spacer(Modifier.width(8.dp)); Text("Etkin", fontSize = 13.sp) }
            }
        })
}

// ---------------- Ayarlar ----------------
@Composable
private fun SettingsScreen() {
    val ctx = LocalContext.current
    val repo = remember { Repo.get(ctx) }
    val scope = rememberCoroutineScope()
    val currentMonday = Extras.weekStart(LocalDate.now(T.ZONE))
    var selected by remember { mutableStateOf(currentMonday) }
    val week = selected.toString()
    val drafts = remember { mutableStateMapOf<String, Pair<String, String>>() }
    val dateLabel = remember { java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.forLanguageTag("tr-TR")) }
    var morning by remember { mutableStateOf(repo.morningTime()) }
    var evening by remember { mutableStateOf(repo.eveningTime()) }
    var autoM by remember { mutableStateOf(repo.getBool("autoMorning", true)) }
    var autoE by remember { mutableStateOf(repo.getBool("autoEvening", true)) }
    var target by remember { mutableStateOf(repo.getInt("targetNews", 60).toString()) }
    var min by remember { mutableStateOf(repo.getInt("minNews", 50).toString()) }
    var words by remember { mutableStateOf(repo.getInt("newsWords", 150).toString()) }
    var arts by remember { mutableStateOf(repo.getInt("articleTarget", 20).toString()) }
    var split by remember { mutableStateOf(repo.getBool("split", true)) }
    val cur = remember(week, drafts.containsKey(week)) { repo.theme(week) }
    val auto = remember(week) { Extras.themeFor(selected, null) }
    val (themeName, themeTitles) = drafts[week] ?: (cur?.first.orEmpty() to cur?.second?.joinToString(" | ").orEmpty())
    var drive by remember { mutableStateOf(repo.getBool("drive", false)) }
    var folder by remember { mutableStateOf(repo.get("driveFolder", Repo.DEFAULT_DRIVE_FOLDER)) }
    var driveMsg by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        driveMsg = if (r.resultCode == android.app.Activity.RESULT_OK) "Drive izni verildi." else "Drive izni verilmedi."
    }

    fun save() {
        repo.set("morning", morning.trim()); repo.set("evening", evening.trim()); repo.setBool("autoMorning", autoM); repo.setBool("autoEvening", autoE)
        target.toIntOrNull()?.let { repo.set("targetNews", it.coerceIn(10, 150).toString()) }
        min.toIntOrNull()?.let { repo.set("minNews", it.coerceIn(5, 150).toString()) }
        words.toIntOrNull()?.let { repo.set("newsWords", it.coerceIn(30, 600).toString()) }
        arts.toIntOrNull()?.let { repo.set("articleTarget", it.coerceIn(5, 40).toString()) }
        repo.setBool("split", split); repo.setBool("drive", drive); repo.set("driveFolder", folder.trim())
        Scheduler.scheduleAll(ctx)
    }

    var saving by remember { mutableStateOf(false) }
    fun persist(allSettings: Boolean) {
        if (saving) return
        saving = true
        val changes = drafts.toMap()
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    changes.forEach { (monday, fields) ->
                        val titles = fields.second.split('|').map { it.trim() }.filter { it.isNotEmpty() }
                        repo.setTheme(monday, fields.first, titles.joinToString("|"))
                    }
                    if (allSettings) save()
                }
                changes.forEach { (k, v) -> if (drafts[k] == v) drafts.remove(k) }
                if (allSettings && drafts.isEmpty()) saved = true
            } finally {
                saving = false
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Ayarlar", fontFamily = FontFamily.Serif, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        SectionTitle("Baskı saatleri (Türkiye saati)")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(morning, { morning = it; saved = false }, label = { Text("Sabah") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(evening, { evening = it; saved = false }, label = { Text("Akşam") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        SwitchRow("Sabah baskısını otomatik üret", autoM) { autoM = it; saved = false }
        SwitchRow("Akşam ekini otomatik üret", autoE) { autoE = it; saved = false }
        if (!Scheduler.canExact(ctx)) TextButton({ runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))) } }) { Text("Tam saatli alarm iznini ver") }
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) TextButton({
            runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))) }
        }) { Text("Pil kısıtlamasını kaldır (saatinde üretim için önerilir)") }

        SectionTitle("İçerik")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumField("Hedef haber", target, Modifier.weight(1f)) { target = it; saved = false }
            NumField("En az haber", min, Modifier.weight(1f)) { min = it; saved = false }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumField("Haber metni (kelime)", words, Modifier.weight(1f)) { words = it; saved = false }
            NumField("Makale hedefi", arts, Modifier.weight(1f)) { arts = it; saved = false }
        }
        SwitchRow("Ayrı PDF'ler de üret (haber / köşe / makale)", split) { split = it; saved = false }

        SectionTitle("Haftanın konusu")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = { selected = selected.minusWeeks(1) }, enabled = selected > currentMonday) {
                Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Önceki hafta")
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${selected.plusDays(3).year} · ${Extras.isoWeek(selected)}. hafta", fontWeight = FontWeight.Bold)
                Text("${selected.format(dateLabel)} – ${selected.plusDays(6).format(dateLabel)}", fontSize = 13.sp)
            }
            IconButton(onClick = { selected = selected.plusWeeks(1) }) {
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Sonraki hafta")
            }
        }
        if (selected != currentMonday) TextButton(onClick = { selected = currentMonday }) { Text("Bu haftaya dön") }
        Text("Boş bırakırsan sıradaki konu kullanılır: ${auto.name}", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
        OutlinedTextField(themeName, { drafts[week] = it to themeTitles; saved = false }, label = { Text("Konu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(themeTitles, { drafts[week] = themeName to it; saved = false }, label = { Text("Vikipedi maddeleri (| ile; boşsa konu adı ve ilgili maddeler)") }, modifier = Modifier.fillMaxWidth())
        if (drafts.isNotEmpty()) {
            OutlinedButton(onClick = { persist(false) }, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text("Haftaları kaydet (${drafts.size})") }
        }
        key(week) { WeeklyPlan(week, themeName, themeTitles) }

        SectionTitle("Google Drive")
        SwitchRow("Her baskıyı Drive'a yükle", drive) { drive = it; saved = false }
        OutlinedTextField(folder, { folder = it; saved = false }, label = { Text("Drive klasör kimliği") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = {
            Drive.authorize(ctx).addOnSuccessListener { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) consent.launch(IntentSenderRequest.Builder(pi.intentSender).build()) else driveMsg = "Drive bağlı."
            }.addOnFailureListener { e -> driveMsg = "Bağlanamadı: ${e.message}. Google Cloud'da OAuth istemcisi gerekiyor (README)." }
        }, modifier = Modifier.padding(top = 6.dp)) { Text("Drive'a bağlan") }
        if (driveMsg.isNotEmpty()) Text(driveMsg, fontSize = 12.sp)
        Text("PDF'ler ayrıca telefonda İndirilenler/Benim Gazetem klasörüne kaydedilir.", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 4.dp))

        Spacer(Modifier.height(16.dp))
        Button(onClick = { persist(true) }, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "Kaydedildi" else "Kaydet") }
        SectionTitle("Bakım")
        var confirm by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Varsayılan kaynakları geri yükle") }
        if (confirm) AlertDialog(onDismissRequest = { confirm = false },
            confirmButton = { TextButton({ scope.launch { withContext(Dispatchers.IO) { repo.resetDefaults() }; confirm = false; Progress.version.value++ } }) { Text("Geri yükle") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Vazgeç") } },
            text = { Text("Eklediğin ve düzenlediğin kaynaklar silinip varsayılan liste yüklenecek. Arşiv etkilenmez.") })
        Text("Sürüm ${ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName} · yapay zekâ kullanmaz; robots.txt ve yayıncı engellerine uyar.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(vertical = 16.dp))
    }
}

@Composable
private fun SwitchRow(text: String, v: Boolean, on: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f)); Switch(v, on)
}

@Composable
private fun NumField(label: String, v: String, modifier: Modifier, on: (String) -> Unit) =
    OutlinedTextField(v, { on(it.filter { c -> c.isDigit() }) }, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = modifier)


// ---------------- Kaynak bul ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscoverDialog(existing: List<Source>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { Repo.get(ctx) }
    var siteMode by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    val results = remember { mutableStateListOf<Discovery.Candidate>() }
    val sites = remember { mutableStateListOf<String>() }
    val scanned = remember { mutableStateListOf<String>() }
    val selected = remember { mutableStateListOf<String>() }
    var kind by remember { mutableStateOf(Kind.HABER) }
    var category by remember { mutableStateOf("Türkiye") }
    var info by remember { mutableStateOf("") }
    val have = remember(existing) { existing.map { T.urlKey(it.url) + it.kind }.toSet() }
    fun key(c: Discovery.Candidate) = c.entry.url + "|" + c.entry.kind + "|" + c.entry.type + "|" + c.entry.pattern

    fun scanSite(u: String) = scope.launch {
        busy = "Taranıyor: ${T.host(u)}"
        val found = withContext(Dispatchers.IO) { runCatching { Discovery.fromSite(u, kind, category) }.getOrDefault(emptyList()) }
        val keys = results.map { key(it) }.toSet()
        results += found.filter { key(it) !in keys }
        scanned += u; busy = ""
        if (found.none { it.probe?.ok == true }) info = "${T.host(u)}: kullanılabilir RSS ya da yazı bağlantısı bulunamadı."
    }

    fun doSearch() = scope.launch {
        results.clear(); sites.clear(); scanned.clear(); selected.clear(); info = ""
        if (siteMode) { scanSite(query); return@launch }
        busy = "Katalogda aranıyor"
        val entries = Discovery.search(query)
        if (entries.isNotEmpty()) {
            busy = "Test ediliyor: 0/${entries.size}"
            val probed = withContext(Dispatchers.IO) { Discovery.probeAll(entries) { n -> busy = "Test ediliyor: $n/${entries.size}" } }
            results += probed.sortedWith(compareByDescending<Discovery.Candidate> { it.probe?.fresh == true }.thenByDescending { it.probe?.ok == true })
        }
        busy = "Vikipedi'ye bakılıyor"
        withContext(Dispatchers.IO) { runCatching { Discovery.wikiCandidate(query) }.getOrNull() }?.let { results += it }
        val ts = withContext(Dispatchers.IO) { runCatching { Discovery.topicSites(query) }.getOrDefault(emptyList()) }
        sites += ts
        busy = ""
        if (results.isEmpty() && sites.isEmpty()) info = "Bu konu için katalogda kaynak yok. Bildiğin bir siteyi “Site adresinden” sekmesinde tarayabilirsin."
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Kaynak bul", fontFamily = FontFamily.Serif, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClose) { Icon(Icons.Default.Close, "Kapat") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!siteMode, { siteMode = false }, { Text("Konuya göre") })
                    FilterChip(siteMode, { siteMode = true }, { Text("Site adresinden") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.weight(1f),
                        label = { Text(if (siteMode) "Site adresi (ör. ornekhaber.com)" else "Konu (ör. savunma, tiyatro, Stoacılık)") })
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { doSearch() }, enabled = query.isNotBlank() && busy.isEmpty()) { Text("Ara") }
                }
                if (siteMode) {
                    Text("Bulunanlar hangi bölüme eklensin?", fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { Kind.values().forEach { k -> FilterChip(kind == k, { kind = k; if (k != Kind.HABER) category = k.label }, { Text(k.label) }) } }
                    if (kind == Kind.HABER) Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { DefaultSources.NEWS_CATEGORIES.forEach { c -> FilterChip(category == c, { category = c }, { Text(c) }) } }
                }
                if (busy.isNotEmpty()) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp)); Text(busy, fontSize = 12.sp) }
                if (info.isNotEmpty()) Text(info, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 6.dp))
                LazyColumn(Modifier.weight(1f).padding(top = 6.dp)) {
                    items(results, key = { key(it) }) { c ->
                        val p = c.probe
                        val added = (T.urlKey(c.entry.url) + c.entry.kind) in have && c.entry.type != SrcType.WIKI
                        val k = key(c)
                        val usable = p?.ok == true && !added
                        Row(Modifier.fillMaxWidth().clickable(enabled = usable) { if (k in selected) selected.remove(k) else selected.add(k) }.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                            val onC: ((Boolean) -> Unit)? = if (usable) ({ v: Boolean -> if (v) selected.add(k) else selected.remove(k) }) else null
                            Checkbox(checked = k in selected || added, onCheckedChange = onC, enabled = usable)
                            Column(Modifier.weight(1f)) {
                                Text(c.entry.name, fontWeight = FontWeight.Medium)
                                Text("${c.entry.type} · ${c.entry.kind.label} · ${c.entry.category} · " + (p?.summary() ?: "test edilmedi"), fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                                if (c.note.isNotEmpty()) Text(c.note, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                                if (c.entry.type == SrcType.HTML && c.entry.pattern.isNotEmpty()) Text("Desen: ${c.entry.pattern}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.secondary)
                                p?.samples?.firstOrNull()?.let { Text("“$it”", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            }
                            Spacer(Modifier.width(6.dp))
                            when {
                                added -> Pill("Ekli", true)
                                p == null -> {}
                                p.robotsBlocked -> Pill("robots", false)
                                !p.ok -> Pill(if (p.status == 403) "Engelli" else "Hata", false)
                                c.entry.type == SrcType.HTML -> Pill("Tarama", true)
                                p.fresh || p.lastPublished == null -> Pill("Taze", true)
                                else -> Pill("Durgun", false)
                            }
                        }
                        HorizontalDivider()
                    }
                    if (sites.isNotEmpty()) {
                        item { Text("Konuyla ilgili siteler (Vikipedi maddesinin dış bağlantıları)", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
                        items(sites, key = { "site-$it" }) { u ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(T.host(u), Modifier.weight(1f))
                                if (u in scanned) Text("tarandı", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                                else TextButton({ scanSite(u) }, enabled = busy.isEmpty()) { Text("Tara") }
                            }
                        }
                    }
                }
                Button(onClick = {
                    val chosen = results.filter { key(it) in selected }
                    scope.launch {
                        withContext(Dispatchers.IO) { chosen.forEach { repo.upsert(Discovery.toSource(it.entry)) } }
                        onClose()
                    }
                }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Seçilenleri kaynaklara ekle (${selected.size})") }
                Text("Yapay zekâ kullanılmaz: konu, yerleşik kaynak kataloğunda ve Vikipedi'de aranır; siteler robots.txt'ye uyularak taranır.", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}


// ---------------- Haftalık plan ----------------
@Composable
private fun WeeklyPlan(week: String, nameField: String, titlesField: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { Repo.get(ctx) }
    val today = remember { LocalDate.now(T.ZONE) }
    var course by remember { mutableStateOf<Weekly.Course?>(null) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val monday = LocalDate.parse(week)
    fun def(): Extras.ThemeDef = Extras.themeFor(monday, if (nameField.isBlank()) null else nameField.trim() to titlesField.split('|').map { it.trim() }.filter { it.isNotEmpty() })
    fun key() = Pipeline().courseKey(def(), monday)
    LaunchedEffect(nameField, titlesField) { course = withContext(Dispatchers.IO) { repo.courses.get(key())?.let { Weekly.deserialize(it) } } }
    Card(Modifier.fillMaxWidth().padding(top = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp)) {
            val c = course
            Text(if (c != null) "${c.theme} · ${c.parts.sumOf { it.words }} kelime · ${c.parts.flatMap { it.sources }.distinct().size} madde" else "${def().name} · bu hafta henüz derlenmedi",
                fontWeight = FontWeight.Medium)
            c?.parts?.forEach { p ->
                val now = monday == Extras.weekStart(today) && p.day == today.dayOfWeek.value
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(50), color = if (now) Color(0xFF1F1F1F) else Color.Transparent, border = androidx.compose.foundation.BorderStroke(0.5.dp, Color(0xFF878787))) {
                        Text("${p.day}", fontSize = 12.sp, color = if (now) Color.White else Color.Unspecified, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(p.title + " · ${p.words}" + if (now) " · bugün" else "", fontSize = 13.sp, fontWeight = if (now) FontWeight.Medium else FontWeight.Normal)
                }
            }
            if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
            OutlinedButton(onClick = {
                busy = true; msg = "Vikipedi'den derleniyor…"
                scope.launch {
                    val built = withContext(Dispatchers.IO) {
                        repo.dropCourse(key())
                        runCatching { Weekly.build(def().name, def().titles) }.getOrNull()?.also { repo.courses.put(key(), Weekly.serialize(it)) }
                    }
                    course = built; busy = false; msg = if (built == null) "Derlenemedi: Vikipedi'de bu konu bulunamadı." else "Hazır. Sabah baskısında her gün bir bölüm çıkacak."
                }
            }, enabled = !busy, modifier = Modifier.padding(top = 6.dp)) { Text(if (busy) "Derleniyor…" else if (course == null) "Şimdi derle" else "Yeniden derle") }
        }
    }
}

// ---------------- Köşe yazarları ----------------
@Composable
private fun ColumnistsDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { Repo.get(ctx) }
    val list = remember { mutableStateListOf<Columnists.Columnist>() }
    val favs = remember { mutableStateMapOf<String, String>() } // urlKey -> durum
    var query by remember { mutableStateOf("") }
    var paper by remember { mutableStateOf<String?>("★") }
    var busy by remember { mutableStateOf("") }
    val extraFavs = remember { mutableStateListOf<Source>() }

    fun loadFavs() {
        val src = repo.sources().filter { it.kind == Kind.KOSE }
        favs.clear(); src.forEach { favs[T.urlKey(it.url)] = "" }
        extraFavs.clear(); extraFavs += src.filter { s -> list.none { T.urlKey(it.page) == T.urlKey(s.url) } }
    }
    fun refresh() = scope.launch {
        busy = "Gazetelerin yazar sayfaları taranıyor…"
        val res = withContext(Dispatchers.IO) { Columnists.scanAll { r -> busy = "Tarandı: ${r.paper.name} (${r.columnists.size})" } }
        val all = res.flatMap { it.columnists }
        withContext(Dispatchers.IO) { repo.saveColumnists(all) }
        list.clear(); list += withContext(Dispatchers.IO) { repo.columnists() }
        withContext(Dispatchers.IO) { loadFavs() }
        busy = if (all.isEmpty()) "Liste alınamadı; internet bağlantısını kontrol et." else ""
    }
    LaunchedEffect(Unit) {
        val cached = withContext(Dispatchers.IO) { repo.columnists() }
        list += cached
        withContext(Dispatchers.IO) { loadFavs() }
        if (cached.isEmpty()) refresh()
    }
    fun toggle(c: Columnists.Columnist) {
        val k = T.urlKey(c.page)
        if (k in favs) { scope.launch { withContext(Dispatchers.IO) { repo.deleteSourceByUrl(c.page) }; favs.remove(k) }; return }
        favs[k] = "deneniyor…"
        scope.launch {
            val (src, probe) = withContext(Dispatchers.IO) { runCatching { Columnists.resolve(c) }.getOrNull() } ?: (null to null)
            if (src != null) { withContext(Dispatchers.IO) { repo.upsert(src) }; favs[k] = probe?.let { if (it.ok) "son yazı: " + (it.samples.firstOrNull() ?: "") + " · " + it.summary() else "eklendi ama: " + it.summary() } ?: "eklendi" }
            else favs[k] = "eklenemedi"
        }
    }
    val papers = remember(list.size) { list.map { it.paper }.distinct() }
    val shown = list.filter { c ->
        (paper == null || (paper == "★" && T.urlKey(c.page) in favs) || c.paper == paper) &&
            (query.isBlank() || T.asciiFold(c.name + " " + c.paper).contains(T.asciiFold(query.trim())))
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Köşe yazarları", fontFamily = FontFamily.Serif, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("${list.size} yazar · ${papers.size} gazete · ${favs.size} favori", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                    }
                    IconButton(onClose) { Icon(Icons.Default.Close, "Kapat") }
                }
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Yazar ya da gazete ara") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScrollCompat().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(paper == "★", { paper = "★" }, { Text("★ Favoriler (${favs.size})") })
                    FilterChip(paper == null, { paper = null }, { Text("Tümü") })
                    papers.forEach { pp -> FilterChip(paper == pp, { paper = pp }, { Text(pp) }) }
                }
                if (busy.isNotEmpty()) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(busy, fontSize = 12.sp) }
                LazyColumn(Modifier.weight(1f)) {
                    if (paper == "★") items(extraFavs, key = { "x-" + it.id }) { s ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(s.author.ifBlank { s.name }, fontWeight = FontWeight.Medium); Text(s.name.substringAfter(" · ") + " · kaynaklarda elle tanımlı", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary) }
                            IconButton({ scope.launch { withContext(Dispatchers.IO) { repo.delete(s.id) }; extraFavs.remove(s); favs.remove(T.urlKey(s.url)) } }) { Icon(Icons.Default.Star, "Favoriden çıkar", tint = Color(0xFFBA7517)) }
                        }
                        HorizontalDivider()
                    }
                    items(shown, key = { it.page }) { c ->
                        val k = T.urlKey(c.page)
                        val fav = k in favs
                        Row(Modifier.fillMaxWidth().clickable { toggle(c) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c.name, fontWeight = FontWeight.Medium)
                                Text(c.paper + (favs[k]?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""), fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({ toggle(c) }) { Icon(Icons.Default.Star, if (fav) "Favoriden çıkar" else "Favoriye ekle", tint = if (fav) Color(0xFFBA7517) else Color(0xFFB3B3B3)) }
                        }
                        HorizontalDivider()
                    }
                    if (shown.isEmpty() && busy.isEmpty() && !(paper == "★" && extraFavs.isNotEmpty())) item { Text(if (paper == "★") "Henüz favori yok. Tümü sekmesinden yıldızla." else "Sonuç yok.", color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(16.dp)) }
                }
                OutlinedButton(onClick = { refresh() }, enabled = busy.isEmpty(), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Listeyi yenile") }
                Text("Yalnızca ★ olan yazarlar baskıda çekilir. Yıldıza basınca yazarın son yazısı hemen denenir.", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
