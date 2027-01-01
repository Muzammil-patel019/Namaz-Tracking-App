package com.github.meypod.al_azan.main.tracker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.github.meypod.al_azan.R
import com.github.meypod.al_azan.core.domain.model.adhan.timesOrNull
import com.github.meypod.al_azan.core.domain.repository.CalculationSettingsRepository
import com.github.meypod.al_azan.core.domain.repository.FavoriteLocationsRepository
import com.github.meypod.al_azan.core.domain.repository.SettingsRepository
import com.github.meypod.al_azan.core.domain.usecase.GetShariaTimesUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private const val CHANNEL = "attendance_check"
private const val BASE = 78140
private const val WORK = "tracker-smart-reminders"
internal fun canNotify(context: Context): Boolean {
    val manager = NotificationManagerCompat.from(context)
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal fun setNudges(context: Context, enabled: Boolean) {
    trackerPrefs(context).edit().putBoolean("nudges", enabled).apply()
    val scheduler = WorkManager.getInstance(context)
    if (enabled) {
        scheduler.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PrayerCheckWorker>(15, TimeUnit.MINUTES).build())
    } else {
        scheduler.cancelUniqueWork(WORK)
        trackedPrayers.indices.forEach { NotificationManagerCompat.from(context).cancel(CHANNEL, BASE + it) }
    }
}

internal fun cancelRecorded(context: Context, logs: List<PrayerLog>) {
    val today = LocalDate.now().toString()
    trackedPrayers.forEachIndexed { i, prayer ->
        if (logs.any { it.day == today && it.kind == "Farz" && it.prayer == prayer.name }) {
            NotificationManagerCompat.from(context).cancel(CHANNEL, BASE + i)
        }
    }
}

// WorkManager is approximate. A delayed run must not send a backlog of old reminders.
internal fun checkDue(elapsedMinutes: Long, recorded: Boolean, sent: Boolean) =
    elapsedMinutes in 30L..119L && !recorded && !sent

@HiltWorker
class PrayerCheckWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val calculations: CalculationSettingsRepository,
    private val locations: FavoriteLocationsRepository,
    private val settings: SettingsRepository,
    private val timesForDay: GetShariaTimesUseCase,
) : CoroutineWorker(context, params) {
    @android.annotation.SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val context = applicationContext
        val prefs = trackerPrefs(context)
        if (!prefs.getBoolean("nudges", false) || !canNotify(context)) return Result.success()
        val config = calculations.fetch()
        val parameters = config.parameters ?: return Result.success()
        val location = locations.fetch().firstOrNull { it.id == config.locationId } ?: return Result.success()
        val now = Clock.System.now()
        val today = LocalDate.now().toString()
        val times = timesForDay(now, parameters, config.calculationAdjustments,
            settings.fetch().selectedArabicCalendar, location.locationDetail, config.midnightMethod)
            .timesOrNull ?: return Result.success()
        val dao = TrackerDatabase.get(context).trackerDao()
        val rows = dao.observeLogs().first().filter { it.day == today && it.kind == "Farz" }
        val i = trackedPrayers.indices.lastOrNull { times.forPrayer(trackedPrayers[it]) <= now } ?: return Result.success()
        val prayer = trackedPrayers[i]
        val key = "sent_${prayer.name}"
        if (!checkDue((now - times.forPrayer(prayer)).inWholeMinutes,
                rows.any { it.prayer == prayer.name }, prefs.getString(key, null) == today)) return Result.success()
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Prayer check-ins", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(context, PrayerLogReceiver::class.java)
            .setAction("attendance.$today.$i").putExtra("index", i).putExtra("date", today)
        val action = PendingIntent.getBroadcast(context, BASE + i, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.baseline_check_24)
            .setContentTitle(context.getString(prayer.stringRes) + " · My Namaz")
            .setContentText("Already prayed? Tap Prayed to record it as Individual.")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openTracker(context)).setAutoCancel(true)
            .setTimeoutAfter(60 * 60 * 1000L)
            .addAction(R.drawable.baseline_check_24, "Prayed", action).build()
        if (prefs.getBoolean("nudges", false) && canNotify(context)) {
            manager.notify(CHANNEL, BASE + i, notification)
            prefs.edit().putString(key, today).apply()
            cancelRecorded(context, dao.observeLogs().first())
        }
        return Result.success()
    }
}

class PrayerLogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val i = intent.getIntExtra("index", -1)
        val prayer = trackedPrayers.getOrNull(i) ?: return
        val date = intent.getStringExtra("date") ?: return
        if (date != LocalDate.now().toString() || !trackerPrefs(context).getBoolean("nudges", false)) {
            NotificationManagerCompat.from(context).cancel(CHANNEL, BASE + i)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val row = PrayerLog(date, prayer.name, "Farz", "Individual", System.currentTimeMillis())
                TrackerDatabase.get(context).trackerDao().addMissing(listOf(row))
                NotificationManagerCompat.from(context).cancel(CHANNEL, BASE + i)
            } finally { pending.finish() }
        }
    }
}
