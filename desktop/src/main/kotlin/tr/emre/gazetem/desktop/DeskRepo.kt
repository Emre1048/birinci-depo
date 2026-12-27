package tr.emre.gazetem.desktop

import tr.emre.gazetem.core.*
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

data class EditionRow(val id: Long, val date: String, val type: EditionType, val created: Long, val news: Int, val columns: Int, val articles: Int,
                      val pages: Int, val files: List<String>, val gaps: List<String>)

/** Masaüstü veritabanı: Android sürümüyle aynı tablolar (SQLite, JDBC). */
class DeskRepo(val home: File) {
    private val c: Connection

    init {
        home.mkdirs()
        Class.forName("org.sqlite.JDBC")
        c = DriverManager.getConnection("jdbc:sqlite:" + File(home, "gazetem.db").absolutePath)
        listOf(
            "CREATE TABLE IF NOT EXISTS sources(id TEXT PRIMARY KEY, name TEXT, kind TEXT, category TEXT, type TEXT, url TEXT, author TEXT, link_pattern TEXT, full_text INTEGER, license TEXT, enabled INTEGER, extra TEXT, sort INTEGER)",
            "CREATE TABLE IF NOT EXISTS seen(url_key TEXT, title_key TEXT, title TEXT, edition INTEGER, at INTEGER)",
            "CREATE INDEX IF NOT EXISTS seen_url ON seen(url_key)", "CREATE INDEX IF NOT EXISTS seen_title ON seen(title_key)",
            "CREATE TABLE IF NOT EXISTS editions(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT, type TEXT, created INTEGER, news INTEGER, columns INTEGER, articles INTEGER, pages INTEGER, files TEXT, gaps TEXT)",
            "CREATE TABLE IF NOT EXISTS runs(edition INTEGER, source_id TEXT, name TEXT, url TEXT, ok INTEGER, status INTEGER, items INTEGER, with_body INTEGER, robots INTEGER, error TEXT, ms INTEGER, at INTEGER)",
            "CREATE TABLE IF NOT EXISTS settings(k TEXT PRIMARY KEY, v TEXT)",
            "CREATE TABLE IF NOT EXISTS themes(week TEXT PRIMARY KEY, name TEXT, titles TEXT)",
            "CREATE TABLE IF NOT EXISTS columnists(page TEXT PRIMARY KEY, name TEXT, paper TEXT, at INTEGER)",
            "CREATE TABLE IF NOT EXISTS courses(k TEXT PRIMARY KEY, v TEXT, at INTEGER)",
        ).forEach { exec(it) }
        seed()
    }

    @Synchronized private fun exec(sql: String, vararg a: Any?): Int = c.prepareStatement(sql).use { st -> a.forEachIndexed { i, v -> st.setObject(i + 1, v) }; st.executeUpdate() }
    @Synchronized private fun <T> query(sql: String, vararg a: Any?, map: (ResultSet) -> T): List<T> = c.prepareStatement(sql).use { st ->
        a.forEachIndexed { i, v -> st.setObject(i + 1, v) }
        st.executeQuery().use { rs -> val l = ArrayList<T>(); while (rs.next()) l += map(rs); l }
    }

    private fun seed() {
        val n = query("SELECT COUNT(*) FROM sources") { it.getInt(1) }.first()
        if (n == 0) { DefaultSources.all().forEachIndexed { i, s -> upsert(s, i) }; set("defaultsVersion", DefaultSources.VERSION.toString()); return }
        if (getInt("defaultsVersion", 0) < DefaultSources.VERSION) {
            val have = sources().map { it.id }.toSet()
            DefaultSources.RETIRED.forEach { delete(it) }
            DefaultSources.all().filter { it.id !in have }.forEach { upsert(it) }
            set("defaultsVersion", DefaultSources.VERSION.toString())
        }
    }

    fun resetDefaults() { exec("DELETE FROM sources"); DefaultSources.all().forEachIndexed { i, s -> upsert(s, i) } }

