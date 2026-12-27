package tr.emre.gazetem.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import tr.emre.gazetem.core.*

class Db(ctx: Context) : SQLiteOpenHelper(ctx, "gazetem.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE sources(id TEXT PRIMARY KEY, name TEXT, kind TEXT, category TEXT, type TEXT, url TEXT, author TEXT, link_pattern TEXT, full_text INTEGER, license TEXT, enabled INTEGER, extra TEXT, sort INTEGER)")
        db.execSQL("CREATE TABLE seen(url_key TEXT, title_key TEXT, title TEXT, edition INTEGER, at INTEGER)")
        db.execSQL("CREATE INDEX seen_url ON seen(url_key)")
        db.execSQL("CREATE INDEX seen_title ON seen(title_key)")
        db.execSQL("CREATE INDEX seen_at ON seen(at)")
        db.execSQL("CREATE TABLE editions(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT, type TEXT, created INTEGER, news INTEGER, columns INTEGER, articles INTEGER, pages INTEGER, files TEXT, gaps TEXT, drive TEXT)")
        db.execSQL("CREATE TABLE runs(edition INTEGER, source_id TEXT, name TEXT, url TEXT, ok INTEGER, status INTEGER, items INTEGER, with_body INTEGER, robots INTEGER, error TEXT, ms INTEGER, at INTEGER)")
        db.execSQL("CREATE INDEX runs_src ON runs(source_id, at)")
        db.execSQL("CREATE TABLE settings(k TEXT PRIMARY KEY, v TEXT)")
        db.execSQL("CREATE TABLE themes(week TEXT PRIMARY KEY, name TEXT, titles TEXT)")
        onUpgrade(db, 1, 2)
    }
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        if (o < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS columnists(page TEXT PRIMARY KEY, name TEXT, paper TEXT, at INTEGER)")
            db.execSQL("CREATE TABLE IF NOT EXISTS courses(k TEXT PRIMARY KEY, v TEXT, at INTEGER)")
        }
    }
}

data class EditionRow(val id: Long, val date: String, val type: EditionType, val created: Long, val news: Int, val columns: Int, val articles: Int,
                      val pages: Int, val files: List<String>, val gaps: List<String>, val drive: String)

class Repo private constructor(ctx: Context) {
    private val db = Db(ctx.applicationContext).writableDatabase

    companion object {
        @Volatile private var inst: Repo? = null
        fun get(ctx: Context): Repo = inst ?: synchronized(this) { inst ?: Repo(ctx).also { inst = it; it.seedIfEmpty() } }
        const val DEFAULT_DRIVE_FOLDER = "1VOiKoDfbiIL3xs2zGqzK7KS_LWJv-Ca6"
    }

    // ---------- kaynaklar ----------
    private fun seedIfEmpty() {
        val n = db.rawQuery("SELECT COUNT(*) FROM sources", null).use { it.moveToFirst(); it.getInt(0) }
        if (n == 0) { DefaultSources.all().forEachIndexed { i, s -> upsert(s, i) }; set("defaultsVersion", DefaultSources.VERSION.toString()); return }
        // uygulama güncellendiğinde: yeni varsayılan kaynakları ekle, emekliye ayrılanları sil (kullanıcının eklediklerine dokunmaz)
        if (getInt("defaultsVersion", 0) < DefaultSources.VERSION) {
            val have = sources().map { it.id }.toSet()
            DefaultSources.RETIRED.forEach { delete(it) }
            DefaultSources.all().filter { it.id !in have }.forEach { upsert(it) }
            DefaultSources.UPDATED.forEach { id -> DefaultSources.all().firstOrNull { it.id == id }?.let { upsert(it) } }
            set("defaultsVersion", DefaultSources.VERSION.toString())
        }
    }

    fun resetDefaults() {
        db.delete("sources", null, null)
        DefaultSources.all().forEachIndexed { i, s -> upsert(s, i) }
    }

