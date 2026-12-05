package dev.ping.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DeviceEntity::class, NetworkEntity::class, SpeedTestEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class PingDatabase : RoomDatabase() {
    abstract fun devices(): DeviceDao
    abstract fun networks(): NetworkDao
    abstract fun speedTests(): SpeedTestDao

    companion object {
        fun create(context: Context): PingDatabase =
            Room.databaseBuilder(context, PingDatabase::class.java, "ping.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
