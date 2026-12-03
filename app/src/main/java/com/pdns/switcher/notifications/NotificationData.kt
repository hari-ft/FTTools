package com.pdns.switcher.notifications

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["packageName", "conversation", "sender", "timestamp", "text"], unique = true),
        Index(value = ["packageName", "conversation", "timestamp"]),
    ],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val conversation: String,
    val isGroup: Boolean,
    val sender: String,
    val text: String,
    val timestamp: Long,
    val recordedAt: Long,
    val deleted: Boolean = false,
    val deletedAt: Long? = null,
    val mediaFile: String? = null,
    val mediaMime: String? = null,
)

@Entity(
    tableName = "notifications",
    indices = [Index(value = ["packageName", "postedAt"]), Index(value = ["notificationKey"])],
)
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val notificationKey: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val removedAt: Long? = null,
    val mediaFile: String? = null,
    val mediaMime: String? = null,
)

data class AppSummary(
    val packageName: String,
    val appLabel: String,
    val count: Int,
    val latest: Long,
)

data class ConversationSummary(
    val conversation: String,
    val isGroup: Boolean,
    val count: Int,
    val latest: Long,
    val lastSender: String,
    val lastText: String,
    val deletedCount: Int,
)

@Dao
interface NotificationHistoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessages(messages: List<MessageEntity>): List<Long>

    @Insert
    suspend fun insertNotification(notification: NotificationEntity): Long

    @Query(
        "SELECT * FROM messages WHERE packageName = :packageName AND conversation = :conversation " +
            "AND timestamp BETWEEN :from AND :to",
    )
    suspend fun messagesBetween(packageName: String, conversation: String, from: Long, to: Long): List<MessageEntity>

    @Query("UPDATE messages SET deleted = 1, deletedAt = :at WHERE id IN (:ids)")
    suspend fun markDeleted(ids: List<Long>, at: Long)

    @Query("SELECT * FROM notifications WHERE notificationKey = :key ORDER BY postedAt DESC, id DESC LIMIT 1")
    suspend fun latestForKey(key: String): NotificationEntity?

    @Query("UPDATE notifications SET removedAt = :at WHERE notificationKey = :key AND removedAt IS NULL")
    suspend fun markRemoved(key: String, at: Long)

    @Query(
        "SELECT packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count, MAX(time) AS latest FROM (" +
            "SELECT packageName, appLabel, timestamp AS time FROM messages " +
            "UNION ALL SELECT packageName, appLabel, postedAt AS time FROM notifications" +
            ") GROUP BY packageName ORDER BY latest DESC",
    )
    fun appSummaries(): Flow<List<AppSummary>>

    @Query(
        "SELECT m.conversation AS conversation, MAX(m.isGroup) AS isGroup, COUNT(*) AS count, MAX(m.timestamp) AS latest, " +
            "(SELECT l.sender FROM messages l WHERE l.packageName = m.packageName AND l.conversation = m.conversation " +
            "ORDER BY l.timestamp DESC, l.id DESC LIMIT 1) AS lastSender, " +
            "(SELECT l.text FROM messages l WHERE l.packageName = m.packageName AND l.conversation = m.conversation " +
            "ORDER BY l.timestamp DESC, l.id DESC LIMIT 1) AS lastText, " +
            "SUM(m.deleted) AS deletedCount " +
            "FROM messages m WHERE m.packageName = :packageName GROUP BY m.conversation ORDER BY latest DESC",
    )
    fun conversations(packageName: String): Flow<List<ConversationSummary>>

    @Query("SELECT * FROM messages WHERE packageName = :packageName AND conversation = :conversation ORDER BY timestamp, id")
    fun messages(packageName: String, conversation: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM notifications WHERE packageName = :packageName ORDER BY postedAt DESC, id DESC")
    fun notifications(packageName: String): Flow<List<NotificationEntity>>

    @Query(
        "SELECT * FROM messages WHERE text LIKE :pattern ESCAPE '\\' OR sender LIKE :pattern ESCAPE '\\' " +
            "OR conversation LIKE :pattern ESCAPE '\\' ORDER BY timestamp DESC LIMIT 200",
    )
    fun searchMessages(pattern: String): Flow<List<MessageEntity>>

    @Query(
        "SELECT * FROM notifications WHERE title LIKE :pattern ESCAPE '\\' OR text LIKE :pattern ESCAPE '\\' " +
            "ORDER BY postedAt DESC LIMIT 200",
    )
    fun searchNotifications(pattern: String): Flow<List<NotificationEntity>>

    @Query(
        "SELECT mediaFile FROM messages WHERE mediaFile IS NOT NULL AND timestamp < :cutoff " +
            "UNION ALL SELECT mediaFile FROM notifications WHERE mediaFile IS NOT NULL AND postedAt < :cutoff",
    )
    suspend fun mediaBefore(cutoff: Long): List<String>

    @Query(
        "SELECT mediaFile FROM messages WHERE mediaFile IS NOT NULL AND packageName = :packageName " +
            "UNION ALL SELECT mediaFile FROM notifications WHERE mediaFile IS NOT NULL AND packageName = :packageName",
    )
    suspend fun mediaForApp(packageName: String): List<String>

    @Query(
        "SELECT mediaFile FROM messages WHERE mediaFile IS NOT NULL " +
            "UNION ALL SELECT mediaFile FROM notifications WHERE mediaFile IS NOT NULL",
    )
    suspend fun allMedia(): List<String>

    @Query("DELETE FROM messages WHERE timestamp < :cutoff")
    suspend fun pruneMessages(cutoff: Long)

    @Query("DELETE FROM notifications WHERE postedAt < :cutoff")
    suspend fun pruneNotifications(cutoff: Long)

    @Query("DELETE FROM messages WHERE packageName = :packageName")
    suspend fun clearMessages(packageName: String)

    @Query("DELETE FROM notifications WHERE packageName = :packageName")
    suspend fun clearNotifications(packageName: String)

    @Query("DELETE FROM messages")
    suspend fun clearAllMessages()

    @Query("DELETE FROM notifications")
    suspend fun clearAllNotifications()
}

@Database(entities = [MessageEntity::class, NotificationEntity::class], version = 2, exportSchema = false)
abstract class NotificationHistoryDatabase : RoomDatabase() {
    abstract fun dao(): NotificationHistoryDao

    companion object {
        const val NAME = "notifications.db"

        @Volatile
        private var instance: NotificationHistoryDatabase? = null

        fun get(context: Context): NotificationHistoryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, NotificationHistoryDatabase::class.java, NAME)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                .also { instance = it }
        }
    }
}
