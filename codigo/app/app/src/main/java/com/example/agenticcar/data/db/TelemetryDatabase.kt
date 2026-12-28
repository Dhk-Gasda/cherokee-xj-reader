package com.example.agenticcar.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Trips and the maintenance diary. This app has its own application id, so its schema starts at
 * version 1. The diary is typed in by hand: from here on, every schema change needs a migration.
 */
@Database(
    entities = [
        TripEntity::class, SignalBlockEntity::class, EventEntity::class,
        MaintenanceItemEntity::class, ServiceEntity::class, FuelingEntity::class, OdometerEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class TelemetryDatabase : RoomDatabase() {
    abstract fun telemetryDao(): TelemetryDao

    abstract fun diaryDao(): DiaryDao

    companion object {
        const val NAME = "telemetry.db"

        fun build(context: Context): TelemetryDatabase =
            Room.databaseBuilder(context, TelemetryDatabase::class.java, NAME)
                // WAL lets the batch writer and MCP/UI readers run concurrently
                // without readers blocking on the writer's lock.
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
