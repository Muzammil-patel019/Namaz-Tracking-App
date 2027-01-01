package com.github.meypod.al_azan.main.tracker

import android.app.DatePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.meypod.al_azan.R
import com.github.meypod.al_azan.core.domain.model.adhan.Prayer
import com.github.meypod.al_azan.core.domain.model.adhan.i18n
import com.github.meypod.al_azan.main.home.HomeScreen
import com.github.meypod.al_azan.main.home.HomeUiAction
import com.github.meypod.al_azan.main.home.HomeUiState
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val trackedPrayers = listOf(Prayer.Fajr, Prayer.Dhuhr, Prayer.Asr, Prayer.Maghrib, Prayer.Isha)
internal val prayerStatuses = listOf("Individual", "Jamaat", "Late", "Missed", "Qaza", "Excused", "Unrecorded")
internal val completedStatuses = setOf("Individual", "Jamaat", "Late", "Qaza")
private val optionalKinds = listOf("Sunnah", "Witr", "Nafl", "Tahajjud", "Fasting")

@Composable
fun TrackerScreen(home: HomeUiState, onAction: (HomeUiAction) -> Unit) {
    val context = LocalContext.current
    val dao = remember(context) { TrackerDatabase.get(context).trackerDao() }
    val logs by dao.observeLogs().collectAsStateWithLifecycle(initialValue = emptyList())
    val balances by dao.observeBalances().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val data = buildString {
                        appendLine("date,prayer,kind,status,updated_at_ms,older_qaza_remaining")
                        logs.forEach { appendLine("${it.day},${it.prayer},${it.kind},${it.status},${it.updatedAt},") }
                        balances.forEach { appendLine(",${it.prayer},Older Qaza,,,${it.remaining}") }
                    }
                    requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(data) }
                }
                Toast.makeText(context, "Prayer history exported", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) { Toast.makeText(context, "Could not export history", Toast.LENGTH_SHORT).show() }
        }
    }
    val today = Instant.ofEpochMilli(home.currentInstant.toEpochMilliseconds()).atZone(ZoneId.systemDefault()).toLocalDate()
    var dayKey by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(dayKey).coerceAtMost(today)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Prayer?>(null) }
    var balanceEditing by remember { mutableStateOf<Prayer?>(null) }
    var balanceText by remember { mutableStateOf("") }
    var showExtras by rememberSaveable { mutableStateOf(false) }
    var period by rememberSaveable { mutableIntStateOf(30) }
    val trackerPrefs = remember(context) { context.getSharedPreferences("tracker_preferences", android.content.Context.MODE_PRIVATE) }
    var dailyQazaGoal by remember { mutableIntStateOf(trackerPrefs.getInt("daily_qaza_goal", 5).coerceIn(1, 100)) }
    val tabs = listOf("Today", "Qaza", "Progress", "Times")
    val icons = listOf(R.drawable.baseline_check_24, R.drawable.counter, R.drawable.calendar_month_outline, R.drawable.alarm)
    val dayLogs = logs.filter { it.day == day.toString() }
    val farz = dayLogs.filter { it.kind == "Farz" }
    val completed = farz.count { it.status in completedStatuses }
    val excused = farz.count { it.status == "Excused" }
    val remaining = 5 - excused
    val allQaza = trackedPrayers.sumOf { p -> qazaCount(p, logs, balances) }
    fun saveStatus(prayer: Prayer, status: String) {
        val date = day.toString()
        scope.launch {
            try {
                if (status == "Unrecorded") dao.clear(date, prayer.name, "Farz")
                else dao.put(PrayerLog(date, prayer.name, "Farz", status, System.currentTimeMillis()))
            } catch (e: Exception) { Toast.makeText(context, "Could not save prayer", Toast.LENGTH_SHORT).show() }
        }
    }
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, label ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i; if (i == 0 || i == 3) onAction(HomeUiAction.OnShowTodayClick) },
                    icon = { Icon(painterResource(icons[i]), contentDescription = null) }, label = { Text(label) })
            }
        }
    }) { padding ->
        if (tab == 3) {
            Box(Modifier.fillMaxSize().padding(padding)) { HomeScreen(home, onAction) }
        } else Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("My Namaz", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(when(tab) { 1 -> "Missed prayer balance"; 2 -> "Your prayer history"; else -> "Daily prayer tracker" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onAction(HomeUiAction.OnSettingsLinkClick) }) { Icon(painterResource(R.drawable.settings), "Settings") }
            }
            when (tab) {
                0 -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { dayKey = day.minusDays(1).toString() }) { Icon(painterResource(R.drawable.arrow_back), "Previous day") }
                        TextButton(onClick = {
                            DatePickerDialog(context, { _, y, m, d -> dayKey = LocalDate.of(y, m + 1, d).coerceAtMost(today).toString() }, day.year, day.monthValue - 1, day.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
                        }) { Text(if (day == today) "Today · ${day.format(DateTimeFormatter.ofPattern("d MMM"))}" else day.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy"))) }
                        IconButton(enabled = day < today, onClick = { dayKey = day.plusDays(1).toString() }) { Icon(painterResource(R.drawable.arrow_forward), "Next day") }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Farz prayers", style = MaterialTheme.typography.labelLarge)
                                Text("$completed / $remaining", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                                Text(if (excused > 0) "$excused excused" else "${remaining - completed} remaining")
                            }
                            CircularProgressIndicator(progress = { if (remaining == 0) 0f else completed.toFloat() / remaining }, modifier = Modifier.size(70.dp), strokeWidth = 7.dp)
                        }
                    }
                    if (day == today) {
                        val next = home.nextShariaTime
                        if (next != null) Text("Next: ${next.prayer.i18n()} · ${home.countdownText}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                        if (!home.isCalculationConfigured) OutlinedButton(onClick = { onAction(HomeUiAction.OnLocationTextClick) }) { Text("Set location for prayer timings") }
                    }
                    trackedPrayers.forEach { prayer ->
                        val status = farz.firstOrNull { it.prayer == prayer.name }?.status ?: "Unrecorded"
                        val time = if (day == today && Instant.ofEpochMilli(home.viewingInstant.toEpochMilliseconds()).atZone(ZoneId.systemDefault()).toLocalDate() == today) home.shariaTimes?.forPrayer(prayer)?.let {
                            Instant.ofEpochMilli(it.toEpochMilliseconds()).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if (home.is24Hour) "HH:mm" else "h:mm a", Locale.getDefault()))
                        } else null
                        OutlinedCard(onClick = { editing = prayer }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(prayer.i18n(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (time != null) Text(time, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(if (status == "Unrecorded") "Details" else status, modifier = Modifier.padding(start = 8.dp), color = if (status == "Missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                Checkbox(checked = status in completedStatuses, onCheckedChange = { checked ->
                                    if (checked && status == "Unrecorded") saveStatus(prayer, "Individual") else editing = prayer
                                })
                            }
                        }
                    }
                    if (day != today) TextButton(onClick = { dayKey = today.toString() }) { Text("Return to today") }
                    OutlinedButton(onClick = { showExtras = !showExtras }, modifier = Modifier.fillMaxWidth()) { Text(if (showExtras) "Hide optional worship" else "Optional worship · Sunnah, Witr & more") }
                    if (showExtras) optionalKinds.forEach { kind ->
                        if (kind == "Sunnah") trackedPrayers.forEach { prayer ->
                            OptionalRow("${prayer.i18n()} Sunnah", dayLogs.any { it.prayer == prayer.name && it.kind == kind }) { checked ->
                                scope.launch { if (checked) dao.put(PrayerLog(day.toString(), prayer.name, kind, "Individual", System.currentTimeMillis())) else dao.clear(day.toString(), prayer.name, kind) }
                            }
                        } else OptionalRow(kind, dayLogs.any { it.kind == kind }) { checked ->
                            scope.launch { if (checked) dao.put(PrayerLog(day.toString(), kind, kind, "Individual", System.currentTimeMillis())) else dao.clear(day.toString(), kind, kind) }
                        }
                    }
                }
                1 -> {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp)) { Text("Outstanding Qaza"); Text(allQaza.toString(), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold); Text("Includes marked missed prayers and your older balance.") }
                    }
                    if (allQaza > 0) {
                        OutlinedCard {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Daily Qaza goal", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    IconButton(enabled = dailyQazaGoal > 1, onClick = { dailyQazaGoal--; trackerPrefs.edit().putInt("daily_qaza_goal", dailyQazaGoal).apply() }) { Icon(painterResource(R.drawable.minus), "Decrease goal") }
                                    Text(dailyQazaGoal.toString(), fontWeight = FontWeight.Bold)
                                    IconButton(enabled = dailyQazaGoal < 100, onClick = { dailyQazaGoal++; trackerPrefs.edit().putInt("daily_qaza_goal", dailyQazaGoal).apply() }) { Icon(painterResource(R.drawable.add), "Increase goal") }
                                }
                                val days = (allQaza.toLong() + dailyQazaGoal - 1) / dailyQazaGoal
                                Text("About $days days at this pace, with no new missed prayers.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    trackedPrayers.forEach { prayer ->
                        val count = qazaCount(prayer, logs, balances)
                        val historical = balances.firstOrNull { it.prayer == prayer.name }?.remaining ?: 0
                        OutlinedCard {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) { Text(prayer.i18n(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text("$count remaining", fontWeight = FontWeight.Bold) }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { balanceText = historical.toString(); balanceEditing = prayer }) { Text("Older balance: $historical") }
                                    Button(enabled = count > 0, onClick = { scope.launch { dao.completeQaza(prayer.name) } }) { Text("Prayed one") }
                                }
                            }
                        }
                    }
                    Text("Completing Qaza first updates your oldest dated missed prayer, then reduces your older balance. Unrecorded days are never automatically counted as missed.", style = MaterialTheme.typography.bodySmall)
                }
                2 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(7,30,365).forEach { n -> FilterChip(selected = period == n, onClick = { period = n }, label = { Text("$n days") }) } }
                    val start = today.minusDays(period.toLong() - 1)
                    val records = logs.filter { it.kind == "Farz" && it.day >= start.toString() && it.day <= today.toString() }
                    val done = records.count { it.status in completedStatuses }
                    val missed = records.count { it.status == "Missed" }
                    val exempt = records.count { it.status == "Excused" }
                    val jamaat = records.count { it.status == "Jamaat" }
                    val unknown = period * 5 - records.size
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Recorded prayer progress", style = MaterialTheme.typography.titleMedium)
                            Text("$done completed", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                            Text("$jamaat Jamaat · $missed missed · $exempt excused")
                            Text("$unknown unrecorded — not counted as missed")
                            LinearProgressIndicator(progress = { done.toFloat() / (period * 5 - exempt).coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    trackedPrayers.forEach { prayer ->
                        val subset = records.filter { it.prayer == prayer.name }
                        val n = subset.count { it.status in completedStatuses }
                        val eligible = (period - subset.count { it.status == "Excused" }).coerceAtLeast(1)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth()) { Text(prayer.i18n(), Modifier.weight(1f)); Text("$n / $eligible") }
                            LinearProgressIndicator(progress = { n.toFloat() / eligible }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Text("Current streak: ${currentStreak(logs, today)} days", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { exportLauncher.launch("my-namaz-history.csv") }, modifier = Modifier.fillMaxWidth()) { Text("Export history (CSV)") }
                    Text("Recent history", style = MaterialTheme.typography.titleLarge)
                    (0L..13L).forEach { offset ->
                        val date = today.minusDays(offset)
                        val entries = logs.filter { it.day == date.toString() && it.kind == "Farz" }
                        OutlinedCard(onClick = { dayKey = date.toString(); tab = 0 }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(date.format(DateTimeFormatter.ofPattern("EEE, d MMM")), Modifier.weight(1f)); Text("${entries.count { it.status in completedStatuses }} / ${5 - entries.count { it.status == "Excused" }}")
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { prayer ->
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Log ${prayer.i18n()}") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                prayerStatuses.forEach { status ->
                    TextButton(onClick = { saveStatus(prayer, status); editing = null }, modifier = Modifier.fillMaxWidth()) { Text(if (status == "Unrecorded") "Clear record" else status) }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } })
    }
    balanceEditing?.let { prayer ->
        val amount = balanceText.toIntOrNull()
        AlertDialog(onDismissRequest = { balanceEditing = null }, title = { Text("Older ${prayer.i18n()} Qaza") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Enter missed prayers from before you began tracking. Do not include dated missed records."); OutlinedTextField(value = balanceText, onValueChange = { balanceText = it.filter(Char::isDigit).take(8) }, label = { Text("Remaining older prayers") }, singleLine = true) }
        }, confirmButton = { TextButton(enabled = amount != null, onClick = { if (amount != null) scope.launch { dao.putBalance(QazaBalance(prayer.name, amount)) }; balanceEditing = null }) { Text("Save") } }, dismissButton = { TextButton(onClick = { balanceEditing = null }) { Text("Cancel") } })
    }
}

@Composable
private fun OptionalRow(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Checkbox(checked, change); Text(label) }
}

internal fun qazaCount(prayer: Prayer, logs: List<PrayerLog>, balances: List<QazaBalance>): Int =
    logs.count { it.prayer == prayer.name && it.kind == "Farz" && it.status == "Missed" } + (balances.firstOrNull { it.prayer == prayer.name }?.remaining ?: 0)

// Today's incomplete day does not prematurely break a previously earned streak.
internal fun currentStreak(logs: List<PrayerLog>, today: LocalDate): Int {
    val byDate = logs.filter { it.kind == "Farz" }.groupBy { it.day }
    fun complete(date: LocalDate): Boolean {
        val rows = byDate[date.toString()] ?: return false
        return trackedPrayers.all { prayer -> rows.any { it.prayer == prayer.name && (it.status in completedStatuses || it.status == "Excused") } } && rows.any { it.status in completedStatuses }
    }
    var date = if (complete(today)) today else today.minusDays(1)
    var count = 0
    while (complete(date)) { count++; date = date.minusDays(1) }
    return count
}