    fun upsert(s: Source, sort: Int? = null) {
        val cv = ContentValues().apply {
            put("id", s.id); put("name", s.name); put("kind", s.kind.name); put("category", s.category); put("type", s.type.name)
            put("url", s.url); put("author", s.author); put("link_pattern", s.linkPattern); put("full_text", if (s.fullText) 1 else 0)
            put("license", s.license); put("enabled", if (s.enabled) 1 else 0); put("extra", s.extra)
        }
        val exists = db.rawQuery("SELECT 1 FROM sources WHERE id=?", arrayOf(s.id)).use { it.moveToFirst() }
        if (exists) {
            if (sort != null) cv.put("sort", sort)
            db.update("sources", cv, "id=?", arrayOf(s.id))
        } else {
            cv.put("sort", sort ?: db.rawQuery("SELECT IFNULL(MAX(sort),0)+1 FROM sources", null).use { it.moveToFirst(); it.getInt(0) })
            db.insert("sources", null, cv)
        }
    }

    fun delete(id: String) { db.delete("sources", "id=?", arrayOf(id)) }

    fun sources(): List<Source> = db.rawQuery("SELECT id,name,kind,category,type,url,author,link_pattern,full_text,license,enabled,extra FROM sources ORDER BY sort", null).use { c ->
        val l = ArrayList<Source>()
        while (c.moveToNext()) l += Source(c.getString(0), c.getString(1), Kind.of(c.getString(2)), c.getString(3) ?: "", SrcType.of(c.getString(4)), c.getString(5) ?: "",
            c.getString(6) ?: "", c.getString(7) ?: "", c.getInt(8) == 1, c.getString(9) ?: "", c.getInt(10) == 1, c.getString(11) ?: "")
        l
    }

    // ---------- ayarlar ----------
    fun get(k: String, def: String): String = db.rawQuery("SELECT v FROM settings WHERE k=?", arrayOf(k)).use { if (it.moveToFirst()) it.getString(0) ?: def else def }
    fun set(k: String, v: String) { db.insertWithOnConflict("settings", null, ContentValues().apply { put("k", k); put("v", v) }, SQLiteDatabase.CONFLICT_REPLACE) }
    fun getInt(k: String, def: Int) = get(k, def.toString()).toIntOrNull() ?: def
    fun getBool(k: String, def: Boolean) = get(k, if (def) "1" else "0") == "1"
    fun setBool(k: String, v: Boolean) = set(k, if (v) "1" else "0")

    fun morningTime() = get("morning", "06:00")
    fun eveningTime() = get("evening", "19:00")

