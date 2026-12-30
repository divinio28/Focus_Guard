package org.focusguard.app.history

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * The user's reminder for one app: after [limitMinutes] of use in a day, between [fromMinute] and
 * [toMinute] if both are set. No usage is stored, only the last day a reminder was given, so that
 * it is not given twice.
 */
@Entity(tableName = "usage_rules")
data class UsageRuleRecord(
    @PrimaryKey val packageName: String,
    val limitMinutes: Int,
    val fromMinute: Int?,
    val toMinute: Int?,
    val remindedDay: Int,
)

@Dao
interface UsageRuleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(rule: UsageRuleRecord)

    @Query("SELECT * FROM usage_rules ORDER BY packageName")
    fun observeAll(): Flow<List<UsageRuleRecord>>

    @Query("SELECT * FROM usage_rules") suspend fun all(): List<UsageRuleRecord>

    @Query("UPDATE usage_rules SET remindedDay = :day WHERE packageName = :packageName")
    suspend fun reminded(packageName: String, day: Int)

    @Query("DELETE FROM usage_rules WHERE packageName = :packageName")
    suspend fun delete(packageName: String)
}
