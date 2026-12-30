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
import com.example.data.model.ActivityEvent
import com.example.data.model.ChildDevice
import com.example.data.model.LocationPoint
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "child_devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val model: String,
    val androidVersion: String,
    val isOnline: Boolean,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val signalQuality: String,
    val lastSeenAt: Long,
    val antiUninstallEnabled: Boolean,
    val deviceAdminActive: Boolean,
    val pinConfigured: Boolean,
    val pinUpdatedAt: Long,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val speedMps: Float?,
    val addressLabel: String?,
    val locationUpdatedAt: Long,
    val locationIntervalSec: Int,
    val deviceOwnerActive: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val isLocked: Boolean = false,
    val lockMessage: String? = null,
    val lockCallbackNumber: String? = null,
    val lockedAtMs: Long = 0L,
    val accessRole: String = "owner",
    val isOwner: Boolean = true,
) {
    fun toDomain() = ChildDevice(
        id = id,
        name = name,
        model = model,
        androidVersion = androidVersion,
        isOnline = isOnline,
        batteryPercent = batteryPercent,
        isCharging = isCharging,
        signalQuality = signalQuality,
        lastSeenAt = lastSeenAt,
        antiUninstallEnabled = antiUninstallEnabled,
        deviceAdminActive = deviceAdminActive,
        pinConfigured = pinConfigured,
        pinUpdatedAt = pinUpdatedAt,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        speedMps = speedMps,
        addressLabel = addressLabel,
        locationUpdatedAt = locationUpdatedAt,
        locationIntervalSec = locationIntervalSec,
        deviceOwnerActive = deviceOwnerActive,
        usageAccessGranted = usageAccessGranted,
        isLocked = isLocked,
        lockMessage = lockMessage,
        lockCallbackNumber = lockCallbackNumber,
        lockedAtMs = lockedAtMs,
        accessRole = accessRole,
        isOwner = isOwner,
    )

    companion object {
        fun fromDomain(d: ChildDevice) = DeviceEntity(
            id = d.id,
            name = d.name,
            model = d.model,
            androidVersion = d.androidVersion,
            isOnline = d.isOnline,
            batteryPercent = d.batteryPercent,
            isCharging = d.isCharging,
            signalQuality = d.signalQuality,
            lastSeenAt = d.lastSeenAt,
            antiUninstallEnabled = d.antiUninstallEnabled,
            deviceAdminActive = d.deviceAdminActive,
            pinConfigured = d.pinConfigured,
            pinUpdatedAt = d.pinUpdatedAt,
            latitude = d.latitude,
            longitude = d.longitude,
            accuracyMeters = d.accuracyMeters,
            speedMps = d.speedMps,
            addressLabel = d.addressLabel,
            locationUpdatedAt = d.locationUpdatedAt,
            locationIntervalSec = d.locationIntervalSec,
            deviceOwnerActive = d.deviceOwnerActive,
            usageAccessGranted = d.usageAccessGranted,
            isLocked = d.isLocked,
            lockMessage = d.lockMessage,
            lockCallbackNumber = d.lockCallbackNumber,
            lockedAtMs = d.lockedAtMs,
            accessRole = d.accessRole,
            isOwner = d.isOwner,
        )
    }
}

@Entity(tableName = "location_points")
data class LocationPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val deviceId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val addressLabel: String?,
    val recordedAt: Long,
) {
    fun toDomain() = LocationPoint(
        id = id,
        deviceId = deviceId,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        speedMps = speedMps,
        addressLabel = addressLabel,
        recordedAt = recordedAt,
    )
}

@Entity(tableName = "activity_events")
data class ActivityEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val deviceId: String,
    val category: String,
    val title: String,
    val detail: String,
    val createdAt: Long,
) {
    fun toDomain() = ActivityEvent(
        id = id,
        deviceId = deviceId,
        category = category,
        title = title,
        detail = detail,
        createdAt = createdAt,
    )
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM child_devices ORDER BY lastSeenAt DESC")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM child_devices WHERE id = :deviceId LIMIT 1")
    suspend fun getById(deviceId: String): DeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(devices: List<DeviceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: DeviceEntity)

    @Query("DELETE FROM child_devices WHERE id = :deviceId")
    suspend fun deleteById(deviceId: String)

    @Query("DELETE FROM child_devices WHERE id NOT IN (:activeIds)")
    suspend fun deleteNotIn(activeIds: List<String>)

    @Query("DELETE FROM child_devices")
    suspend fun clearAll()
}

@Dao
interface LocationDao {
    @Query("SELECT * FROM location_points WHERE deviceId = :deviceId AND recordedAt >= :sinceMs ORDER BY recordedAt ASC")
    fun observeForDeviceSince(deviceId: String, sinceMs: Long): Flow<List<LocationPointEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: LocationPointEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(points: List<LocationPointEntity>)

    @Query("DELETE FROM location_points WHERE deviceId = :deviceId AND recordedAt >= :sinceMs")
    suspend fun replaceRange(deviceId: String, sinceMs: Long)

    @Query("DELETE FROM location_points WHERE recordedAt < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long)

    @Query("DELETE FROM location_points")
    suspend fun clearAll()
}

@Dao
interface ActivityEventDao {
    @Query("SELECT * FROM activity_events ORDER BY createdAt DESC LIMIT 40")
    fun observeRecent(): Flow<List<ActivityEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: ActivityEventEntity)

    @Query("DELETE FROM activity_events")
    suspend fun clearAll()
}

@Database(
    entities = [DeviceEntity::class, LocationPointEntity::class, ActivityEventEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun deviceDao(): DeviceDao
    abstract fun locationDao(): LocationDao
    abstract fun activityEventDao(): ActivityEventDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "nirapod_parent_cache.db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
