package com.example.agenticcar.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {

    @Query("SELECT * FROM maintenance_items ORDER BY id")
    fun items(): Flow<List<MaintenanceItemEntity>>

    @Query("SELECT COUNT(*) FROM maintenance_items")
    suspend fun itemCount(): Int

    @Insert
    suspend fun insertItems(items: List<MaintenanceItemEntity>)

    @Update
    suspend fun updateItem(item: MaintenanceItemEntity)

    @Delete
    suspend fun deleteItem(item: MaintenanceItemEntity)

    @Query("SELECT * FROM services ORDER BY t DESC, id DESC")
    fun services(): Flow<List<ServiceEntity>>

    @Insert
    suspend fun insertService(service: ServiceEntity)

    @Delete
    suspend fun deleteService(service: ServiceEntity)

    @Query("SELECT * FROM fuelings ORDER BY t DESC, id DESC")
    fun fuelings(): Flow<List<FuelingEntity>>

    @Insert
    suspend fun insertFueling(fueling: FuelingEntity)

    @Delete
    suspend fun deleteFueling(fueling: FuelingEntity)

    @Query("SELECT * FROM odometer_readings ORDER BY t DESC, id DESC")
    fun odometer(): Flow<List<OdometerEntity>>

    @Insert
    suspend fun insertOdometer(reading: OdometerEntity)

    @Insert
    suspend fun insertServices(services: List<ServiceEntity>)

    @Insert
    suspend fun insertFuelings(fuelings: List<FuelingEntity>)

    @Insert
    suspend fun insertOdometerReadings(readings: List<OdometerEntity>)

    /** All or nothing: half a diary would look like the whole one. */
    @Transaction
    suspend fun insertDiary(
        items: List<MaintenanceItemEntity>, services: List<ServiceEntity>, fuelings: List<FuelingEntity>, readings: List<OdometerEntity>,
    ) {
        insertItems(items)
        insertServices(services)
        insertFuelings(fuelings)
        insertOdometerReadings(readings)
    }

    /** Trips recorded from the car itself, newest first. */
    @Query("SELECT * FROM trips WHERE simulated = 0 ORDER BY id DESC")
    fun carTrips(): Flow<List<TripEntity>>

    /** Every trip, simulated ones included, newest first. */
    @Query("SELECT * FROM trips ORDER BY id DESC LIMIT :limit")
    fun recentTrips(limit: Int): Flow<List<TripEntity>>
}
