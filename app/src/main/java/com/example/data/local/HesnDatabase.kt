package com.example.data.local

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

@Entity(tableName = "wireguard_profiles")
data class WireGuardProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val endpointHost: String,
    val rawConfig: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "session_history")
data class SessionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val serverName: String,
    val serverIp: String,
    val protocol: String,
    val startedAtMillis: Long,
    val durationSeconds: Long,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val dnsQueriesEncrypted: Long,
    val trackersBlocked: Long
)

@Entity(tableName = "favorite_relays")
data class FavoriteRelayEntity(
    @PrimaryKey val ip: String,
    val hostName: String,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface WireGuardProfileDao {
    @Query("SELECT * FROM wireguard_profiles ORDER BY createdAtMillis DESC")
    fun getAllProfiles(): Flow<List<WireGuardProfileEntity>>

    @Query("SELECT * FROM wireguard_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: Int): WireGuardProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: WireGuardProfileEntity): Long

    @Query("DELETE FROM wireguard_profiles WHERE id = :id")
    suspend fun deleteById(id: Int)
}

@Dao
interface SessionHistoryDao {
    @Query("SELECT * FROM session_history ORDER BY startedAtMillis DESC LIMIT 50")
    fun getRecentSessions(): Flow<List<SessionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: SessionHistoryEntity)

    @Query("DELETE FROM session_history")
    suspend fun clearAll()
}

@Dao
interface FavoriteRelayDao {
    @Query("SELECT ip FROM favorite_relays")
    fun getFavoriteIps(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(item: FavoriteRelayEntity)

    @Query("DELETE FROM favorite_relays WHERE ip = :ip")
    suspend fun removeFavorite(ip: String)
}

@Database(
    entities = [
        WireGuardProfileEntity::class,
        SessionHistoryEntity::class,
        FavoriteRelayEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class HesnDatabase : RoomDatabase() {
    abstract fun wireGuardProfileDao(): WireGuardProfileDao
    abstract fun sessionHistoryDao(): SessionHistoryDao
    abstract fun favoriteRelayDao(): FavoriteRelayDao

    companion object {
        @Volatile
        private var INSTANCE: HesnDatabase? = null

        fun getInstance(context: Context): HesnDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HesnDatabase::class.java,
                    "hesn_vpn_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
