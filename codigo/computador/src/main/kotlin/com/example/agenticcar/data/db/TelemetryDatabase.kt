package com.example.agenticcar.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

/** As mesmas tabelas do app. A partir da primeira entrega, mudar uma tabela exige uma migração também aqui. */
@Database(
    entities = [
        TripEntity::class, SignalBlockEntity::class, EventEntity::class,
        MaintenanceItemEntity::class, ServiceEntity::class, FuelingEntity::class, OdometerEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TelemetryDatabase : RoomDatabase() {
    abstract fun telemetryDao(): TelemetryDao

    abstract fun diaryDao(): DiaryDao

    companion object {
        const val NAME = "viagens.db"

        fun build(context: Context): TelemetryDatabase =
            Room.databaseBuilder<TelemetryDatabase>(context.getDatabasePath(NAME).path)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