    fun upsert(s: Source, sort: Int? = null) {
        val exists = query("SELECT 1 FROM sources WHERE id=?", s.id) { 1 }.isNotEmpty()
        val vals = arrayOf<Any?>(s.name, s.kind.name, s.category, s.type.name, s.url, s.author, s.linkPattern, if (s.fullText) 1 else 0, s.license, if (s.enabled) 1 else 0, s.extra)
        if (exists) exec("UPDATE sources SET name=?,kind=?,category=?,type=?,url=?,author=?,link_pattern=?,full_text=?,license=?,enabled=?,extra=? WHERE id=?", *vals, s.id)
        else exec("INSERT INTO sources(name,kind,category,type,url,author,link_pattern,full_text,license,enabled,extra,id,sort) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)", *vals, s.id,
            sort ?: (query("SELECT IFNULL(MAX(sort),0)+1 FROM sources") { it.getInt(1) }.first()))
    }
    fun delete(id: String) { exec("DELETE FROM sources WHERE id=?", id) }
    fun sources(): List<Source> = query("SELECT id,name,kind,category,type,url,author,link_pattern,full_text,license,enabled,extra FROM sources ORDER BY sort") { r ->
        Source(r.getString(1), r.getString(2), Kind.of(r.getString(3)), r.getString(4) ?: "", SrcType.of(r.getString(5)), r.getString(6) ?: "", r.getString(7) ?: "", r.getString(8) ?: "",
            r.getInt(9) == 1, r.getString(10) ?: "", r.getInt(11) == 1, r.getString(12) ?: "")
    }

    fun get(k: String, def: String): String = query("SELECT v FROM settings WHERE k=?", k) { it.getString(1) }.firstOrNull() ?: def
    fun set(k: String, v: String) { exec("INSERT OR REPLACE INTO settings(k,v) VALUES(?,?)", k, v) }
    fun getInt(k: String, def: Int) = get(k, def.toString()).toIntOrNull() ?: def
    fun getBool(k: String, def: Boolean) = get(k, if (def) "1" else "0") == "1"
    fun setBool(k: String, v: Boolean) = set(k, if (v) "1" else "0")

    fun theme(week: String): Pair<String, List<String>>? = query("SELECT name,titles FROM themes WHERE week=?", week) { (it.getString(1) ?: "") to (it.getString(2) ?: "").split('|').map(String::trim).filter(String::isNotEmpty) }.firstOrNull()
    fun setTheme(week: String, name: String, titles: String) {
        if (name.isBlank()) exec("DELETE FROM themes WHERE week=?", week) else exec("INSERT OR REPLACE INTO themes(week,name,titles) VALUES(?,?,?)", week, name.trim(), titles)
    }

    fun settings(week: String) = Settings(getInt("targetNews", 60), getInt("minNews", 50), getInt("newsWords", 150), getInt("articleTarget", 20), getInt("eveningMax", 40),
        get("morning", "06:00").substringBefore(':').toIntOrNull() ?: 6, theme(week))

    fun history(): History = object : History {
        val recent by lazy { query("SELECT title FROM seen WHERE at>?", System.currentTimeMillis() - 3L * 86400_000) { it.getString(1) ?: "" } }
        override fun seen(urlKey: String, titleKey: String) = query("SELECT 1 FROM seen WHERE url_key=? OR (title_key=? AND title_key!='') LIMIT 1", urlKey, titleKey) { 1 }.isNotEmpty()
        override fun recentTitles() = recent
    }

    @Synchronized fun markSeen(items: List<Item>, edition: Long) {
        c.autoCommit = false
        try { val now = System.currentTimeMillis(); items.forEach { exec("INSERT INTO seen VALUES(?,?,?,?,?)", it.urlKey, it.titleKey, it.title, edition, now) }; c.commit() } finally { c.autoCommit = true }
    }

