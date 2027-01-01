package com.github.meypod.al_azan.main.tracker

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import android.widget.RemoteViews
import com.github.meypod.al_azan.MainActivity
import com.github.meypod.al_azan.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun trackerPrefs(context: Context) = context.getSharedPreferences("tracker_preferences", Context.MODE_PRIVATE)

internal fun historyCsv(logs: List<PrayerLog>, balances: List<QazaBalance>) = buildString {
    appendLine("date,prayer,kind,status,updated_at_ms,older_qaza_remaining")
    logs.forEach { appendLine("${it.day},${it.prayer},${it.kind},${it.status},${it.updatedAt},") }
    balances.forEach { appendLine(",${it.prayer},Older Qaza,,,${it.remaining}") }
}

private fun folder(context: Context) = File(context.noBackupFilesDir, "attendance")
internal fun backups(context: Context) = folder(context).listFiles().orEmpty()
    .filter { it.extension == "csv" }.sortedByDescending { it.name }

private fun snapshot(context: Context, logs: List<PrayerLog>, balances: List<QazaBalance>) {
    if (logs.isEmpty() && balances.isEmpty()) return
    val dir = folder(context)
    dir.mkdirs()
    val day = LocalDate.now()
    val target = File(dir, "$day.csv")
    val bytes = historyCsv(logs, balances).toByteArray()
    if (target.exists()) {
        val old = target.readBytes()
        if (old.contentEquals(bytes)) return
        // Keep the state before a deletion, even on the very first day.
        if (old.count { it == 10.toByte() } > bytes.count { it == 10.toByte() }) {
            writeAtomic(File(dir, "$day-before-delete.csv"), old)
        }
    }
    writeAtomic(target, bytes)
    backups(context).filter { it.name.take(10) < day.minusDays(6).toString() }.forEach { it.delete() }
}

private fun writeAtomic(file: File, data: ByteArray) {
    val atomic = AtomicFile(file)
    val out = atomic.startWrite()
    try {
        out.write(data)
        atomic.finishWrite(out)
    } catch (e: Exception) {
        atomic.failWrite(out)
        throw e
    }
}

internal suspend fun restoreSnapshot(file: File, dao: TrackerDao): Int {
    val (logs, balances) = file.bufferedReader().use { parseHistory(it.lineSequence()) }
    return dao.restore(logs, balances)
}

internal fun openTracker(context: Context) = PendingIntent.getActivity(context, 8172,
    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

internal fun startTrackerSync(context: Context) {
    syncScope.launch {
        val dao = TrackerDatabase.get(context).trackerDao()
        combine(dao.observeLogs(), dao.observeBalances()) { logs, balances -> logs to balances }
            .distinctUntilChanged().collect { (logs, balances) ->
                runCatching { refreshWidget(context, logs) }
                runCatching { cancelRecorded(context, logs) }
                runCatching { snapshot(context, logs, balances) }
            }
    }
}

class AttendanceWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        syncScope.launch {
            try {
                refreshWidget(context, TrackerDatabase.get(context).trackerDao().observeLogs().first())
            } finally { pending?.finish() }
        }
    }
}

private fun refreshWidget(context: Context, logs: List<PrayerLog>) {
    val manager = AppWidgetManager.getInstance(context)
    val ids = manager.getAppWidgetIds(ComponentName(context, AttendanceWidget::class.java))
    if (ids.isEmpty()) return
    val today = LocalDate.now()
    val rows = logs.filter { it.day == today.toString() && it.kind == "Farz" }
    val done = rows.count { it.status in completedStatuses }
    val possible = 5 - rows.count { it.status == "Excused" }
    val views = RemoteViews(context.packageName, R.layout.attendance_widget)
    views.setTextViewText(R.id.attendance_title, "My Namaz   ·   " + today.format(DateTimeFormatter.ofPattern("d MMM")) + "    $done / $possible")
    val cells = intArrayOf(R.id.log_fajr, R.id.log_dhuhr, R.id.log_asr, R.id.log_maghrib, R.id.log_isha)
    trackedPrayers.forEachIndexed { index, prayer ->
        val status = rows.firstOrNull { it.prayer == prayer.name }?.status
        val mark = when (status) {
            in completedStatuses -> "✓"
            "Missed" -> "×"
            "Excused" -> "–"
            else -> "○"
        }
        views.setTextViewText(cells[index], "$mark\n" + context.getString(prayer.stringRes))
        views.setTextColor(cells[index], when (status) {
            in completedStatuses -> 0xFF96FFDC.toInt()
            "Missed" -> 0xFFFFBAAC.toInt()
            else -> 0xFFF0FAFF.toInt()
        })
    }
    views.setOnClickPendingIntent(R.id.attendance_root, openTracker(context))
    manager.updateAppWidget(ids, views)
}
