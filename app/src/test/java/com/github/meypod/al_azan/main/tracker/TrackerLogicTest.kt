package com.github.meypod.al_azan.main.tracker

import com.github.meypod.al_azan.core.domain.model.adhan.Prayer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TrackerLogicTest {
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