    fun saveEdition(ed: Edition, pages: Int, files: List<String>): Long {
        exec("INSERT INTO editions(date,type,created,news,columns,articles,pages,files,gaps) VALUES(?,?,?,?,?,?,?,?,?)", ed.date, ed.type.name, ed.generatedAt, ed.news.size, ed.columns.size,
            ed.articles.size, pages, files.joinToString("|"), ed.gaps.joinToString("\n"))
        val id = query("SELECT last_insert_rowid()") { it.getLong(1) }.first()
        saveRuns(id, ed.reports); return id
    }

    @Synchronized fun saveRuns(edition: Long, reports: List<FetchReport>) {
        val now = System.currentTimeMillis()
        reports.forEach { r -> exec("INSERT INTO runs VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", edition, r.sourceId, r.name, r.url, if (r.ok) 1 else 0, r.httpStatus, r.items, r.withBody, if (r.robotsBlocked) 1 else 0, r.error, r.ms, now) }
    }

    fun latestRuns(): Map<String, FetchReport> = query("SELECT source_id,name,url,ok,status,items,with_body,robots,error,ms FROM runs r WHERE at=(SELECT MAX(at) FROM runs WHERE source_id=r.source_id)") { r ->
        FetchReport(r.getString(1), r.getString(2) ?: "", r.getString(3) ?: "", r.getInt(4) == 1, r.getInt(5), r.getInt(6), r.getInt(7), r.getInt(8) == 1, r.getString(9), r.getLong(10))
    }.associateBy { it.sourceId }

    fun runsFor(edition: Long) = query("SELECT source_id,name,url,ok,status,items,with_body,robots,error,ms FROM runs WHERE edition=? ORDER BY ok,name", edition) { r ->
        FetchReport(r.getString(1), r.getString(2) ?: "", r.getString(3) ?: "", r.getInt(4) == 1, r.getInt(5), r.getInt(6), r.getInt(7), r.getInt(8) == 1, r.getString(9), r.getLong(10))
    }

    fun editions(limit: Int = 300): List<EditionRow> = query("SELECT id,date,type,created,news,columns,articles,pages,files,gaps FROM editions ORDER BY created DESC LIMIT $limit") { r ->
        EditionRow(r.getLong(1), r.getString(2), runCatching { EditionType.valueOf(r.getString(3)) }.getOrDefault(EditionType.SABAH), r.getLong(4), r.getInt(5), r.getInt(6), r.getInt(7),
            r.getInt(8), (r.getString(9) ?: "").split('|').filter { it.isNotBlank() }, (r.getString(10) ?: "").split('\n').filter { it.isNotBlank() })
    }

    val courses = object : CourseStore {
        override fun get(key: String) = query("SELECT v FROM courses WHERE k=?", key) { it.getString(1) }.firstOrNull()
        override fun put(key: String, value: String) { exec("INSERT OR REPLACE INTO courses(k,v,at) VALUES(?,?,?)", key, value, System.currentTimeMillis()) }
    }
    fun dropCourse(key: String) { exec("DELETE FROM courses WHERE k=?", key) }

    @Synchronized fun saveColumnists(list: List<Columnists.Columnist>) {
        c.autoCommit = false
        try { val now = System.currentTimeMillis(); list.forEach { exec("INSERT OR REPLACE INTO columnists VALUES(?,?,?,?)", it.page, it.name, it.paper, now) }; c.commit() } finally { c.autoCommit = true }
    }
    fun columnists() = query("SELECT name,paper,page FROM columnists ORDER BY paper,name") { Columnists.Columnist(it.getString(1), it.getString(2), it.getString(3)) }
    fun deleteSourceByUrl(url: String) { sources().filter { Text.urlKey(it.url) == Text.urlKey(url) && it.kind == Kind.KOSE }.forEach { delete(it.id) } }

    val outDir: File get() = File(get("outDir", File(System.getProperty("user.home"), "Documents/Benim Gazetem").absolutePath)).apply { mkdirs() }
}
