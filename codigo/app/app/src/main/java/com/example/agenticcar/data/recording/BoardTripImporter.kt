package com.example.agenticcar.data.recording

import android.content.Context
import android.util.Log
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.checkup.Codes
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.data.db.TelemetryDatabase
import com.example.agenticcar.data.db.TripEntity
import com.example.agenticcar.protocol.board.StoredTrip
import com.example.agenticcar.protocol.board.StoredTrips
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.service.TripSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Brings to the phone the trips that the board recorded with no phone around. They become ordinary trips, only
 * without what the network does not carry: fault codes, fuel trims and GPS.
 *
 * The board keeps its copies until newer trips need the room, so a transfer cut short simply starts that trip again.
 */
@Singleton
class BoardTripImporter @Inject constructor(
    private val writer: TelemetryWriter,
    private val db: TelemetryDatabase,
    private val vehicle: VehicleSettings,
    private val alertSettings: AlertSettings,
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("board_trips", Context.MODE_PRIVATE)
    private val one = Mutex()

    /** Returns how many trips came. A link that drops is not an error: the rest comes with the next one. */
    suspend fun bring(source: TripSource, simulated: Boolean, clock: () -> Long = System::currentTimeMillis): Int = one.withLock {
        val serial = source.recorderSerial ?: return 0
        val board = if (simulated) "sim_$serial" else serial
        var brought = 0
        try {
            var list = source.storedTrips(last(board) + 1) ?: return 0
            if (list.lastNumber < last(board)) {
                // The board's memory was erased and its numbers started again.
                prefs.edit().putLong(LAST + board, 0).apply()
                list = source.storedTrips(1) ?: return 0
            }
            anchor(board, list, clock())
            while (list.trips.isNotEmpty()) {
                for ((i, trip) in list.trips.withIndex()) {
                    val now = clock()
                    if (bringOne(source, board, trip, simulated, dateOf(board, trip) ?: guess(board, list.trips.drop(i), now), now)) brought++
                    prefs.edit().putLong(LAST + board, trip.number).apply()
                }
                list = source.storedTrips(last(board) + 1) ?: break
            }
        } catch (e: IOException) {
            Log.i(TAG, "board trips interrupted after $brought: ${e.message}")
        }
        brought
    }

    private fun last(board: String) = prefs.getLong(LAST + board, 0)

    /**
     * The hour, on the phone's clock, at which this run of the board's clock began. Kept, so that trips of an older run
     * still get their date if the board loses power before they are brought. The board's clock drifts asleep, so the
     * latest meeting counts.
     */
    private fun anchor(board: String, list: StoredTrips, now: Long) {
        prefs.edit().putLong(runKey(board, list.epoch), now - list.now * TENTH_MS).apply()
    }

    private fun runKey(board: String, epoch: Long) = "run_${board}_$epoch"

    private fun dateOf(board: String, trip: StoredTrip): Long? {
        val run = runKey(board, trip.epoch)
        return if (prefs.contains(run)) prefs.getLong(run, 0) + trip.start * TENTH_MS else null
    }

    private fun lasted(trip: StoredTrip) = (trip.end - trip.start).coerceAtLeast(0) * TENTH_MS

    /** Only the order is known for sure: the undated trips go one after the other, up to the next dated one or to now. */
    private fun guess(board: String, trips: List<StoredTrip>, now: Long): Long {
        val undated = trips.takeWhile { dateOf(board, it) == null }
        val until = trips.getOrNull(undated.size)?.let { dateOf(board, it) } ?: now
        return maxOf(prefs.getLong(ENDED + board, 0) + 1_000, until - undated.sumOf { lasted(it) + UNDATED_MS })
    }

    private suspend fun bringOne(source: TripSource, board: String, trip: StoredTrip, simulated: Boolean, began: Long, now: Long): Boolean {
        val dated = dateOf(board, trip) != null
        var id = began.coerceAtMost(now - lasted(trip))
        while (db.telemetryDao().trip(id) != null) id++

        val ops = ArrayList<TelemetryWriter.Op>()
        val info = ObdSessionInfo(if (dated) FROM_BOARD else FROM_BOARD + UNDATED, null, null, null, emptyList(), 1, simulated)
        val record = TripAccumulator(id, info, vehicle.profile.value, alertSettings.thresholds.value) { ops += it }
        val spikes = SpikeFilter(SpikeFilter.BUS_RULES)
        var at = id
        var voltsHeardAt = Long.MIN_VALUE / 2
        fun add(time: Long, reading: Reading) {
            at = maxOf(at, id + (time - trip.start) * TENTH_MS)
            if (spikes.accept(reading.signalId, reading.value)) record.add(at, reading)
        }
        for (number in trip.firstPage until trip.firstPage + trip.pages) {
            val page = source.tripPage(number) ?: continue
            if (page.trip != trip.number || page.epoch != trip.epoch) continue
            // The board measures the battery itself, but two sources taking turns would look like a jumping voltage.
            if (page.time - voltsHeardAt > VOLTS_FRESH) add(page.time, Reading(PidCatalog.ADAPTER_VOLTAGE_ID, page.batteryV))
            for (heard in page.messages) for (reading in CcdDecoder.decode(heard.message)) {
                if (reading.signalId == PidCatalog.ADAPTER_VOLTAGE_ID) voltsHeardAt = heard.time
                add(heard.time, reading)
            }
        }
        if (record.rawSamples == 0L) return false
        record.closeAll()
        ops += TelemetryWriter.Op.Trip(record.toEntity(at, ended = true, Codes(null, null, null)))
        ops.forEach(writer::submit)
        prefs.edit().putLong(ENDED + board, at).apply()
        return true
    }

    companion object {
        private const val TAG = "BoardTrips"
        private const val LAST = "last_"
        private const val ENDED = "ended_"
        private const val TENTH_MS = 100L
        private const val UNDATED_MS = 60_000L
        private const val VOLTS_FRESH = 300L
        private const val FROM_BOARD = "Gravada pela placa"
        private const val UNDATED = ", data incerta"

        fun fromBoard(trip: TripEntity) = trip.adapter?.startsWith(FROM_BOARD) == true
        fun dateUnknown(trip: TripEntity) = fromBoard(trip) && trip.adapter?.endsWith(UNDATED) == true
    }
}
