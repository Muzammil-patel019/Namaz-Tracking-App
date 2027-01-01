package com.github.meypod.al_azan.main.tracker

import android.content.Context
import androidx.room.Database
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

// Each dated prayer has one record. Unrecorded prayers are intentionally not treated as missed.
@Entity(tableName = "prayer_log", primaryKeys = ["day", "prayer", "kind"])
data class PrayerLog(val day: String, val prayer: String, val kind: String, val status: String, val updatedAt: Long)

@Entity(tableName = "qaza_balance")
data class QazaBalance(@PrimaryKey val prayer: String, val remaining: Int)

@Dao
abstract class TrackerDao {
    @Query("SELECT * FROM prayer_log ORDER BY day DESC, prayer")
    abstract fun observeLogs(): Flow<List<PrayerLog>>

    @Query("SELECT * FROM qaza_balance")
    abstract fun observeBalances(): Flow<List<QazaBalance>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun put(log: PrayerLog)

    @Query("DELETE FROM prayer_log WHERE day = :day AND prayer = :prayer AND kind = :kind")
    abstract suspend fun clear(day: String, prayer: String, kind: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putBalance(balance: QazaBalance)

    @Query("SELECT * FROM prayer_log WHERE prayer = :prayer AND kind = 'Farz' AND status = 'Missed' ORDER BY day LIMIT 1")
    abstract suspend fun oldestMissed(prayer: String): PrayerLog?

    @Query("SELECT * FROM qaza_balance WHERE prayer = :prayer")
    abstract suspend fun balance(prayer: String): QazaBalance?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addMissing(entries: List<PrayerLog>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addBalances(older: List<QazaBalance>): List<Long>

    @Transaction
    open suspend fun restore(entries: List<PrayerLog>, older: List<QazaBalance>): Int =
        addMissing(entries).count { it != -1L } + addBalances(older).count { it != -1L }

    @Transaction
    open suspend fun completeQaza(prayer: String) {
        val entry = oldestMissed(prayer)
        if (entry != null) {
            put(entry.copy(status = "Qaza", updatedAt = System.currentTimeMillis()))
        } else {
            val old = balance(prayer) ?: return
            if (old.remaining > 0) putBalance(old.copy(remaining = old.remaining - 1))
        }
    }
}

@Database(entities = [PrayerLog::class, QazaBalance::class], version = 1, exportSchema = true)
abstract class TrackerDatabase : RoomDatabase() {
    abstract fun trackerDao(): TrackerDao

    companion object {
        @Volatile private var instance: TrackerDatabase? = null
        fun get(context: Context): TrackerDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TrackerDatabase::class.java, "namaz-tracker.db")
                .build().also { instance = it }
        }
    }
}
