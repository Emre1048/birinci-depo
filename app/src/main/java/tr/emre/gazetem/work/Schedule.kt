package tr.emre.gazetem.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.*
import tr.emre.gazetem.core.EditionType
import tr.emre.gazetem.core.Text
import tr.emre.gazetem.data.Repo
import java.time.LocalTime
import java.time.ZonedDateTime

object Scheduler {
    private fun pi(ctx: Context, type: EditionType) = PendingIntent.getBroadcast(ctx, type.ordinal + 10,
        Intent(ctx, AlarmReceiver::class.java).putExtra("type", type.name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun nextTrigger(hhmm: String, now: ZonedDateTime = ZonedDateTime.now(Text.ZONE)): Long {
        val t = runCatching { LocalTime.parse(hhmm.trim().padStart(5, '0')) }.getOrDefault(LocalTime.of(6, 0))
        var at = now.toLocalDate().atTime(t).atZone(Text.ZONE)
        if (!at.isAfter(now.plusSeconds(30))) at = at.plusDays(1)
        return at.toInstant().toEpochMilli()
    }

    fun canExact(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    fun scheduleAll(ctx: Context) {
        val repo = Repo.get(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        for (type in EditionType.values()) {
            val enabled = repo.getBool(if (type == EditionType.SABAH) "autoMorning" else "autoEvening", true)
            val p = pi(ctx, type)
            am.cancel(p)
            if (!enabled) continue
            val at = nextTrigger(if (type == EditionType.SABAH) repo.morningTime() else repo.eveningTime())
            if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        }
    }

    fun enqueue(ctx: Context, type: EditionType, manual: Boolean) {
        val req = OneTimeWorkRequestBuilder<GenWorker>()
            .setInputData(workDataOf("type" to type.name))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, java.util.concurrent.TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("gazete-" + type.name, if (manual) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val type = runCatching { EditionType.valueOf(intent.getStringExtra("type") ?: "") }.getOrDefault(EditionType.SABAH)
        Scheduler.enqueue(ctx, type, manual = false)
        Scheduler.scheduleAll(ctx)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { Scheduler.scheduleAll(ctx) }
}

class GenWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    private fun info(text: String) = if (Build.VERSION.SDK_INT >= 29)
        ForegroundInfo(7, Generator.progressNotification(applicationContext, text), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    else ForegroundInfo(7, Generator.progressNotification(applicationContext, text))

    override fun getForegroundInfo(): ForegroundInfo = info("Başlıyor")

    override fun doWork(): Result {
        val type = runCatching { EditionType.valueOf(inputData.getString("type") ?: "") }.getOrDefault(EditionType.SABAH)
        runCatching { setForegroundAsync(info("Başlıyor")).get() }
        var last = 0L
        return try {
            Generator.run(applicationContext, type) { s ->
                val now = System.currentTimeMillis()
                if (now - last > 1500) { last = now; runCatching { setForegroundAsync(info(s)) } }
            }
            Result.success()
        } catch (e: Throwable) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } finally {
            runCatching { Scheduler.scheduleAll(applicationContext) }
        }
    }
}
