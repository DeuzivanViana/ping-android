package dev.ping.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices WHERE networkId = :networkId ORDER BY isOnline DESC, isGateway DESC, isSelf DESC, lastSeen DESC")
    fun observeForNetwork(networkId: String): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices ORDER BY isOnline DESC, lastSeen DESC")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices WHERE id = :id")
    fun observe(id: String): Flow<DeviceEntity?>

    @Query("SELECT * FROM devices WHERE id = :id")
    suspend fun get(id: String): DeviceEntity?

    @Query("SELECT * FROM devices WHERE networkId = :networkId")
    suspend fun listForNetwork(networkId: String): List<DeviceEntity>

    @Upsert
    suspend fun upsert(device: DeviceEntity)

    @Query("UPDATE devices SET isOnline = 0 WHERE networkId = :networkId AND lastSeen < :before")
    suspend fun markOffline(networkId: String, before: Long)

    @Query("UPDATE devices SET customName = :name WHERE id = :id")
    suspend fun rename(id: String, name: String?)

    @Query("UPDATE devices SET customType = :type WHERE id = :id")
    suspend fun setCustomType(id: String, type: String?)

    @Query("UPDATE devices SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE devices SET notes = :notes WHERE id = :id")
    suspend fun setNotes(id: String, notes: String?)

    @Query("UPDATE devices SET openPorts = :ports WHERE id = :id")
    suspend fun setOpenPorts(id: String, ports: String)

    @Query("DELETE FROM devices WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM devices WHERE networkId = :networkId AND isOnline = 0")
    suspend fun deleteOffline(networkId: String)
}

@Dao
interface NetworkDao {
    @Query("SELECT * FROM networks WHERE id = :id")
    suspend fun get(id: String): NetworkEntity?

    @Query("SELECT * FROM networks WHERE id = :id")
    fun observe(id: String): Flow<NetworkEntity?>

    @Upsert
    suspend fun upsert(network: NetworkEntity)
}

@Dao
interface SpeedTestDao {
    @Query("SELECT * FROM speed_tests ORDER BY timestamp DESC LIMIT 100")
    fun observeRecent(): Flow<List<SpeedTestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(test: SpeedTestEntity)

    @Query("DELETE FROM speed_tests")
    suspend fun clear()
}
