package com.github.meypod.al_azan.main.tracker

import com.github.meypod.al_azan.core.presentation.components.GlassSky
import com.github.meypod.al_azan.core.presentation.components.glassEdge
import com.github.meypod.al_azan.core.presentation.components.glassPanel
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlin.math.roundToInt
import android.app.DatePickerDialog
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.flow.first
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
    val logs by remember(dao) { dao.observeLogs() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val balances by remember(dao) { dao.observeBalances() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var chart by remember { mutableStateOf<AttendanceSheet?>(null) }
    var busy by remember { mutableStateOf(false) }
    val openChart = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                chart = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { AttendanceSheet.read(it) }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Choose a 40-day Namaz Excel chart (.xlsx) with ✓ marks.", Toast.LENGTH_LONG).show()
            } finally { busy = false }
        }
    }
    chart?.let { sheet ->
        var markMissed by remember(sheet) { mutableStateOf(false) }
        val cutoff = LocalDate.now()
        val entries = remember(sheet, cutoff, markMissed) {
            chartRecords(sheet, cutoff, markMissed)
        }
        val recorded = remember(logs) { logs.filter { it.kind == "Farz" }.map { it.day to it.prayer }.toSet() }
        val newCount = entries.count { (it.day to it.prayer) !in recorded }
        val format = DateTimeFormatter.ofPattern("d MMM yyyy")
        AlertDialog(
            onDismissRequest = { chart = null },
            title = { Text("Import 40-day chart?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${sheet.start.format(format)} – ${sheet.start.plusDays(39).format(format)}")
                    Text("${sheet.checked} checked · ${200 - sheet.checked} blank")
                    Text("✓ saves a Farz prayer as Individual. Future dates and existing records are skipped.")
                    if (sheet.checked < 200) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = markMissed, onCheckedChange = { markMissed = it })
                            Text("Count past blanks as Missed (adds to Qaza)")
                        }
                    }
                    Text("$newCount new records", fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                TextButton(enabled = newCount > 0 && !busy, onClick = {
                    chart = null
                    busy = true
                    scope.launch {
                        val message = try {
                            val count = dao.restore(entries, emptyList())
                            "Imported $count prayers. Existing entries kept."
                        } catch (e: Exception) { "Could not import chart." }
                        finally { busy = false }
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { chart = null }) { Text("Cancel") } }
        )
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    val stream = requireNotNull(context.contentResolver.openInputStream(uri))
                    val (entries, older) = stream.bufferedReader().use { parseHistory(it.lineSequence()) }
                    val count = dao.restore(entries, older)
                    "Restored $count records. Existing entries kept."
                }
            } catch (e: Exception) { "Could not restore. Choose a My Namaz CSV." }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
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
    var exportStart by rememberSaveable { mutableStateOf(today.minusDays(39).toString()) }
    var showExcel by rememberSaveable { mutableStateOf(false) }
    val saveChart = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        if (uri != null) {
            val start = LocalDate.parse(exportStart)
            busy = true
            scope.launch {
                val message = try {
                    withContext(Dispatchers.IO) {
                        val done = attendanceGrid(dao.observeLogs().first(), start)
                        context.assets.open("attendance-40.xlsx").use { template ->
                            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                                AttendanceExport.write(template, out, start, done)
                            }
                        }
                    }
                    "Excel attendance saved"
                } catch (e: Exception) { "Could not save Excel file. Try a different folder." }
                finally { busy = false }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }
    if (showExcel) {
        val start = LocalDate.parse(exportStart)
        val format = DateTimeFormatter.ofPattern("d MMM yyyy")
        val total = remember(logs, start) { attendanceGrid(logs, start).sumOf { row -> row.count { it } } }
        AlertDialog(
            onDismissRequest = { showExcel = false },
            title = { Text("Export 40-day attendance") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${start.format(format)} – ${start.plusDays(39).format(format)}")
                    OutlinedButton(onClick = {
                        DatePickerDialog(context, { _, y, m, d ->
                            exportStart = LocalDate.of(y, m + 1, d).toString()
                        }, start.year, start.monthValue - 1, start.dayOfMonth).apply {
                            datePicker.maxDate = System.currentTimeMillis()
                        }.show()
                    }) { Text("Change start date") }
                    Text("$total / 200 completed", fontWeight = FontWeight.SemiBold)
                    Text("Individual, Jamaat, Late and completed Qaza count as ✓. Other cells stay blank. Use CSV to keep exact statuses.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showExcel = false
                    saveChart.launch("Namaz-40-days-$start.xlsx")
                }) { Text("Save Excel") }
            },
            dismissButton = { TextButton(onClick = { showExcel = false }) { Text("Cancel") } }
        )
    }
    var dayKey by rememberSaveable { mutableStateOf(today.toString()) }
    var previousToday by rememberSaveable { mutableStateOf(today.toString()) }
    LaunchedEffect(today) {
        // Follow midnight only when the user was looking at today, not at history.
        if (dayKey == previousToday) dayKey = today.toString()
        previousToday = today.toString()
    }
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
    val eligible = 5 - excused
    val remaining = eligible - completed
    val allQaza = trackedPrayers.sumOf { p -> qazaCount(p, logs, balances) }
    fun saveStatus(prayer: Prayer, status: String) {
        val date = day.toString()
        scope.launch {
            try {
                if (status == "Unrecorded") dao.clear(date, prayer.name, "Farz")
                else dao.put(PrayerLog(date, prayer.name, "Farz", status, System.currentTimeMillis()))
                if (status in completedStatuses) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            } catch (e: Exception) { Toast.makeText(context, "Could not save prayer", Toast.LENGTH_SHORT).show() }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val darkGlass = scheme.surface.luminance() < .4f
    val pane = if (darkGlass) Color(0x99142B36) else Color(0x9CFFFFFF)
    val outline = glassEdge(darkGlass)
    val phase by animateFloatAsState(tab / 3f, tween(560), label = "sky position")
    Box(Modifier.fillMaxSize()) {
    GlassSky(darkGlass, phase)
    Scaffold(containerColor = Color.Transparent, contentColor = scheme.onSurface, bottomBar = {
        GlassDock(tabs, icons, tab, darkGlass, pane) { index ->
            tab = index
            if (index == 0) dayKey = today.toString()
            if (index == 0 || index == 3) onAction(HomeUiAction.OnShowTodayClick)
        }
    }) { padding ->
        AnimatedContent(targetState = tab, transitionSpec = {
            val direction = if (targetState > initialState) 1 else -1
            (fadeIn(tween(205, 45)) + androidx.compose.animation.slideInHorizontally(tween(285)) { direction * it / 10 })
                .togetherWith(fadeOut(tween(125)) + androidx.compose.animation.slideOutHorizontally(tween(190)) { -direction * it / 14 })
        }, label = "Tab transition") { page ->
        if (page == 3) {
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) { HomeScreen(home, onAction) }
        } else {
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("My Namaz", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.sp)
                        Text(when(page) { 1 -> "Qaza"; 2 -> "Your progress"; else -> if (day == today) "Today" else "Prayer log" }, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Serif)
                    }
                    IconButton(onClick = { onAction(HomeUiAction.OnSettingsLinkClick) }) { Icon(painterResource(R.drawable.settings), "Settings") }
                }
                when (page) {
                    0 -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { dayKey = day.minusDays(1).toString() }) { Icon(painterResource(R.drawable.arrow_back), "Previous day") }
                            TextButton(onClick = {
                                DatePickerDialog(context, { _, y, m, d -> dayKey = LocalDate.of(y, m + 1, d).coerceAtMost(today).toString() }, day.year, day.monthValue - 1, day.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
                            }) { Text(if (day == today) "Today · ${day.format(DateTimeFormatter.ofPattern("d MMM"))}" else day.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy"))) }
                            IconButton(enabled = day < today, onClick = { dayKey = day.plusDays(1).toString() }) { Icon(painterResource(R.drawable.arrow_forward), "Next day") }
                        }
                        TrackerHero {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("Farz prayers", style = MaterialTheme.typography.labelLarge)
                                    AnimatedMetric("$completed / $eligible", MaterialTheme.typography.displaySmall)
                                    Text(when {
                                        eligible == 0 -> "All prayers excused"
                                        remaining == 0 -> "All recorded prayers complete"
                                        else -> "$remaining remaining"
                                    }, style = MaterialTheme.typography.bodyMedium)
                                    if (excused > 0 && eligible > 0) Text("$excused excused", style = MaterialTheme.typography.labelMedium)
                                }
                                val progress by animateFloatAsState(
                                    if (eligible == 0) 0f else completed.toFloat() / eligible,
                                    tween(420, easing = FastOutSlowInEasing), label = "daily completion"
                                )
                                Box(contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(80.dp), strokeWidth = 7.dp,
                                        color = Color.White, trackColor = Color.White.copy(alpha = 0.22f))
                                    Text(if (eligible == 0) "—" else "${(completed * 100) / eligible}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                trackedPrayers.forEachIndexed { index, prayer ->
                                    val status = farz.firstOrNull { it.prayer == prayer.name }?.status ?: "Unrecorded"
                                    val tint by animateColorAsState(
                                        when (status) {
                                            in completedStatuses -> Color.White
                                            "Missed" -> Color(0xFFFFB69C)
                                            "Excused" -> Color.White.copy(alpha = .42f)
                                            else -> Color.White.copy(alpha = .14f)
                                        },
                                        tween(220, delayMillis = index * 35), label = "prayer segment"
                                    )
                                    Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(tint))
                                }
                            }
                        }
                        if (day == today) {
                            val next = home.nextShariaTime
                            if (next != null) Surface(shape = RoundedCornerShape(16.dp), border = outline, color = pane, contentColor = scheme.onSurface) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(painterResource(R.drawable.alarm), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(if (next.prayer.isNonPrayer) "Up next" else "Next prayer", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(next.prayer.i18n(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(home.countdownText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            if (!home.isCalculationConfigured) OutlinedButton(onClick = { onAction(HomeUiAction.OnLocationTextClick) }) { Text("Set location for prayer timings") }
                        }
                        trackedPrayers.forEach { prayer ->
                            val status = farz.firstOrNull { it.prayer == prayer.name }?.status ?: "Unrecorded"
                            val time = if (day == today && Instant.ofEpochMilli(home.viewingInstant.toEpochMilliseconds()).atZone(ZoneId.systemDefault()).toLocalDate() == today) home.shariaTimes?.forPrayer(prayer)?.let {
                                Instant.ofEpochMilli(it.toEpochMilliseconds()).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if (home.is24Hour) "HH:mm" else "h:mm a", Locale.getDefault()))
                            } else null
                            PrayerStatusCard(
                                prayer = prayer, name = prayer.i18n(), time = time, status = status,
                                onDetails = { editing = prayer },
                                onCheck = { checked ->
                                    if (checked && status == "Unrecorded") saveStatus(prayer, "Individual") else editing = prayer
                                }
                            )
                        }
                        if (day != today) TextButton(onClick = { dayKey = today.toString() }) { Text("Return to today") }
                        OutlinedButton(onClick = { showExtras = !showExtras }, modifier = Modifier.fillMaxWidth()) { Text(if (showExtras) "Hide optional worship" else "Optional worship · Sunnah, Witr & more") }
                        AnimatedVisibility(showExtras, enter = fadeIn(tween(180)) + expandVertically(tween(240)), exit = fadeOut(tween(120)) + shrinkVertically(tween(200))) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                optionalKinds.forEach { kind ->
                                    if (kind == "Sunnah") {
                                        trackedPrayers.forEach { prayer ->
                                            OptionalRow("${prayer.i18n()} Sunnah", dayLogs.any { it.prayer == prayer.name && it.kind == kind }) { checked ->
                                                scope.launch {
                                                    if (checked) dao.put(PrayerLog(day.toString(), prayer.name, kind, "Individual", System.currentTimeMillis()))
                                                    else dao.clear(day.toString(), prayer.name, kind)
                                                }
                                            }
                                        }
                                    } else {
                                        OptionalRow(kind, dayLogs.any { it.kind == kind }) { checked ->
                                            scope.launch {
                                                if (checked) dao.put(PrayerLog(day.toString(), kind, kind, "Individual", System.currentTimeMillis()))
                                                else dao.clear(day.toString(), kind, kind)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        TrackerHero {
                            Text("Outstanding Qaza", style = MaterialTheme.typography.labelLarge)
                            AnimatedMetric(allQaza.toString(), MaterialTheme.typography.displayMedium)
                            Text("Includes marked missed prayers and your older balance.", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (allQaza > 0) {
                            Card(shape = RoundedCornerShape(20.dp), border = outline, colors = CardDefaults.cardColors(containerColor = pane, contentColor = scheme.onSurface)) {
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
                            Card(shape = RoundedCornerShape(20.dp), border = outline, colors = CardDefaults.cardColors(containerColor = pane, contentColor = scheme.onSurface)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) { Text(prayer.i18n(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); AnimatedMetric("$count remaining", MaterialTheme.typography.titleMedium) }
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
                        TrackerHero {
                            Text("Recorded prayer progress", style = MaterialTheme.typography.labelLarge)
                            AnimatedMetric("$done completed", MaterialTheme.typography.headlineLarge)
                            Text("$jamaat Jamaat · $missed missed · $exempt excused")
                            Text("$unknown unrecorded — not counted as missed", style = MaterialTheme.typography.bodySmall)
                            TrackerProgressBar(done.toFloat() / (period * 5 - exempt).coerceAtLeast(1))
                        }
                        trackedPrayers.forEach { prayer ->
                            val subset = records.filter { it.prayer == prayer.name }
                            val n = subset.count { it.status in completedStatuses }
                            val eligible = (period - subset.count { it.status == "Excused" }).coerceAtLeast(1)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth()) { Text(prayer.i18n(), Modifier.weight(1f)); Text("$n / $eligible") }
                                TrackerProgressBar(n.toFloat() / eligible)
                            }
                        }
                        Text("Current streak: ${currentStreak(logs, today)} days", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(enabled = !busy, onClick = {
                            exportStart = today.minusDays(39).toString()
                            showExcel = true
                        }, modifier = Modifier.fillMaxWidth()) { Text("Export 40-day Excel chart (.xlsx)") }
                        OutlinedButton(onClick = { exportLauncher.launch("my-namaz-history.csv") }, modifier = Modifier.fillMaxWidth()) { Text("Export history (CSV)") }
                        OutlinedButton(onClick = { restore.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Restore missing records from CSV") }
                        OutlinedButton(enabled = !busy, onClick = { openChart.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (busy) "Working…" else "Import 40-day Excel chart (.xlsx)")
                        }
                        Text("Recent history", style = MaterialTheme.typography.titleLarge)
                        (0L..13L).forEach { offset ->
                            val date = today.minusDays(offset)
                            val entries = logs.filter { it.day == date.toString() && it.kind == "Farz" }
                            OutlinedCard(onClick = { dayKey = date.toString(); tab = 0 }, shape = RoundedCornerShape(18.dp), border = outline, colors = CardDefaults.outlinedCardColors(containerColor = pane, contentColor = scheme.onSurface)) {
                                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(date.format(DateTimeFormatter.ofPattern("EEE, d MMM")), Modifier.weight(1f)); Text("${entries.count { it.status in completedStatuses }} / ${5 - entries.count { it.status == "Excused" }}")
                                }
                            }
                        }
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

/** Tonal hero with a quiet radial glow inspired by Earshot's status panel. */
@Composable
private fun TrackerHero(content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(modifier = Modifier.glassPanel(28.dp, scheme.surface.luminance() < .4f),
        shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color(0xCB004F5B), contentColor = Color.White)) {
        Column(
            Modifier.fillMaxWidth().background(
                Brush.linearGradient(listOf(Color.White.copy(alpha = .17f), Color.Transparent, Color(0x3332D6CD)))
            ).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content
        )
    }
}

@Composable
private fun AnimatedMetric(value: String, style: androidx.compose.ui.text.TextStyle) {
    AnimatedContent(
        targetState = value,
        transitionSpec = { fadeIn(tween(190)) togetherWith fadeOut(tween(100)) },
        label = "metric"
    ) { shown -> Text(shown, style = style, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun TrackerProgressBar(value: Float) {
    val progress by animateFloatAsState(value.coerceIn(0f, 1f), tween(420, easing = FastOutSlowInEasing), label = "progress bar")
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = LocalContentColor.current, trackColor = LocalContentColor.current.copy(alpha = .16f))
}

@Composable
private fun PrayerStatusCard(prayer: Prayer, name: String, time: String?, status: String, onDetails: () -> Unit, onCheck: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val done = status in completedStatuses
    val statusColor = when (status) {
        "Missed" -> scheme.error
        "Excused", "Unrecorded" -> scheme.onSurfaceVariant
        else -> scheme.primary
    }
    val background by animateColorAsState(
        if (done) lerp(scheme.surfaceContainer, scheme.primary, .13f).copy(alpha = .74f)
        else if (scheme.surface.luminance() < .4f) Color(0x99142B36) else Color(0x94FFFFFF),
        tween(220), label = "prayer background"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .985f else 1f, spring(dampingRatio = .84f, stiffness = 500f), label = "card press")
    Card(
        onClick = onDetails,
        modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
            .glassPanel(22.dp, scheme.surface.luminance() < .4f),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = background, contentColor = scheme.onSurface),
        interactionSource = interaction
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 5.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            SkyIcon(prayer, done)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (time != null) Text(time, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Surface(shape = RoundedCornerShape(50), color = statusColor.copy(alpha = .10f), contentColor = statusColor) {
                Text(if (status == "Unrecorded") "Not logged" else status, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
            Checkbox(checked = done, onCheckedChange = onCheck, modifier = Modifier.semantics { contentDescription = if (status == "Unrecorded") "Mark $name complete" else "Change $name status" })
        }
    }
}

/** A horizon, high sun, afternoon sun, sunset and crescent identify the five rows. */
@Composable
private fun SkyIcon(prayer: Prayer, done: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val ink by animateColorAsState(if (done) scheme.primary else scheme.onSurfaceVariant, tween(210), label = "sky ink")
    val lift by animateFloatAsState(if (done) 1f else 0f, spring(dampingRatio = .78f, stiffness = 320f), label = "sky lift")
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        val stroke = Stroke(1.65f * u, cap = StrokeCap.Round)
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(a: Float, b: Float, c: Float, d: Float) =
            drawLine(ink, point(a, b), point(c, d), stroke.width, StrokeCap.Round)
        when (prayer) {
            Prayer.Isha -> {
                val moon = androidx.compose.ui.graphics.Path().apply {
                    moveTo(13f * u, 3f * u)
                    cubicTo(-2f * u, 5f * u, 4f * u, 26f * u, 19f * u, 19f * u)
                    cubicTo(10f * u, 18f * u, 7f * u, 10f * u, 13f * u, 3f * u)
                    close()
                }
                drawPath(moon, ink, style = stroke)
                drawCircle(ink, (1.2f + .6f * lift) * u, point(18f, 7f))
            }
            Prayer.Fajr, Prayer.Maghrib -> {
                val y = 15f - lift
                drawArc(ink, 180f, 180f, false, point(7f, y - 5f), androidx.compose.ui.geometry.Size(10f * u, 10f * u), style = stroke)
                line(2f, 16f, 22f, 16f)
                line(6f, 20f, 18f, 20f)
                line(4f, 7f, 5.5f, 8.5f)
                line(20f, 7f, 18.5f, 8.5f)
                val tip = if (prayer == Prayer.Fajr) 2f else 7f
                val tail = 9f - tip
                line(12f, tip, 12f, tail)
                line(10f, 4.5f, 12f, tip)
                line(14f, 4.5f, 12f, tip)
            }
            else -> {
                val y = if (prayer == Prayer.Asr) 10f else 12f
                drawCircle(ink, (3.6f + lift * .7f) * u, point(12f, y), style = stroke)
                repeat(8) { i ->
                    val angle = i * Math.PI / 4
                    val x = kotlin.math.cos(angle).toFloat()
                    val dy = kotlin.math.sin(angle).toFloat()
                    line(12f + x * 6.5f, y + dy * 6.5f, 12f + x * 8.6f, y + dy * 8.6f)
                }
                if (prayer == Prayer.Asr) line(4f, 22f, 20f, 22f)
            }
        }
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


@Composable
private fun GlassDock(labels: List<String>, icons: List<Int>, selected: Int, dark: Boolean, pane: Color, select: (Int) -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val action by rememberUpdatedState(select)
    var drag by remember { mutableStateOf<Float?>(null) }
    val position by animateFloatAsState(drag ?: selected.toFloat(),
        spring(dampingRatio = .75f, stiffness = if (drag == null) 420f else 1400f), label = "Glass lens")
    val stretch by animateFloatAsState(if (drag == null) 1f else 1.09f, spring(), label = "Lens stretch")
    BoxWithConstraints(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)
        .fillMaxWidth().glassPanel(36.dp, dark).background(pane).padding(4.dp)
        .pointerInput(rtl, labels.size) {
            fun follow(x: Float) {
                val fraction = x / size.width.coerceAtLeast(1)
                drag = ((if (rtl) 1f - fraction else fraction) * labels.size - .5f).coerceIn(0f, labels.lastIndex.toFloat())
            }
            detectHorizontalDragGestures(
                onDragStart = { follow(it.x) },
                onDragCancel = { drag = null },
                onDragEnd = { drag?.let { action(it.roundToInt()) }; drag = null },
                onHorizontalDrag = { change, _ -> change.consume(); follow(change.position.x) }
            )
        }) {
        val cell = maxWidth / labels.size
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset { IntOffset((position * cell.toPx()).roundToInt(), 0) }
                .width(cell).fillMaxHeight().graphicsLayer { scaleX = stretch }
                .glassPanel(32.dp, dark).background(Color.White.copy(alpha = if (dark) .14f else .48f)))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            labels.forEachIndexed { i, label ->
                val active = (drag?.roundToInt() ?: selected) == i
                val scale by animateFloatAsState(if (active) 1.12f else 1f, spring(.65f, 480f), label = "Icon lift")
                val tint by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, label = "Icon tint")
                Column(Modifier.weight(1f).clip(CircleShape).selectable(selected == i, role = Role.Tab, onClick = { select(i) })
                    .heightIn(min = 56.dp).padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(painterResource(icons[i]), null, Modifier.size(22.dp).graphicsLayer { scaleX = scale; scaleY = scale }, tint = tint)
                    Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
                }
            }
        }
    }
}

internal fun parseHistory(lines: Sequence<String>): Pair<List<PrayerLog>, List<QazaBalance>> {
    val rows = lines.iterator()
    require(rows.next().removePrefix("\uFEFF") == "date,prayer,kind,status,updated_at_ms,older_qaza_remaining")
    val entries = mutableListOf<PrayerLog>()
    val older = mutableListOf<QazaBalance>()
    val names = trackedPrayers.map { it.name }
    for (row in rows) {
        require(row.length < 200 && entries.size + older.size < 100000)
        val fields = row.split(',')
        require(fields.size == 6)
        val (day, prayer, kind, status, stamp) = fields
        if (kind == "Older Qaza") {
            require(prayer in names && day.isEmpty() && status.isEmpty() && stamp.isEmpty())
            older.add(QazaBalance(prayer, fields[5].toInt().also { require(it >= 0) }))
        } else {
            require(LocalDate.parse(day).toString() == day && fields[5].isEmpty())
            require(if (kind == "Farz") prayer in names && status in prayerStatuses && status != "Unrecorded"
                else kind in optionalKinds && status == "Individual" && (if (kind == "Sunnah") prayer in names else prayer == kind))
            entries.add(PrayerLog(day, prayer, kind, status, stamp.toLong()))
        }
    }
    return entries to older
}

internal fun chartRecords(sheet: AttendanceSheet, today: LocalDate, markMissed: Boolean): List<PrayerLog> {
    val timestamp = System.currentTimeMillis()
    return buildList {
        for ((offset, row) in sheet.done.withIndex()) {
            val date = sheet.start.plusDays(offset.toLong())
            if (date > today) break
            for ((index, checked) in row.withIndex()) {
                if (!checked && (!markMissed || date == today)) continue
                add(PrayerLog(date.toString(), trackedPrayers[index].name, "Farz",
                    if (checked) "Individual" else "Missed", timestamp))
            }
        }
    }
}

internal fun attendanceGrid(logs: List<PrayerLog>, start: LocalDate): Array<BooleanArray> {
    val grid = Array(40) { BooleanArray(5) }
    for (entry in logs) {
        if (entry.kind != "Farz" || entry.status !in completedStatuses) continue
        val index = LocalDate.parse(entry.day).toEpochDay() - start.toEpochDay()
        if (index !in 0L..39L) continue
        val column = trackedPrayers.indexOfFirst { it.name == entry.prayer }
        if (column >= 0) grid[index.toInt()][column] = true
    }
    return grid
}
