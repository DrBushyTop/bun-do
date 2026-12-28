package fi.bundo.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Stored inside the encrypted account database, never in global preferences. */
@Entity(tableName = "reminder_settings")
data class ReminderSettings(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean = false,
    val allTasks: Boolean = false,
    val dateOnlyTime: String = "09:00",
    val revision: Long = 0,
    val permissionAsked: Boolean = false,
)

@Entity(tableName = "reminder_deliveries")
data class ReminderDelivery(@PrimaryKey val key: String, val deliveredAt: Long)

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminder_settings WHERE id = 1")
    suspend fun settings(): ReminderSettings?
    @Query("SELECT * FROM reminder_settings WHERE id = 1")
    fun observeSettings(): Flow<ReminderSettings?>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSettings(value: ReminderSettings)
    @Query("SELECT * FROM reminder_deliveries")
    suspend fun deliveries(): List<ReminderDelivery>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun delivered(values: List<ReminderDelivery>)
    // Reminder keys are hex digests, and a row with one means it was shown. Beside them, without household text:
    // "visible:<key>" stays until the task is handled or the reminder swiped away, "away:<scope>:<task>" tells when
    // it was swiped, "queued:<key>" waits for room, "known:<scope>:<task>" marks tasks this phone has kept track of, and
    // "sound" is the last sound.
    @Query("DELETE FROM reminder_deliveries WHERE `key` IN (:keys)")
    suspend fun forget(keys: List<String>)
    // One row for each time this phone postponed a task: "moved:<scope>:<task>:<when>". Local on purpose.
    @Query("SELECT `key` FROM reminder_deliveries WHERE `key` LIKE 'moved:%'")
    fun observeMoves(): Flow<List<String>>
    @Query("DELETE FROM reminder_deliveries WHERE `key` = (SELECT `key` FROM reminder_deliveries WHERE `key` LIKE :task || ':%' ORDER BY deliveredAt DESC LIMIT 1)")
    suspend fun forgetLastMove(task: String)
}
