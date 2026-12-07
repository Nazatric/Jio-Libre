package com.jioenhance.mobile.data.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "stb_backups")
data class StbBackupEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val createdAtEpochMs: Long,
    val label: String,
    val deviceSerial: String,
    val deviceModel: String,
    val firmwareVersion: String,
    val sdkInt: Int,
    val presetName: String,
    val snapshotJson: String,
)

@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey
    val fileName: String,
    val displayName: String,
    val packageName: String?,
    val localPath: String,
    val sizeBytes: Long,
    val sha256: String,
    val downloadedAtEpochMs: Long,
    val sourceDescription: String,
    val signatureVerified: Boolean,
)

@Entity(tableName = "shell_history")
data class ShellHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val executedAtEpochMs: Long,
    val deviceHost: String,
    val command: String,
    val exitCode: Int,
    val outputPreview: String,
)

@Dao
interface StbBackupDao {
    @Query("SELECT * FROM stb_backups ORDER BY createdAtEpochMs DESC")
    fun observeAllBackups(): Flow<List<StbBackupEntity>>

    @Query("SELECT * FROM stb_backups ORDER BY createdAtEpochMs DESC")
    suspend fun listAllBackups(): List<StbBackupEntity>

    @Query("SELECT * FROM stb_backups WHERE id = :id LIMIT 1")
    suspend fun getBackupById(id: Long): StbBackupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackup(entity: StbBackupEntity): Long

    @Query("DELETE FROM stb_backups WHERE id = :id")
    suspend fun deleteBackupById(id: Long)
}

@Dao
interface DownloadHistoryDao {
    @Query("SELECT * FROM download_history ORDER BY downloadedAtEpochMs DESC")
    fun observeAllDownloads(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history ORDER BY downloadedAtEpochMs DESC")
    suspend fun listAllDownloads(): List<DownloadHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(entity: DownloadHistoryEntity)

    @Query("DELETE FROM download_history WHERE fileName = :fileName")
    suspend fun deleteDownload(fileName: String)
}

@Dao
interface ShellHistoryDao {
    @Query("SELECT * FROM shell_history ORDER BY executedAtEpochMs DESC LIMIT 100")
    fun observeRecentCommands(): Flow<List<ShellHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCommand(entity: ShellHistoryEntity)

    @Query("DELETE FROM shell_history")
    suspend fun clearHistory()
}

@Database(
    entities = [
        StbBackupEntity::class,
        DownloadHistoryEntity::class,
        ShellHistoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class JioEnhanceDatabase : RoomDatabase() {
    abstract fun backupDao(): StbBackupDao
    abstract fun downloadHistoryDao(): DownloadHistoryDao
    abstract fun shellHistoryDao(): ShellHistoryDao

    companion object {
        @Volatile
        private var instance: JioEnhanceDatabase? = null

        fun getInstance(context: Context): JioEnhanceDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    JioEnhanceDatabase::class.java,
                    "jioenhance_mobile.db",
                ).fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
