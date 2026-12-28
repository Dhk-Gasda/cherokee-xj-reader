package com.example.agenticcar.text

import com.example.agenticcar.checkup.Regime
import com.example.agenticcar.data.recording.FuelModel
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.ui.board.SignalStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Locale

class UnitsTest {
    private val before = Locale.getDefault()

    @Before
    fun american() {
        Locale.setDefault(Locale.US)
        Texts.language = Language.ENGLISH
        Units.system = UnitSystem.IMPERIAL
        Units.country = "US"
    }

    @After
    fun back() {
        Locale.setDefault(before)
        Texts.language = Language.PORTUGUESE
        Units.system = UnitSystem.METRIC
        Units.country = "BR"
    }

    @Test
    fun knownFiguresConvert() {
        assertEquals("212 °F", Units.text(100.0, "°C"))
        assertEquals("-40 °F", Units.text(-40.0, "°C"))
        assertEquals("62 mph", Units.text(100.0, "km/h"))
        assertEquals("130,488 mi", Units.text(210_000.0, "km"))
        assertEquals("14.7 psi", Units.text(101.325, "kPa"))
        assertEquals("20.0 gal", Units.text(75.708, "L", 1))
        // 8 km/L is 18.8 miles per American gallon.
        assertEquals("18.8 mpg", Units.text(8.0, "km/L", 1))
        assertEquals("328 ft", Units.text(100.0, "m"))
        assertEquals("3.785", Units.number(1.0, "/L", 3))
        assertEquals("13.8 V", Units.text(13.8, "V", 1))
        assertEquals("0 °F", Units.text(-17.8, "°C"))
    }

    @Test
    fun whatIsTypedComesBackTheSame() {
        for (unit in listOf("km", "km/h", "°C", "kPa", "L", "L/h", "km/L", "/L", "m", "V", "rpm")) {
            for (v in listOf(-12.5, 0.0, 3.7, 108.0, 210_500.0)) assertEquals(unit, v, Units.metric(Units.shown(v, unit), unit), 1e-6)
        }
    }

    @Test
    fun metricChangesNothing() {
        Units.system = UnitSystem.METRIC
        assertEquals("100 °C", Units.text(100.0, "°C"))
        assertEquals("km/h", SignalStyle.unit(PidCatalog.ID_SPEED))
        assertEquals("35", SignalStyle.format(PidCatalog.ID_INTAKE_MAP, 35.0))
    }

    /** A unit without an entry would stay metric next to converted ones. */
    @Test
    fun everySignalUnitIsKnown() {
        val metric = setOf("km", "km/h", "°C", "kPa", "L", "L/h", "m")
        val same = setOf(
            "", "%", "V", "mA", "A", "rpm", "°", "g/s", "s", "min", "psi", "ratio", "λ", "Pa", "bool", "code", "count", "bitmask", "raw", "Nm", "g",
        )
        val unknown = PidCatalog.knownSignals.map { it.unit }.toSet() - metric - same
        assertEquals(emptySet<String>(), unknown)
        metric.forEach { assertTrue(it, Units.name(it) != it) }
    }

    @Test
    fun tilesShowTheUnitsInUse() {
        assertEquals("210", SignalStyle.format(PidCatalog.ID_COOLANT, 99.0))
        assertEquals("°F", SignalStyle.unit(PidCatalog.ID_COOLANT))
        assertEquals("5.1", SignalStyle.format(PidCatalog.ID_INTAKE_MAP, 35.0))
        assertEquals("55", SignalStyle.format(PidCatalog.ID_SPEED, 88.0))
        assertEquals(99.0, SignalStyle.stored(PidCatalog.ID_COOLANT, 210.2), 0.001)
        assertEquals("Up to 12 mph", Regime.SLOW.label)
        assertEquals("12 to 37 mph", Regime.CITY.label)
    }

    @Test
    fun countryDecidesTheMoneyAndThePetrol() {
        assertEquals("$12.50", Units.money(12.5))
        assertEquals(14.1, FuelModel.stoichAfr, 0.0)
        Units.country = "BR"
        assertEquals("R$ 12.50", Units.money(12.5))
        assertEquals(12.8, FuelModel.stoichAfr, 0.0)
        Texts.language = Language.PORTUGUESE
        assertEquals("R$ 1.234,50", Units.money(1234.5))
        Units.country = ""
        assertEquals("1,00", Units.money(1.0))
        assertEquals("", Units.currencyNote)
    }

    @Test
    fun phoneCountryDecidesTheFirstOne() {
        assertEquals(UnitSystem.IMPERIAL, UnitSystem.forDevice(Locale.forLanguageTag("es-US")))
        assertEquals(UnitSystem.METRIC, UnitSystem.forDevice(Locale.forLanguageTag("pt-BR")))
        assertEquals(UnitSystem.METRIC, UnitSystem.forDevice(Locale.forLanguageTag("en")))
    }

    /** A text with a metric unit next to a figure would not follow the choice. */
    @Test
    fun noMetricFigureIsLeftInTheTexts() {
        val figure = Regex("""(\d|\}|[df]) ?(°C|km/h|km/L|km|kPa)\b""")
        assertEquals(emptyList<String>(), (ENGLISH.keys + ENGLISH.values).filter { figure.containsMatchIn(it) })
        for (folder in listOf("values", "values-en")) assertTrue(folder, !figure.containsMatchIn(File("src/main/res/$folder/strings.xml").readText()))
    }
}
