package com.example.agenticcar.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 1.1.0: each trip remembers what the engine was like. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE trips ADD COLUMN engine_state TEXT")
}

/** 1.5.0: what the engine module said on Chrysler's own line. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE trips ADD COLUMN module TEXT")
}
