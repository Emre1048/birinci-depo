package tr.emre.gazetem.work

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Google Drive REST yüklemesi (ücretsiz). Google Cloud'da Android OAuth istemcisi gerektirir. */
object Drive {
    private const val SCOPE = "https://www.googleapis.com/auth/drive"

    private fun request(): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    /** Arayüzden: izin gerekiyorsa sonuçta pendingIntent döner. */
    fun authorize(ctx: Context): Task<AuthorizationResult> = Identity.getAuthorizationClient(ctx).authorize(request())

    /** Arka planda: daha önce izin verildiyse belirteci sessizce alır. */
    fun tokenBlocking(ctx: Context): String {
        val r = Tasks.await(authorize(ctx), 60, TimeUnit.SECONDS)
        if (r.hasResolution()) throw IllegalStateException("Drive izni gerekiyor: uygulamada Ayarlar › Drive'a bağlan")
        return r.accessToken ?: throw IllegalStateException("Drive belirteci alınamadı")
    }

    fun upload(token: String, file: File, folderId: String): String {
        val boundary = "gazetem-" + UUID.randomUUID()
        val meta = "{\"name\":${json(file.name)},\"mimeType\":\"application/pdf\"" + (if (folderId.isNotBlank()) ",\"parents\":[${json(folderId.trim())}]" else "") + "}"
        val c = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&supportsAllDrives=true&fields=id").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 30000; c.readTimeout = 120000
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        c.outputStream.use { o ->
            o.write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/pdf\r\n\r\n".toByteArray())
            file.inputStream().use { it.copyTo(o) }
            o.write("\r\n--$boundary--\r\n".toByteArray())
        }
        val code = c.responseCode
        val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        c.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code ${body.take(200)}")
        return Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: ""
    }

    private fun json(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