    fun theme(week: String): Pair<String, List<String>>? = db.rawQuery("SELECT name,titles FROM themes WHERE week=?", arrayOf(week)).use {
        if (it.moveToFirst()) (it.getString(0) ?: "") to (it.getString(1) ?: "").split('|').map { s -> s.trim() }.filter { s -> s.isNotEmpty() } else null
    }
    fun setTheme(week: String, name: String, titles: String) {
        if (name.isBlank()) db.delete("themes", "week=?", arrayOf(week))
        else db.insertWithOnConflict("themes", null, ContentValues().apply { put("week", week); put("name", name.trim()); put("titles", titles) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun settings(week: String): Settings = Settings(
        targetNews = getInt("targetNews", 60), minNews = getInt("minNews", 50), newsWords = getInt("newsWords", 150),
        articleTarget = getInt("articleTarget", 20), eveningNewsMax = getInt("eveningMax", 40),
        morningHour = morningTime().substringBefore(':').toIntOrNull() ?: 6, themeOverride = theme(week),
    )

    // ---------- geçmiş ----------
    fun history(): History = object : History {
        val recent: List<String> by lazy {
            db.rawQuery("SELECT title FROM seen WHERE at>?", arrayOf((System.currentTimeMillis() - 3L * 86400_000).toString())).use { c ->
                val l = ArrayList<String>(); while (c.moveToNext()) l += c.getString(0) ?: ""; l
            }
        }
        override fun seen(urlKey: String, titleKey: String): Boolean =
            db.rawQuery("SELECT 1 FROM seen WHERE url_key=? OR (title_key=? AND title_key!='') LIMIT 1", arrayOf(urlKey, titleKey)).use { it.moveToFirst() }
        override fun recentTitles() = recent
    }

    fun markSeen(items: List<Item>, edition: Long) {
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            for (i in items) db.insert("seen", null, ContentValues().apply { put("url_key", i.urlKey); put("title_key", i.titleKey); put("title", i.title); put("edition", edition); put("at", now) })
            db.delete("seen", "at<?", arrayOf((now - 120L * 86400_000).toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun saveEdition(ed: Edition, pages: Int, files: List<String>, drive: String): Long {
        val id = db.insert("editions", null, ContentValues().apply {
            put("date", ed.date); put("type", ed.type.name); put("created", ed.generatedAt); put("news", ed.news.size); put("columns", ed.columns.size)
            put("articles", ed.articles.size); put("pages", pages); put("files", files.joinToString("|")); put("gaps", ed.gaps.joinToString("\n")); put("drive", drive)
        })
        saveRuns(id, ed.reports)
        return id
    }

    fun setDrive(id: Long, drive: String) { db.update("editions", ContentValues().apply { put("drive", drive) }, "id=?", arrayOf(id.toString())) }

    fun saveRuns(edition: Long, reports: List<FetchReport>) {
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            for (r in reports) db.insert("runs", null, ContentValues().apply {
                put("edition", edition); put("source_id", r.sourceId); put("name", r.name); put("url", r.url); put("ok", if (r.ok) 1 else 0); put("status", r.httpStatus)
                put("items", r.items); put("with_body", r.withBody); put("robots", if (r.robotsBlocked) 1 else 0); put("error", r.error); put("ms", r.ms); put("at", now)
            })
            db.delete("runs", "at<?", arrayOf((now - 30L * 86400_000).toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Her kaynağın en son çalışma sonucu. */
    fun latestRuns(): Map<String, Pair<FetchReport, Long>> = db.rawQuery(
        "SELECT source_id,name,url,ok,status,items,with_body,robots,error,ms,at FROM runs r WHERE at=(SELECT MAX(at) FROM runs WHERE source_id=r.source_id)", null).use { c ->
        val m = HashMap<String, Pair<FetchReport, Long>>()
        while (c.moveToNext()) m[c.getString(0)] = FetchReport(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3) == 1, c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7) == 1, c.getString(8), c.getLong(9)) to c.getLong(10)
        m
    }

    fun runsFor(edition: Long): List<FetchReport> = db.rawQuery("SELECT source_id,name,url,ok,status,items,with_body,robots,error,ms FROM runs WHERE edition=? ORDER BY ok, name", arrayOf(edition.toString())).use { c ->
        val l = ArrayList<FetchReport>()
        while (c.moveToNext()) l += FetchReport(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3) == 1, c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7) == 1, c.getString(8), c.getLong(9))
        l
    }

    fun editions(limit: Int = 200): List<EditionRow> = db.rawQuery("SELECT id,date,type,created,news,columns,articles,pages,files,gaps,drive FROM editions ORDER BY created DESC LIMIT $limit", null).use { c ->
        val l = ArrayList<EditionRow>()
        while (c.moveToNext()) l += EditionRow(c.getLong(0), c.getString(1), runCatching { EditionType.valueOf(c.getString(2)) }.getOrDefault(EditionType.SABAH), c.getLong(3),
            c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7), (c.getString(8) ?: "").split('|').filter { it.isNotBlank() }, (c.getString(9) ?: "").split('\n').filter { it.isNotBlank() }, c.getString(10) ?: "")
        l
    }

    // ---------- haftalık konu önbelleği ----------
    val courses = object : CourseStore {
        override fun get(key: String): String? = db.rawQuery("SELECT v FROM courses WHERE k=?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }
        override fun put(key: String, value: String) {
            db.insertWithOnConflict("courses", null, ContentValues().apply { put("k", key); put("v", value); put("at", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("courses", "at<?", arrayOf((System.currentTimeMillis() - 60L * 86400_000).toString()))
        }
    }
    fun dropCourse(key: String) { db.delete("courses", "k=?", arrayOf(key)) }

    // ---------- köşe yazarı dizini ----------
    fun saveColumnists(list: List<Columnists.Columnist>) {
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            for (c in list) db.insertWithOnConflict("columnists", null, ContentValues().apply { put("page", c.page); put("name", c.name); put("paper", c.paper); put("at", now) }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun columnists(): List<Columnists.Columnist> = db.rawQuery("SELECT name,paper,page FROM columnists ORDER BY paper, name", null).use { c ->
        val l = ArrayList<Columnists.Columnist>(); while (c.moveToNext()) l += Columnists.Columnist(c.getString(0), c.getString(1), c.getString(2)); l
    }
    fun deleteSourceByUrl(url: String) {
        sources().filter { Text.urlKey(it.url) == Text.urlKey(url) && it.kind == Kind.KOSE }.forEach { delete(it.id) }
    }

    fun deleteEdition(id: Long) { db.delete("editions", "id=?", arrayOf(id.toString())) }
}
