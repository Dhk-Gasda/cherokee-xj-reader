package com.example.agenticcar.data.recording

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.data.db.TelemetryDatabase
import com.example.agenticcar.data.db.TripEntity
import com.example.agenticcar.protocol.board.TripPage
import com.example.agenticcar.protocol.board.StoredTrips
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.TripSource
import com.example.agenticcar.service.board.BoardLink
import com.example.agenticcar.service.board.SimulatedBoardTransport
import com.example.agenticcar.service.board.SimulatedTrips
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class BoardTripImporterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = TelemetryDatabase.build(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val vehicle = VehicleSettings(context)
    private fun importer() = BoardTripImporter(TelemetryWriter(db, scope), db, vehicle, AlertSettings(context, vehicle), context)

    private val now = 1_800_000_000_000L

    @After
    fun close() {
        scope.cancel()
        db.close()
    }

    /** The board as the importer sees it, answering with the bytes of the protocol. */
    private class Source(val board: SimulatedTrips, override val recorderSerial: String? = "XJ-1") : TripSource {
        var pagesLeft = Int.MAX_VALUE
        override suspend fun storedTrips(from: Long) =
            StoredTrips.parse(board.answer(0x50, IntArray(4) { (from shr 8 * it and 0xFF).toInt() }).toIntArray())
        override suspend fun tripPage(number: Long): TripPage? {
            if (pagesLeft-- <= 0) throw IOException("caiu")
            return TripPage.parse(board.answer(0x51, IntArray(4) { (number shr 8 * it and 0xFF).toInt() }).drop(1).toIntArray())
        }
    }

    private fun message(vararg b: Int) = b + (b.sum() and 0xFF)

    /** 60 km/h at 1600 rpm for [seconds]. */
    private fun SimulatedTrips.drive(from: Long, seconds: Int) = record(
        (0 until seconds).flatMap { s ->
            val t = from + s * 10L
            listOf(t to message(0xE4, 50, 100), t to message(0x24, 37, 60)) + if (s % 5 == 0) listOf(t to message(0x8C, 218, 160)) else emptyList()
        },
    )

    private suspend fun trips(count: Int): List<TripEntity> = withTimeout(20_000) {
        while (db.telemetryDao().tripCount() < count) delay(50)
        db.telemetryDao().recentTrips(50).sortedBy { it.id }
    }

    @Test
    fun readsWhatTheBoardProgramReallyWrites() {
        val lines = javaClass.getResource("/board/viagem-da-placa.txt")!!.readText().trim().lines().groupBy({ it[0] }, { it.drop(2) })
        val pages = lines.getValue('P').map { hex -> TripPage.parse(hex.chunked(2).map { it.toInt(16) }.toIntArray())!! }
        val heard = pages.flatMap { it.messages }
        val expected = lines.getValue('M').map { it.split(' ') }
        assertEquals(expected.size, heard.size)
        for ((e, h) in expected.zip(heard)) {
            assertEquals(e[0].toLong(), h.time)
            val body = e[1].chunked(2).map { it.toInt(16) }.toIntArray()
            assertArrayEquals(message(*body), h.message)
        }
        assertEquals(14.0, pages.first().batteryV, 0.0)
        val spoiled = lines.getValue('P').first().chunked(2).map { it.toInt(16) }.toIntArray().also { it[30] = it[30] xor 1 }
        assertNull(TripPage.parse(spoiled))
    }

    @Test
    fun tripsArriveOnceWithTheirDateAndFigures() = runBlocking {
        val board = SimulatedTrips(epoch = 5).apply { drive(1_000, 600); drive(20_000, 120); now = 30_000 }
        assertEquals(2, importer().bring(Source(board), simulated = false) { now })
        val (first, second) = trips(2)
        assertEquals(now - 2_900_000, first.id)
        assertEquals(now - 1_000_000, second.id)
        assertEquals(10.0, first.distanceKm, 0.1)
        assertEquals(599.0, (first.endedAt!! - first.id) / 1000.0, 1.0)
        assertEquals(1600.0, first.maxRpm!!, 0.0)
        assertEquals(90.0, first.maxCoolantC!!, 0.0)
        assertNull("never read is not the same as no codes", first.dtcStored)
        assertTrue(BoardTripImporter.fromBoard(first) && !BoardTripImporter.dateUnknown(first))
        assertEquals(14.1, db.telemetryDao().tripStats(first.id).single { it.signalId == PidCatalog.ADAPTER_VOLTAGE_ID }.meanValue, 0.05)
        assertEquals("nothing twice", 0, importer().bring(Source(board), simulated = false) { now + 60_000 })
    }

    @Test
    fun aTransferCutShortStartsThatTripAgain() = runBlocking {
        val board = SimulatedTrips().apply { drive(100, 300); drive(9_000, 300); now = 20_000 }
        assertEquals(0, importer().bring(Source(board).apply { pagesLeft = 5 }, simulated = false) { now })
        assertEquals(2, importer().bring(Source(board), simulated = false) { now })
        assertEquals(listOf(5.0, 5.0), trips(2).map { Math.round(it.distanceKm * 10) / 10.0 })
    }

    @Test
    fun aDamagedPageLosesOnlyItself() = runBlocking {
        val board = SimulatedTrips().apply { drive(100, 600); now = 20_000 }
        board.pages[3][40] = board.pages[3][40] xor 0xFF
        assertEquals(1, importer().bring(Source(board), simulated = false) { now })
        val trip = trips(1).single()
        assertTrue("${trip.distanceKm}", abs(trip.distanceKm - 10) < 0.6)
    }

    @Test
    fun boardThatLostPower_keepsTheOrderAndSaysTheDateIsUncertain() = runBlocking {
        val board = SimulatedTrips(epoch = 1).apply { drive(100, 60); now = 5_000 }
        importer().bring(Source(board), simulated = false) { now }
        // Recorded in the run that the phone met: dated even though the board lost power afterwards.
        board.drive(8_000, 60)
        board.epoch = 2; board.drive(50, 60); board.drive(2_000, 60)
        board.epoch = 3; board.now = 400; board.drive(100, 60); board.now = 1_000
        val later = now + 86_400_000
        assertEquals(4, importer().bring(Source(board), simulated = false) { later })
        val all = trips(5)
        assertEquals(now + 300_000, all[1].id)
        assertEquals(listOf(false, false, true, true, false), all.map(BoardTripImporter::dateUnknown))
        assertEquals(later - 90_000, all[4].id)
        for ((a, b) in all.zipWithNext()) assertTrue(a.endedAt!! < b.id)
    }

    @Test
    fun erasedBoard_isReadFromTheStartAgain() = runBlocking {
        val board = SimulatedTrips(epoch = 1).apply { repeat(3) { drive(100L + it * 2_000, 60) }; now = 9_000 }
        importer().bring(Source(board), simulated = false) { now }
        board.forget()
        board.epoch = 9
        board.drive(100, 60)
        assertEquals(1, importer().bring(Source(board), simulated = false) { now + 5_000_000 })
        trips(4)
        assertEquals(0, importer().bring(Source(board, recorderSerial = null), simulated = false) { now })
    }

    @Test
    fun throughTheRealBytesOfTheLink_whileTheCarIsBeingRead() = runBlocking {
        val board = SimulatedTrips().apply { drive(100, 120); now = 5_000 }
        val link = BoardLink(SimulatedBoardTransport(SimScenario.BOARD, trips = board))
        link.connect("x")
        assertEquals(1, importer().bring(link, simulated = true))
        val trip = trips(1).single()
        assertEquals(2.0, trip.distanceKm, 0.05)
        assertTrue(trip.simulated)
        link.close()
        val old = BoardLink(SimulatedBoardTransport(SimScenario.BOARD))
        old.connect("x")
        assertFalse(old.recorderSerial != null)
        old.close()
    }
}
