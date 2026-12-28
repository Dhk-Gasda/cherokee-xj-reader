package com.example.agenticcar.service

import com.example.agenticcar.alerts.AlertEngine
import com.example.agenticcar.alerts.AlertKind
import com.example.agenticcar.alerts.AlertLevel
import com.example.agenticcar.alerts.AlertThresholds
import com.example.agenticcar.checkup.Checkup
import com.example.agenticcar.checkup.CheckupReport
import com.example.agenticcar.checkup.Codes
import com.example.agenticcar.data.recording.BlockCodec.Point
import com.example.agenticcar.data.recording.DtcKind
import com.example.agenticcar.data.recording.ObdSessionInfo
import com.example.agenticcar.data.recording.ObdSink
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.obd.PidCatalog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Whole drives on the simulated Cherokee, through the real session, alarm and check-up code, in virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class SimulatedDriveTest {

    private class Drive : ObdSink {
        var info: ObdSessionInfo? = null
        val series = HashMap<Int, ArrayList<Point>>()
        val codes = HashMap<DtcKind, List<String>>()
        var freeze: FreezeFrame? = null
        var freezeReads = 0
        val engine = AlertEngine()

        /** First moment of each alarm and level. */
        val raised = LinkedHashMap<Pair<AlertKind, AlertLevel>, Long>()

        override fun onSessionStarted(info: ObdSessionInfo) {
            this.info = info
            engine.onConnected(0)
        }

        override fun onReadings(timeMs: Long, readings: List<Reading>) {
            for (r in readings) series.getOrPut(r.signalId) { ArrayList() } += Point(timeMs.toInt(), r.value)
            engine.onReadings(timeMs, readings)
            for (a in engine.active) raised.putIfAbsent(a.kind to a.level, timeMs)
        }

        override fun onDtcs(timeMs: Long, kind: DtcKind, codes: List<String>) {
            this.codes[kind] = codes
        }

        override fun onFreezeFrame(frame: FreezeFrame?) {
            freeze = frame
            freezeReads++
        }

        override fun onSignalsLost(signalIds: Set<Int>) = Unit

        fun longestGapMs(signal: Int) = series.getValue(signal).zipWithNext { a, b -> b.tMs - a.tMs }.max()

        fun report(endMs: Int): CheckupReport = Checkup.run(
            series, endMs,
            Codes(codes[DtcKind.STORED], codes[DtcKind.PENDING], series[PidCatalog.ID_MIL]?.last()?.let { it.value >= 0.5 }, freeze),
            AlertThresholds(),
        )
    }

    private fun drive(scenario: SimScenario, minutes: Int): Drive {
        val drive = Drive()
        runTest {
            val link = SimulatedCherokeeLink(scenario, { currentTime }, Random(1))
            link.connect(scenario.address)
            val session = ObdSession(link, drive, "teste", true, { currentTime }, { currentTime })
            withTimeoutOrNull(minutes * 60_000L) { session.run {} }
        }
        return drive
    }

    @Test
    fun slowBus_stillReadsTheAlarmSignalsOften() {
        val d = drive(SimScenario.NORMAL, 10)
        assertEquals("A3", d.info!!.protocol)
        assertEquals(1, d.info!!.batchSize)
        assertNull(d.info!!.vin)
        for (id in listOf(PidCatalog.ID_COOLANT, PidCatalog.ADAPTER_VOLTAGE_ID, PidCatalog.ID_RPM, PidCatalog.ID_SPEED)) {
            assertTrue("signal $id gap ${d.longestGapMs(id)}", d.longestGapMs(id) < 8_000)
        }
    }

    @Test
    fun normalDrive_raisesNothing() {
        val d = drive(SimScenario.NORMAL, 15)
        assertTrue("${d.raised}", d.raised.isEmpty())
        val report = d.report(15 * 60_000)
        assertTrue("${report.findings}", report.findings.isEmpty())
        assertTrue("${report.fine}", report.fine.any { it.startsWith("Autotestes do carro terminados") })
        assertNull(d.freeze)
    }

    @Test
    fun overheating_warnsThenTurnsCritical() {
        val d = drive(SimScenario.OVERHEAT, 6)
        val attention = d.raised.getValue(AlertKind.OVERHEAT to AlertLevel.ATTENTION)
        val critical = d.raised.getValue(AlertKind.OVERHEAT to AlertLevel.CRITICAL)
        assertTrue("attention at $attention", attention in 128_000..145_000)
        assertTrue("critical at $critical", critical in 153_000..170_000)
        assertTrue(d.report(6 * 60_000).findings.first().title.contains("esquentando"))
    }

    @Test
    fun failingAlternator_isNoticed() {
        val d = drive(SimScenario.ALTERNATOR, 6)
        assertTrue("${d.raised}", (AlertKind.CHARGING_LOW to AlertLevel.ATTENTION) in d.raised)
        assertTrue("${d.raised}", (AlertKind.CHARGING_LOW to AlertLevel.CRITICAL) in d.raised)
        assertTrue(d.report(6 * 60_000).findings.any { it.title.contains("Alternador") })
    }

    @Test
    fun faultyCar_isExplained() {
        val d = drive(SimScenario.FAULTS, 15)
        assertEquals(listOf("P0171"), d.codes[DtcKind.STORED])
        assertEquals(listOf("P0505"), d.codes[DtcKind.PENDING])
        assertEquals(emptyList<String>(), d.codes[DtcKind.PERMANENT].orEmpty())
        assertEquals("P0171", d.freeze?.code)
        assertEquals("read once, not every minute", 1, d.freezeReads)

        val report = d.report(15 * 60_000)
        val titles = report.findings.map { it.title }
        assertTrue("$titles", titles.any { it.startsWith("P0171") })
        assertTrue("$titles", titles.any { it.startsWith("P0505") })
        assertTrue("$titles", "Mistura pobre em marcha lenta" in titles)
        assertTrue("$titles", "Marcha lenta alta" in titles)
        val evidence = report.findings.first { it.title.startsWith("P0171") }.evidence
        assertTrue(evidence, "água a 96 °C" in evidence && "1080 rpm" in evidence && "carro parado" in evidence)
        assertTrue("${report.unanswered}", report.unanswered.any { "catalisador" in it && "vapores do tanque" in it })
        assertFalse(report.findings.any { it.checks.isEmpty() })
    }

    @Test
    fun shortTrip_admitsWhatItCannotJudge() {
        val report = drive(SimScenario.NORMAL, 1).report(60_000)
        assertTrue(report.findings.isEmpty())
        assertTrue("${report.unanswered}", report.unanswered.any { it.startsWith("Sonda lambda") })
        assertTrue("${report.unanswered}", report.unanswered.any { it.startsWith("Marcha lenta") || it.startsWith("Mistura") })
    }

    @Test
    fun carThatAnswersNothing_isNotReportedAsHealthy() {
        val report = Checkup.run(emptyMap(), 60_000, Codes(null, null, null), AlertThresholds())
        assertTrue(report.findings.isEmpty())
        assertTrue(report.fine.isEmpty())
        assertTrue(report.unanswered.size >= 7)
    }
}
