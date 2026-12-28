package com.example.agenticcar.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.alerts.AlertThresholds
import com.example.agenticcar.checkup.Reference
import com.example.agenticcar.checkup.ReferenceStore
import com.example.agenticcar.checkup.Regime
import com.example.agenticcar.checkup.RegimeStats
import com.example.agenticcar.data.db.TelemetryDatabase
import com.example.agenticcar.testTrip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What version 1.0.0 left on the phone must survive the update. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class UpgradeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test
    fun database_keepsTrips() = runBlocking {
        TelemetryDatabase.build(context).apply { telemetryDao().upsertTrips(listOf(testTrip(1_000, km = 12.5))) }.close()
        // Back to the first schema: the same tables without the new columns.
        SQLiteDatabase.openDatabase(context.getDatabasePath(TelemetryDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("ALTER TABLE trips DROP COLUMN engine_state")
            it.execSQL("ALTER TABLE trips DROP COLUMN module")
            it.version = 1
        }
        val db = TelemetryDatabase.build(context)
        val trip = db.telemetryDao().recentTrips(5).single()
        assertEquals(12.5, trip.distanceKm, 0.0)
        assertNull(trip.engineState)
        assertNull(trip.module)
        assertEquals(EngineState(), EngineState.decode(trip.engineState))
        db.close()
    }

    @Test
    fun settings_keepTheMarkedTripTheEngineSizeAndTheLevels() {
        prefs("checkup").edit().putLong("normal_trip", 7).putString("normal_trim_idle", "12.0").commit()
        prefs("vehicle").edit().putFloat("engine_displacement_l", 4.6f).commit()
        prefs("alerts").edit().putString("coolant_attention_c", "105.0").commit()
        val vehicle = VehicleSettings(context)
        assertEquals(VehicleProfile(displacementL = 4.6), vehicle.profile.value)
        val turbo = EngineState(EngineSetup.TURBO, EngineControl.ASSISTED, true)
        val store = ReferenceStore(context)
        assertEquals(Reference(7, 12.0, null), store.get(EngineState()))
        assertNull(store.get(turbo))

        val alerts = AlertSettings(context, vehicle)
        vehicle.save(vehicle.profile.value.copy(engine = turbo))
        alerts.profileChanged()
        assertEquals("typed levels stay", 105.0, alerts.thresholds.value.coolantAttentionC, 0.0)
        alerts.reset()
        assertEquals(AlertThresholds.defaultFor(EngineSetup.TURBO), alerts.thresholds.value)

        val mark = Reference(9, null, 3.5, listOf(RegimeStats(Regime.IDLE, 90, 750.0, 97.0, 14.1, null, 38.0, 41.0)))
        store.save(turbo, mark)
        assertEquals(mark, ReferenceStore(context).get(turbo))
        assertEquals("the original keeps its own", 7L, store.get(EngineState())!!.tripId)
        assertEquals(turbo, EngineState.decode(turbo.encode()))
    }
}
