package tr.emre.gazetem.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.flow.MutableStateFlow
import tr.emre.gazetem.MainActivity
import tr.emre.gazetem.R
import tr.emre.gazetem.core.*
import tr.emre.gazetem.data.Repo
import tr.emre.gazetem.pdf.GazettePdf
import java.io.File
import java.time.LocalDate

/** Uygulama içinde canlı ilerleme bilgisi. */
object Progress {
    val running = MutableStateFlow(false)
    val text = MutableStateFlow("")
    val lastError = MutableStateFlow<String?>(null)
    /** Arayüzün yenilenmesi için artan sayaç. */
    val version = MutableStateFlow(0)
}

object Generator {
    const val CH_PROGRESS = "uretim"
    const val CH_DONE = "hazir"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_PROGRESS, "Gazete üretimi", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Baskı hazır", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun progressNotification(ctx: Context, text: String) = NotificationCompat.Builder(ctx, CH_PROGRESS)
        .setSmallIcon(R.drawable.ic_stat).setContentTitle("Benim Gazetem hazırlanıyor").setContentText(text)
        .setOngoing(true).setOnlyAlertOnce(true).setProgress(0, 0, true).build()

    private fun notifyDone(ctx: Context, title: String, text: String, pdf: File? = null, id: Int = 2) {
        val app = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(ctx, CH_DONE).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true)
        if (pdf != null && pdf.exists()) {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", pdf)
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            val share = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Paylaş / Drive'a kaydet").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val piView = PendingIntent.getActivity(ctx, id * 10 + 1, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val piShare = PendingIntent.getActivity(ctx, id * 10 + 2, share, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.setContentIntent(piView).addAction(0, "PDF'i aç", piView).addAction(0, "Paylaş", piShare).addAction(0, "Uygulama", app)
        } else b.setContentIntent(app)
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(id, b.build()) }
    }

    fun editionDir(ctx: Context) = File(ctx.filesDir, "baskilar").apply { mkdirs() }

    @Synchronized
    fun run(ctx: Context, type: EditionType, onProgress: (String) -> Unit = {}): Long {
        PDFBoxResourceLoader.init(ctx.applicationContext)
        val repo = Repo.get(ctx)
        Progress.running.value = true; Progress.lastError.value = null
        fun step(s: String) { Progress.text.value = s; onProgress(s) }
        try {
            val today = LocalDate.now(Text.ZONE)
            val week = Extras.weekStart(today).toString()
            val settings = repo.settings(week)
            val ed = Pipeline(settings, repo.history(), progress = ::step, courses = repo.courses).build(type, repo.sources())

            step("PDF dizgisi")
            val pdf = GazettePdf { name -> ctx.assets.open(name) }
            val label = if (type == EditionType.SABAH) "Sabah" else "Akşam"
            val base = "${ed.date} $label - Benim Gazetem"
            val dir = editionDir(ctx)
            val files = ArrayList<File>()
            var pages = 0
            val parts = if (repo.getBool("split", true)) GazettePdf.Part.values().toList() else listOf(GazettePdf.Part.TUMU)
            for (part in parts) {
                if (part == GazettePdf.Part.KOSE && ed.columns.isEmpty()) continue
                if (part == GazettePdf.Part.MAKALE && ed.articles.isEmpty()) continue
                if (part == GazettePdf.Part.HABER && ed.news.isEmpty()) continue
                val name = if (part == GazettePdf.Part.TUMU) "$base.pdf" else "$base - ${part.fileTag}.pdf"
                val f = File(dir, name)
                val n = f.outputStream().use { pdf.render(ed, it, part) }
                if (part == GazettePdf.Part.TUMU) pages = n
                files += f
            }

            step("İndirilenler klasörüne kaydediliyor")
            files.forEach { f -> runCatching { saveToDownloads(ctx, f) } }

            val id = repo.saveEdition(ed, pages, files.map { it.absolutePath }, "")
            repo.markSeen(ed.news + ed.columns + ed.articles + listOfNotNull(ed.theme?.article), id)

            var driveNote = ""
            if (repo.getBool("drive", false)) {
                step("Google Drive'a yükleniyor")
                driveNote = try {
                    val folder = repo.get("driveFolder", Repo.DEFAULT_DRIVE_FOLDER)
                    val token = Drive.tokenBlocking(ctx)
                    files.forEach { Drive.upload(token, it, folder) }
                    "Drive'a yüklendi (${files.size} dosya)"
                } catch (e: Exception) { "Drive hatası: ${e.message}" }
                repo.setDrive(id, driveNote)
            }
            val fails = ed.reports.count { !it.ok }
            notifyDone(ctx, "${type.label} hazır · dokun, PDF açılsın", "${ed.news.size} haber · ${ed.columns.size} köşe yazısı · ${ed.articles.size} makale · $pages sayfa" +
                    (if (fails > 0) "\n$fails kaynak hata verdi." else "") + (if (driveNote.isNotEmpty()) "\n$driveNote" else ""),
                files.firstOrNull(), if (type == EditionType.SABAH) 2 else 3)
            step("Hazır")
            return id
        } catch (e: Throwable) {
            Progress.lastError.value = e.toString()
            notifyDone(ctx, "Baskı üretilemedi", e.message ?: e.toString())
            throw e
        } finally {
            Progress.running.value = false
            Progress.version.value++
        }
    }

    private fun saveToDownloads(ctx: Context, f: File) {
        val cr = ctx.contentResolver
        val rel = Environment.DIRECTORY_DOWNLOADS + "/Benim Gazetem"
        // aynı adlı eski kopya varsa dokunma (eski dosyalar değişmesin)
        cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?", arrayOf(f.name, "$rel%"), null)?.use { if (it.moveToFirst()) return }
        val cv = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, f.name); put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, rel); put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return
        cr.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
        cr.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
    }

    /** Kaynakları test et (baskı üretmeden). */
    fun testSources(ctx: Context, sources: List<Source>, onProgress: (String) -> Unit = {}): List<FetchReport> {
        val repo = Repo.get(ctx)
        Progress.running.value = true
        try {
            val f = Fetcher(maxPagesPerSource = 2)
            var n = 0
            val res = f.fetchAll(sources.filter { it.type != SrcType.WIKI }) { n++; Progress.text.value = "Test: $n/${sources.size}"; onProgress(Progress.text.value) }
                .map { it.report }.toMutableList()
            sources.filter { it.type == SrcType.WIKI }.forEach { s ->
                val titles = s.extra.split('|').filter { it.isNotBlank() }.ifEmpty { listOf(DefaultSources.WIKI_POOL.values.first().first()) }
                res += f.fetch(s, wikiTitles = titles.take(1)).report
            }
            repo.saveRuns(0, res)
            return res
        } finally { Progress.running.value = false; Progress.version.value++ }
    }
}
