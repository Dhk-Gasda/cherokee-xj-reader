package com.example.agenticcar.checkup

import com.example.agenticcar.alerts.AlertThresholds
import com.example.agenticcar.data.EngineControl
import com.example.agenticcar.data.EngineSetup
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.recording.BlockCodec.Point
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.sci.ModuleReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckupTest {

    private val minutes = 20

    /** 20 minutes: 5 at idle, then the road; [change] overrides a signal by second. */
    private fun trip(change: (id: Int, second: Int) -> Double? = { _, _ -> null }): Map<Int, List<Point>> {
        val usual = mapOf(
            PidCatalog.ID_RPM to { s: Int -> if (s < 300) 750.0 else 1_800.0 },
            PidCatalog.ID_SPEED to { s: Int -> if (s < 300) 0.0 else 80.0 },
            PidCatalog.ID_COOLANT to { _: Int -> 97.0 },
            PidCatalog.ADAPTER_VOLTAGE_ID to { _: Int -> 14.1 },
            0x03 to { _: Int -> 2.0 },
            0x06 to { _: Int -> 0.0 },
            0x07 to { _: Int -> 3.0 },
            PidCatalog.ID_THROTTLE to { _: Int -> 12.0 },
            PidCatalog.ID_INTAKE_MAP to { _: Int -> 38.0 },
        )
        return usual.mapValues { (id, value) -> (0..minutes * 60).map { Point(it * 1_000, change(id, it) ?: value(it)) } }
    }

    private fun check(series: Map<Int, List<Point>>, baseline: Reference? = null, engine: EngineState = EngineState(), original: Reference? = null) =
        Checkup.run(series, minutes * 60_000, Codes(emptyList(), emptyList(), false), AlertThresholds(), baseline, engine, original)

    private fun CheckupReport.titles() = findings.map { it.title }

    @Test
    fun healthyCar_hasNoFindings() = assertEquals(emptyList<String>(), check(trip()).titles())

    @Test
    fun ethanolLikeTrim_isNotCalledAFault() {
        val series = trip { id, _ -> if (id == 0x07) 14.0 else null }
        val report = check(series)
        assertEquals(emptyList<String>(), report.titles())
        assertTrue("${report.unanswered}", report.unanswered.any { "etanol" in it })
        // Once that is this car's normal, there is nothing left to say.
        val normal = Checkup.baseline(1, series, minutes * 60_000)!!
        assertEquals(14.0, normal.idle!!, 0.01)
        assertTrue(check(series, normal).unanswered.none { "etanol" in it })
        assertEquals(listOf("Mistura pobre"), check(trip { id, _ -> if (id == 0x07) 25.0 else null }, normal).titles())
        assertEquals(listOf("Mistura rica"), check(trip { id, _ -> if (id == 0x07) 2.0 else null }, normal).titles())
    }

    @Test
    fun leakAtIdle_andWeakPump_areToldApart() {
        assertEquals(listOf("Mistura pobre em marcha lenta"), check(trip { id, s -> if (id == 0x07 && s < 300) 17.0 else null }).titles())
        assertEquals(listOf("Mistura pobre com o carro andando"), check(trip { id, s -> if (id == 0x07 && s >= 300) 17.0 else null }).titles())
    }

    @Test
    fun trimsInOpenLoop_areIgnored() {
        val report = check(trip { id, _ -> if (id == 0x03) 4.0 else if (id == 0x07) 30.0 else null })
        assertEquals(emptyList<String>(), report.titles())
        assertNull(Checkup.baseline(1, trip { id, _ -> if (id == 0x03) 4.0 else null }, minutes * 60_000))
    }

    @Test
    fun crankSensor_onlyWhenTheCarKeepsMovingAndAnswering() {
        assertEquals(listOf("Rotação caiu a zero com o carro andando"), check(trip { id, s -> if (id == PidCatalog.ID_RPM && s in 600..604) 0.0 else null }).titles())
        // Everything gone at once: the key or the reader, not the sensor.
        val cut = trip { id, s -> if (id == PidCatalog.ID_RPM && s == 600) 0.0 else null }.mapValues { (_, p) -> p.filter { it.tMs <= 600_000 } }
        assertEquals(emptyList<String>(), check(cut).titles())
    }

    @Test
    fun thermostatStuckOpen_andThrottleSensor() {
        assertEquals(listOf("Motor não chega à temperatura normal"), check(trip { id, _ -> if (id == PidCatalog.ID_COOLANT) 84.0 else null }).titles())
        assertEquals(listOf("Sensor de posição da borboleta fora do normal"), check(trip { id, _ -> if (id == PidCatalog.ID_THROTTLE) 28.0 else null }).titles())
    }

    @Test
    fun heat_saysWhenItHappens() {
        val idle = check(trip { id, s -> if (id == PidCatalog.ID_COOLANT && s in 100..299) 112.0 else null }).findings.single()
        assertEquals(Severity.FIX_SOON, idle.severity)
        assertTrue(idle.evidence, "Esquenta mais parado" in idle.evidence)
        val road = check(trip { id, s -> if (id == PidCatalog.ID_COOLANT && s > 400) 117.0 else null }).findings.single()
        assertEquals(Severity.STOP, road.severity)
        assertTrue(road.evidence, "Esquenta mais andando" in road.evidence)
        // Normal while the electric fan cycles.
        assertEquals(emptyList<String>(), check(trip { id, s -> if (id == PidCatalog.ID_COOLANT && s < 300) 108.0 else null }).titles())
    }

    private fun module(stored: List<Int>? = emptyList(), pending: List<Int> = emptyList(), values: Map<Int, Int> = emptyMap(), coolant: Double = 90.0) =
        ModuleReading(stored, pending, emptyList(), mapOf(0x05 to 218, 0x0A to 226) + values, coolant, 14.1)

    private fun withModule(m: ModuleReading, codes: Codes = Codes(emptyList(), emptyList(), false)) =
        Checkup.run(trip(), minutes * 60_000, codes.copy(module = m), AlertThresholds())

    @Test
    fun engineModule_addsWhatTheStandardCodesDoNotTell() {
        val gearbox = withModule(module(stored = listOf(0xC7))).findings.single()
        assertEquals(Severity.WATCH, gearbox.severity)
        assertTrue(gearbox.title, "AW4" in gearbox.title)
        assertTrue(gearbox.checks.isNotEmpty())
        val told = withModule(module(stored = listOf(0x77)), Codes(listOf("P0171"), emptyList(), true))
        assertEquals("the same fault once", 1, told.findings.size)
        assertEquals(1, withModule(module(pending = listOf(0x1A))).findings.size)
        assertTrue(withModule(module(stored = listOf(0x03))).findings.single().title.contains("03"))
    }

    @Test
    fun engineModule_figuresNeedConfirmation() {
        val charging = module(values = mapOf(0x11 to 25, 0x24 to 246, 0x08 to 31))
        val report = withModule(charging)
        assertEquals(listOf("Alternador não chega à tensão pedida"), report.titles())
        assertTrue("${report.module}", report.module.any { it.startsWith("Água: 90") })
        val doubtful = withModule(charging.copy(coolantC = 40.0))
        assertEquals(emptyList<String>(), doubtful.titles())
        assertTrue(doubtful.module.isEmpty())
        assertTrue(doubtful.unanswered.any { "não puderam ser confirmadas" in it })
        assertEquals(listOf("Tensão mínima do sensor da borboleta fora do normal"), withModule(module(values = mapOf(0x08 to 90))).titles())
    }

    private val turbo = EngineState(EngineSetup.TURBO)

    /** Pedal down from 600 to 619 s, with the given pressure and oxygen sensor. */
    private fun pull(mapKpa: Double, o2: Double) = trip { id, s ->
        when {
            id == PidCatalog.ID_INTAKE_MAP && s in 600..619 -> mapKpa
            id == 0x03 && s in 600..619 -> 4.0
            else -> null
        }
    } + (0x14 to (0..minutes * 60).map { Point(it * 1_000, if (it in 600..619) o2 else if (it % 2 == 0) 0.1 else 0.8) }) +
        (PidCatalog.ID_INTAKE_AIR_TEMP to (0..minutes * 60).map { Point(it * 1_000, 50.0) })

    @Test
    fun turbo_saysWhatTheFactorySensorsCannotSee() {
        val report = check(pull(103.0, 0.86), engine = turbo)
        assertEquals(emptyList<String>(), report.titles())
        for (word in listOf("Pressão do turbo", "banda larga", "Batida de pino", "Consumo estimado")) {
            assertTrue("$word: ${report.unanswered}", report.unanswered.any { word in it })
        }
        assertTrue("${report.fine}", report.fine.none { "Pico lido" in it })
        assertTrue(check(pull(103.0, 0.86)).unanswered.none { "turbo" in it })
    }

    @Test
    fun leanUnderLoad_isUrgentWithTurbo() {
        assertEquals(Severity.STOP, check(pull(103.0, 0.1), engine = turbo).findings.single().severity)
        assertEquals(Severity.FIX_SOON, check(pull(97.0, 0.1)).findings.single().severity)
    }

    @Test
    fun boost_isJudgedOnlyWithASensorThatReadsIt() {
        val reads = turbo.copy(boostSensor = true)
        assertTrue(check(pull(140.0, 0.86), engine = reads).fine.any { "Pico lido de" in it && "(6 psi)" in it })
        assertEquals(listOf("Pressão de turbo alta para o motor original"), check(pull(175.0, 0.86), engine = reads).titles())
        assertTrue(check(pull(103.0, 0.86), engine = reads).unanswered.any { "sem pressão positiva" in it })
    }

    @Test
    fun hotIntakeAir_andHalvedPressureSensor() {
        val hot = trip() + (PidCatalog.ID_INTAKE_AIR_TEMP to (0..minutes * 60).map { Point(it * 1_000, 72.0) })
        assertEquals(listOf("Ar de admissão quente demais"), check(hot, engine = turbo).titles())
        assertEquals(emptyList<String>(), check(hot).titles())
        val halved = trip { id, _ -> if (id == PidCatalog.ID_INTAKE_MAP) 18.0 else null }
        assertEquals(listOf("Pressão do coletor baixa demais em marcha lenta"), check(halved, engine = turbo).titles())
    }

    @Test
    fun programmableInjection_stopsTheMixtureChecks() {
        val lean = trip { id, _ -> if (id == 0x07) 25.0 else null }
        assertEquals(listOf("Mistura pobre"), check(lean).titles())
        for (control in listOf(EngineControl.ASSISTED, EngineControl.REPLACED)) {
            val report = check(lean, engine = turbo.copy(control = control))
            assertEquals(emptyList<String>(), report.titles())
            assertTrue(report.unanswered.any { "injeção programável" in it })
            assertTrue(report.fine.none { "Ajuste" in it || "Sonda" in it })
        }
    }

    @Test
    fun changedEngine_isComparedWithTheOriginal() {
        val before = Checkup.baseline(1, trip(), minutes * 60_000)!!
        val warmer = check(trip { id, _ -> if (id == PidCatalog.ID_COOLANT) 105.0 else null }, engine = turbo, original = before)
        assertEquals(listOf("Água mais quente que no motor original"), warmer.titles())
        assertEquals(before.regimes, warmer.original)
        assertEquals(emptyList<String>(), check(trip(), engine = turbo, original = before).titles())
        assertTrue(check(trip()).original.isEmpty())
    }

    @Test
    fun `the oil pressure heard by the board reaches the check-up`() {
        assertTrue(CcdDecoder.ID_OIL_PRESSURE in Checkup.SIGNALS)
        val oil = trip() + (CcdDecoder.ID_OIL_PRESSURE to listOf(Point(0, 40.0), Point(60_000, 55.0)))
        assertTrue(check(oil).unanswered.any { "de 40 a 55 psi" in it })
        val alone = Checkup.run(oil, minutes * 60_000, Codes(null, null, null, asked = false), AlertThresholds())
        assertTrue(alone.unanswered.any { "só ouve a rede" in it } && alone.unanswered.none { "não respondeu" in it })
    }
}
