package com.example.floodgate.activity

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityDao {
    @Query("SELECT * FROM activity_events WHERE dismissed = 0 ORDER BY timestamp DESC")
    fun feed(): Flow<List<ActivityEvent>>

    @Query("SELECT COUNT(*) FROM activity_events WHERE dismissed = 0 AND isRead = 0")
    fun unreadCount(): Flow<Int>

    /** Existing ids are left untouched (read, dismissed and notified flags survive). Returns -1 for each skipped row. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(events: List<ActivityEvent>): List<Long>

    @Query("SELECT * FROM activity_events WHERE id = :id")
    suspend fun find(id: String): ActivityEvent?

    @Query("UPDATE activity_events SET notified = 1 WHERE id IN (:ids)")
    suspend fun markNotified(ids: List<String>)

    @Query("UPDATE activity_events SET isRead = :read WHERE id = :id")
    suspend fun setRead(id: String, read: Boolean)

    @Query("UPDATE activity_events SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllRead()

    @Query("UPDATE activity_events SET dismissed = 1, isRead = 1 WHERE id = :id")
    suspend fun dismiss(id: String)

    @Query("UPDATE activity_events SET dismissed = 0 WHERE id = :id")
    suspend fun restore(id: String)

    @Query("DELETE FROM activity_events WHERE timestamp < :before")
    suspend fun prune(before: Long)

    @Query("SELECT * FROM device_watch")
    suspend fun watches(): List<DeviceWatch>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveWatches(watches: List<DeviceWatch>)

    /** Rows about floodgates outside [kept]. Rows with no floodgate (account-wide) are never matched. */
    @Query("SELECT * FROM activity_events WHERE deviceId IS NOT NULL AND deviceId NOT IN (:kept)")
    suspend fun otherDevices(kept: List<String>): List<ActivityEvent>

    @Query("DELETE FROM activity_events WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)

    @Query("DELETE FROM device_watch WHERE deviceId NOT IN (:kept)")
    suspend fun dropOtherWatches(kept: List<String>)

    @Query("DELETE FROM activity_events")
    suspend fun clearEvents()

    @Query("DELETE FROM device_watch")
    suspend fun clearWatches()
}

@Database(entities = [ActivityEvent::class, DeviceWatch::class], version = 2, exportSchema = false)
abstract class ActivityDatabase : RoomDatabase() {
    abstract fun dao(): ActivityDao

    companion object {
        @Volatile private var instance: ActivityDatabase? = null

        fun get(context: Context): ActivityDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ActivityDatabase::class.java, "activity.db")
                // The feed is a cache of the server plus local flags; a schema change may start it afresh.
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build().also { instance = it }
        }

        /** Keeps the feed: version 2 only adds the watched risk. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE device_watch ADD COLUMN risk TEXT")
            }
        }

        /** For tests: nothing touches the app's real feed. */
        fun inMemory(context: Context): ActivityDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, ActivityDatabase::class.java).build()
    }
}
