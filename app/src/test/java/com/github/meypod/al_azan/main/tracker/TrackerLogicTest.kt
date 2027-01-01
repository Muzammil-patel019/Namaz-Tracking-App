package com.github.meypod.al_azan.main.tracker

import com.github.meypod.al_azan.core.domain.model.adhan.Prayer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TrackerLogicTest {
    @Test fun calendarHasMondayFirstRowsAndLeapDays() {
        val feb = calendarSlots(java.time.YearMonth.of(2024, 2))
        assertEquals(35, feb.size)
        assertEquals(1, feb[3]?.dayOfMonth)
        assertEquals(29, feb.filterNotNull().size)
        assertEquals(42, calendarSlots(java.time.YearMonth.of(2026, 3)).size)
    }

    @Test fun challengeIgnoresFutureDaysAndStopsAfterDayForty() {
        val start = LocalDate.of(2026, 2, 1)
        val logs = (0L..50L).map { record(start.plusDays(it).toString(), Prayer.Isha, "Individual") }
        assertEquals(5, challengeCount(logs, start, start.plusDays(4)))
        assertEquals(40, challengeCount(logs, start, start.plusDays(50)))
    }

    @Test fun quietWhenAlreadyLoggedOrRemindedOrLate() {
        assertEquals(true, checkDue(30, false, false))
        assertEquals(false, checkDue(29, false, false))
        assertEquals(false, checkDue(120, false, false))
        assertEquals(false, checkDue(45, true, false))
        assertEquals(false, checkDue(45, false, true))
    }

    @Test fun backupKeepsStatusesAndBalances() {
        val logs = listOf(record("2026-01-01", Prayer.Isha, "Qaza"))
        val balances = listOf(QazaBalance("Asr", 3))
        val csv = historyCsv(logs, balances)
        assertEquals(logs to balances, parseHistory(csv.trimEnd().lineSequence()))
    }

    @Test fun excelKeepsOnlyCompletedFarzWithinFortyDays() {
        val start = LocalDate.of(2026, 1, 1)
        val grid = attendanceGrid(listOf(
            record(start.minusDays(1).toString(), Prayer.Asr, "Individual"),
            record(start.toString(), Prayer.Fajr, "Jamaat"),
            record(start.toString(), Prayer.Dhuhr, "Individual"),
            record(start.toString(), Prayer.Asr, "Late"),
            record(start.toString(), Prayer.Maghrib, "Missed"),
            record(start.toString(), Prayer.Isha, "Excused"),
            record(start.toString(), Prayer.Isha, "Individual", "Sunnah"),
            record(start.plusDays(39).toString(), Prayer.Isha, "Qaza"),
            record(start.plusDays(40).toString(), Prayer.Fajr, "Individual")
        ), start)
        assertEquals(4, grid.sumOf { row -> row.count { it } })
        assertEquals(listOf(true, true, true, false, false), grid.first().toList())
        assertEquals(true, grid.last()[4])
    }

    @Test fun bundledExcelTemplateRoundTrips() {
        val start = LocalDate.of(2026, 1, 1)
        val grid = Array(40) { day -> BooleanArray(5) { prayer -> (day + prayer) % 3 == 0 } }
        val bytes = java.io.ByteArrayOutputStream()
        java.io.File("src/main/assets/attendance-40.xlsx").inputStream().use {
            AttendanceExport.write(it, bytes, start, grid)
        }
        val sheet = AttendanceSheet.read(bytes.toByteArray().inputStream())
        assertEquals(start, sheet.start)
        assertEquals(true, grid.contentDeepEquals(sheet.done))
    }

    @Test fun importUsesDayOffsetsAndLeavesTodayAndFutureBlanksAlone() {
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"))
            val xml = buildString {
                append("<worksheet><sheetData><row><c r='D4'><v>46023</v></c></row><row>")
                listOf("Day", "Date", "Fajr", "Zuhr", "Asr", "Maghrib", "Isha").forEachIndexed { i, title ->
                    append("<c r='${'A' + i}6' t='inlineStr'><is><t>$title</t></is></c>")
                }
                append("</row>")
                for (row in 7..46) {
                    append("<row><c r='A$row'><v>${row - 6}</v></c>")
                    append("<c r='D$row' t='inlineStr'><is><t>✓</t></is></c></row>")
                }
                append("</sheetData></worksheet>")
            }
            zip.write(xml.toByteArray())
            zip.closeEntry()
        }
        val sheet = AttendanceSheet.read(bytes.toByteArray().inputStream())
        val today = sheet.start.plusDays(1)
        val marked = chartRecords(sheet, today, false)
        assertEquals(2, marked.size)
        assertEquals("Dhuhr", marked.first().prayer)
        assertEquals(today.toString(), marked.last().day)
        val withMissed = chartRecords(sheet, today, true)
        assertEquals(4, withMissed.count { it.status == "Missed" && it.day == sheet.start.toString() })
        assertEquals(6, withMissed.size)
    }

    private val header = "date,prayer,kind,status,updated_at_ms,older_qaza_remaining"
    @Test fun restoresLegacyExport() {
        val (logs, balances) = parseHistory(sequenceOf(header, "2026-12-31,Fajr,Farz,Jamaat,1,", "2026-12-31,Witr,Witr,Individual,2,", ",Asr,Older Qaza,,,3"))
        assertEquals(2, logs.size)
        assertEquals("Jamaat", logs.first().status)
        assertEquals(listOf(QazaBalance("Asr", 3)), balances)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsBrokenBalance() {
        parseHistory(sequenceOf(header, ",Asr,Older Qaza,,,-1"))
    }

    private fun record(day: String, prayer: Prayer, status: String, kind: String = "Farz") = PrayerLog(day, prayer.name, kind, status, 0)
    @Test fun qazaCountsOnlyExplicitFarzMissedAndOlderBalance() {
        val rows = listOf(record("2026-12-27", Prayer.Fajr, "Missed"), record("2026-12-28", Prayer.Fajr, "Qaza"), record("2026-12-29", Prayer.Fajr, "Missed", "Sunnah"))
        assertEquals(4, qazaCount(Prayer.Fajr, rows, listOf(QazaBalance("Fajr", 3))))
        assertEquals(0, qazaCount(Prayer.Isha, rows, emptyList()))
    }
    @Test fun unfinishedTodayDoesNotBreakStreak() {
        val date = LocalDate.of(2027, 1, 1)
        val yesterday = trackedPrayers.map { record(date.minusDays(1).toString(), it, "Individual") }
        assertEquals(1, currentStreak(yesterday, date))
        assertEquals(0, currentStreak(emptyList(), date))
    }
}
