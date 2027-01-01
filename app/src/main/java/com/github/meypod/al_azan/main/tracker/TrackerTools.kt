package com.github.meypod.al_azan.main.tracker

import android.Manifest
import android.app.DatePickerDialog
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.github.meypod.al_azan.R
import com.github.meypod.al_azan.core.presentation.components.glassPanel
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

@Composable
private fun GlassGroup(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().animateContentSize().glassPanel(24.dp, colors.surface.luminance() < .4f)
        .background(colors.surface.copy(alpha = .46f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

internal fun challengeCount(logs: List<PrayerLog>, start: LocalDate, today: LocalDate): Int =
    attendanceGrid(logs, start).mapIndexed { index, row ->
        if (start.plusDays(index.toLong()) > today) 0 else row.count { it }
    }.sum()

@Composable
internal fun Challenge(today: LocalDate, logs: List<PrayerLog>) {
    val context = LocalContext.current
    val prefs = remember { trackerPrefs(context) }
    var key by remember { mutableStateOf(prefs.getString("challenge", null)) }
    val start = key?.let { LocalDate.parse(it) }
    fun set(date: LocalDate) {
        key = date.toString()
        prefs.edit().putString("challenge", key).apply()
    }
    GlassGroup {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("40-day challenge", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (start == null) Button(onClick = { set(today) }) { Text("Start") }
            else TextButton(onClick = {
                DatePickerDialog(context, { _, y, m, d -> set(LocalDate.of(y, m + 1, d)) },
                    start.year, start.monthValue - 1, start.dayOfMonth).apply {
                    datePicker.maxDate = System.currentTimeMillis()
                }.show()
            }) { Text("Change start") }
        }
        if (start != null) {
            val count = remember(start, today, logs) { challengeCount(logs, start, today) }
            val end = start.plusDays(39)
            val label = when {
                count == 200 -> "Complete"
                today > end -> "Finished"
                today < start -> "Upcoming"
                else -> "Day ${today.toEpochDay() - start.toEpochDay() + 1} of 40"
            }
            val format = DateTimeFormatter.ofPattern("d MMM")
            Text("$label  ·  ${start.format(format)} – ${end.format(format)}")
            AnimatedContent(count, label = "Challenge score") { Text("$it / 200 prayers", style = MaterialTheme.typography.titleLarge) }
            val progress by animateFloatAsState(count / 200f, tween(450), label = "Challenge")
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().clip(CircleShape))
        }
    }
}

internal fun calendarSlots(month: YearMonth): List<LocalDate?> {
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1
    return List(((offset + month.lengthOfMonth() + 6) / 7) * 7) { i ->
        val day = i - offset + 1
        if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
    }
}

@Composable
internal fun AttendanceCalendar(today: LocalDate, logs: List<PrayerLog>, open: (LocalDate) -> Unit) {
    val current = YearMonth.from(today)
    var key by rememberSaveable { mutableStateOf(current.toString()) }
    val month = YearMonth.parse(key).coerceAtMost(current)
    val days = remember(logs) { logs.filter { it.kind == "Farz" }.groupBy { it.day } }
    GlassGroup {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { key = month.minusMonths(1).toString() }) { Icon(painterResource(R.drawable.arrow_back), "Previous month") }
            TextButton(onClick = { key = current.toString() }) { Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy"))) }
            IconButton(enabled = month < current, onClick = { key = month.plusMonths(1).toString() }) { Icon(painterResource(R.drawable.arrow_forward), "Next month") }
        }
        Row { "MTWTFSS".forEach { ch ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(ch.toString(), style = MaterialTheme.typography.labelSmall) }
        } }
        AnimatedContent(month, label = "Month") { shown ->
            Column {
                calendarSlots(shown).chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth()) {
                        week.forEach { date ->
                            if (date == null) Spacer(Modifier.weight(1f)) else {
                                val records = days[date.toString()].orEmpty()
                                val n = records.count { it.status in completedStatuses }
                                val required = 5 - records.count { it.status == "Excused" }
                                val shade by animateColorAsState(when {
                                    date > today -> Color.Transparent
                                    required > 0 && n == required -> Color(0x5534C891)
                                    records.any { it.status == "Missed" } -> Color(0x55F57369)
                                    n > 0 -> Color(0x55F6B446)
                                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = .05f)
                                }, label = "Day status")
                                Box(Modifier.weight(1f).height(44.dp).padding(2.dp)
                                    .clip(CircleShape).background(shade)
                                    .then(if (date == today) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                    .semantics { contentDescription = "$date, $n of $required completed" }
                                    .clickable(enabled = date <= today) { open(date) }, contentAlignment = Alignment.Center) {
                                    Text(date.dayOfMonth.toString(), color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (date > today) .35f else 1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        Text("Green · complete     Gold · partial     Red · missed", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun TrackerOptions(ready: Boolean, dao: TrackerDao, files: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val prefs = remember { trackerPrefs(context) }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(prefs.getBoolean("nudges", false)) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    fun enable(value: Boolean) {
        enabled = value && canNotify(context)
        if (value && !enabled) Toast.makeText(context, "Allow My Namaz notifications in Android settings.", Toast.LENGTH_LONG).show()
        setNudges(context, enabled)
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enable(true) }
    GlassGroup {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Smart reminders", style = MaterialTheme.typography.titleMedium)
                Text(if (ready) "One gentle check-in after each unrecorded prayer. Tap Prayed to log it."
                    else "Set up Times to receive prayer reminders.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = enabled, enabled = ready || enabled, onCheckedChange = {
                if (it && Build.VERSION.SDK_INT >= 33 && !canNotify(context)) request.launch(Manifest.permission.POST_NOTIFICATIONS)
                else enable(it)
            })
        }
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (expanded) "Hide backup & files" else "Backup & files")
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Automatic local backups", style = MaterialTheme.typography.titleSmall)
                Text("Keeps up to 7 days of prayer history and Qaza balances on this device. Export CSV before uninstalling.", style = MaterialTheme.typography.bodySmall)
                var snapshots by remember { mutableStateOf(emptyList<java.io.File>()) }
                var selected by remember { mutableStateOf<java.io.File?>(null) }
                LaunchedEffect(Unit) { snapshots = withContext(Dispatchers.IO) { backups(context) } }
                snapshots.forEach { file ->
                    TextButton(onClick = { selected = file }) { Text("Restore · " + file.nameWithoutExtension) }
                }
                selected?.let { file ->
                    AlertDialog(onDismissRequest = { selected = null }, title = { Text("Restore ${file.nameWithoutExtension}?") },
                        text = { Text("Only missing prayers and balances will be added. Existing entries stay unchanged.") },
                        confirmButton = { TextButton(onClick = {
                            selected = null
                            scope.launch {
                                val msg = try {
                                    val count = withContext(Dispatchers.IO) { restoreSnapshot(file, dao) }
                                    "Restored $count records"
                                } catch (_: Exception) { "Could not read backup" }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        }) { Text("Restore") } }, dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } })
                }
                files()
            }
        }
    }
}
