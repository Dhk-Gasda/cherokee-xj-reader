package com.example.agenticcar.checkup

import com.example.agenticcar.alerts.AlertThresholds
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.recording.BlockCodec.Point
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparisonTest {

    @After
    fun back() {
        Texts.language = Language.PORTUGUESE
    }

    private val seconds = 1_200

    /** Pedal to the floor for 20 s of each minute on the road, climbing from 2,000 to 4,000 rpm. */
    private fun pulling(s: Int) = s >= 400 && s % 60 in 20..39

    /** Key on, 5 minutes at idle, then the road with pulls. */
    private fun trip(codes: List<String> = emptyList(), engine: EngineState = EngineState(), change: (id: Int, s: Int) -> Double? = { _, _ -> null }): ComparedTrip {
        val usual = mapOf(
            PidCatalog.ID_RPM to { s: Int -> if (s < 5) 0.0 else if (s < 300) 750.0 else if (pulling(s)) 2_000.0 + 100 * (s % 60 - 20) else 1_800.0 },
            PidCatalog.ID_SPEED to { s: Int -> if (s < 300) 0.0 else 80.0 },
            PidCatalog.ID_COOLANT to { _: Int -> 97.0 },
            PidCatalog.ADAPTER_VOLTAGE_ID to { _: Int -> 14.1 },
            0x03 to { s: Int -> if (pulling(s)) 4.0 else 2.0 },
            0x06 to { _: Int -> 0.0 },
            0x07 to { _: Int -> 2.0 },
            0x14 to { s: Int -> if (pulling(s)) 0.85 else 0.45 + 0.35 * (s % 3 - 1) },
            PidCatalog.ID_THROTTLE to { s: Int -> if (pulling(s)) 84.0 else 14.0 },
            PidCatalog.ID_INTAKE_MAP to { s: Int -> if (s < 5) 100.0 else if (pulling(s)) 96.0 else 38.0 },
            PidCatalog.ID_TIMING_ADVANCE to { s: Int -> if (pulling(s)) 24.0 else 18.0 },
        )
        val series = usual.mapValues { (id, value) -> (0..seconds).mapNotNull { s -> (change(id, s) ?: value(s)).takeUnless { it.isNaN() }?.let { Point(s * 1_000, it) } } }.filterValues { it.isNotEmpty() }
        val report = Checkup.run(series, seconds * 1_000, Codes(codes, emptyList(), codes.isNotEmpty()), AlertThresholds(), null, engine, null)
        return ComparedTrip(series, seconds * 1_000, report, engine)
    }

    private val lean = { id: Int, s: Int -> if (id == 0x14 && pulling(s)) 0.12 else null }

    private fun ComparisonReport.change(title: String) = changes.single { it.title == title }.trend

    @Test
    fun repairedPump_isBetterAndDone() {
        val r = Comparison.run(trip(change = lean), trip())
        assertEquals("$r", Verdict.BETTER, r.verdict)
        assertEquals(listOf("Sonda marcando mistura pobre com o pé embaixo"), r.gone.map { it.title })
        assertEquals(Trend.BETTER, r.change("Mistura com o pé embaixo, pela sonda"))
        assertNull(r.suspect)
        assertNull(r.test)
        assertTrue("${r.bands}", r.bands.count { it.shared } >= 4 && r.bands.all { it.toRpm - it.fromRpm == 250 })
        assertEquals(0.12, r.bands[2].before!!.oxygenV!!, 0.001)
        assertEquals(24.0, r.bands[2].after!!.timingDeg!!, 0.001)
    }

    @Test
    fun otherWayAround_isWorse_withASuspectAndATest() {
        val r = Comparison.run(trip(), trip(change = lean))
        assertEquals("$r", Verdict.WORSE, r.verdict)
        assertEquals("Sonda marcando mistura pobre com o pé embaixo", r.suspect!!.title)
        assertTrue(r.test!!, "flauta" in r.test)
        assertTrue("${r.remaining}", r.remaining.any { it.startsWith("Apareceu agora") })
    }

    /** As in the video that gave the idea: the pump was fixed, and the engine is still short of air. */
    @Test
    fun secondFault_isNotHiddenByTheRepair() {
        fun choked(id: Int, s: Int) = if (id == PidCatalog.ID_INTAKE_MAP && pulling(s)) 80.0 else null
        val r = Comparison.run(trip { id, s -> lean(id, s) ?: choked(id, s) }, trip(change = ::choked))
        assertEquals("$r", Verdict.BETTER_NOT_DONE, r.verdict)
        assertEquals("Pouco ar no motor com o pé embaixo", r.suspect!!.title)
        assertTrue(r.test!!, "borboleta abre toda" in r.test)
        assertEquals(listOf("Pouco ar no motor com o pé embaixo"), r.still.map { it.title })
        assertEquals(Trend.SAME, r.change("Pressão do ar no motor com o pé embaixo"))
    }

    @Test
    fun sameCar_changesNothing() {
        val r = Comparison.run(trip(), trip())
        assertEquals("$r", Verdict.SAME, r.verdict)
        assertTrue("${r.changes}", r.changes.isNotEmpty() && r.changes.all { it.trend == Trend.SAME })
    }

    @Test
    fun withoutPedalDown_theFaultIsNotCalledGone() {
        val calm = trip { id, s -> if (!pulling(s)) null else when (id) { PidCatalog.ID_RPM -> 1_800.0; PidCatalog.ID_THROTTLE -> 14.0; PidCatalog.ID_INTAKE_MAP -> 38.0; 0x03 -> 2.0; 0x14 -> 0.45; else -> null } }
        val r = Comparison.run(trip(change = lean), calm)
        assertEquals("$r", emptyList<Finding>(), r.gone)
        assertEquals(listOf("Sonda marcando mistura pobre com o pé embaixo"), r.unsure.map { it.title })
        assertEquals(0, r.secondsAfter)
        assertTrue("${r.remaining}", r.remaining.any { "A viagem de depois não tem" in it })
    }

    /** What the board records alone has no throttle, oxygen sensor or trims. */
    @Test
    fun boardAlone_isComparedByPressure() {
        val only = setOf(PidCatalog.ID_RPM, PidCatalog.ID_SPEED, PidCatalog.ID_COOLANT, PidCatalog.ADAPTER_VOLTAGE_ID, PidCatalog.ID_INTAKE_MAP)
        fun board(kpa: Double) = trip { id, s -> if (id !in only) Double.NaN else if (id == PidCatalog.ID_INTAKE_MAP && pulling(s)) kpa else null }
        val r = Comparison.run(board(90.0), board(97.0))
        assertEquals("$r", Trend.BETTER, r.change("Pressão do ar no motor com o pé embaixo"))
        assertTrue(r.bands.any { it.shared } && r.bands.all { it.before?.oxygenV == null })
    }

    @Test
    fun clearedCode_isMarkedAsPossiblyOnlyCleared() {
        val r = Comparison.run(trip(listOf("P0171")), trip())
        assertTrue("${r.gone}", r.gone.single().title.startsWith("P0171"))
        assertTrue("${r.notes}", r.notes.any { "só apagado" in it })
    }

    @Test
    fun emptyTrips_sayNothing() {
        val empty = ComparedTrip(emptyMap(), 0, Checkup.run(emptyMap(), 0, Codes(emptyList(), emptyList(), null), AlertThresholds(), null, EngineState(), null))
        val r = Comparison.run(empty, empty)
        assertEquals("$r", Verdict.UNKNOWN, r.verdict)
        assertNull(r.suspect)
    }

    /** A renamed finding would silently lose its test; an English user gets the same one. */
    @Test
    fun everyTestBelongsToAFindingThatExists() {
        val code = java.io.File("src/main/java/com/example/agenticcar/checkup").listFiles()!!.filter { it.name != "SimpleTest.kt" }.joinToString("") { it.readText() }
        assertEquals(emptyList<String>(), SimpleTest.titles.filter { "tr(\"$it\"" !in code })
        Texts.language = Language.ENGLISH
        val r = Comparison.run(trip(), trip(change = lean))
        assertTrue(r.test!!, "fuel rail" in r.test)
        assertTrue(r.verdict.label, r.verdict.label == "Worse")
    }
}
