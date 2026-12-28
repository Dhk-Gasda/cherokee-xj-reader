package com.example.agenticcar.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Something that is replaced or checked regularly. Without an interval it is only a place to log work. */
@Entity(tableName = "maintenance_items")
data class MaintenanceItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "interval_km") val intervalKm: Int? = null,
    @ColumnInfo(name = "interval_months") val intervalMonths: Int? = null,
)

/** Work done on the car. [itemId] is null for repairs that are not on the regular list. */
@Entity(tableName = "services", indices = [Index("item_id"), Index("t")])
data class ServiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "item_id") val itemId: Long?,
    /** Epoch milliseconds. */
    val t: Long,
    val km: Double,
    val title: String,
    val part: String? = null,
    val cost: Double? = null,
    val note: String? = null,
)

@Entity(tableName = "fuelings", indices = [Index("t")])
data class FuelingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Epoch milliseconds. */
    val t: Long,
    val km: Double,
    val litres: Double,
    @ColumnInfo(name = "price_per_l") val pricePerL: Double,
    @ColumnInfo(name = "full_tank") val fullTank: Boolean,
)

/** A reading of the dashboard odometer, typed in alone. Services and fuelings carry their own. */
@Entity(tableName = "odometer_readings")
data class OdometerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Epoch milliseconds. */
    val t: Long,
    val km: Double,
)
