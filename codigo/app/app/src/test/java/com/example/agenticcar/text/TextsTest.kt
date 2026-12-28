package com.example.agenticcar.text

import com.example.agenticcar.checkup.DtcTable
import com.example.agenticcar.checkup.Regime
import com.example.agenticcar.data.EngineControl
import com.example.agenticcar.data.EngineSetup
import com.example.agenticcar.diary.Csv
import com.example.agenticcar.diary.DiaryRepository
import com.example.agenticcar.diary.parseDecimal
import com.example.agenticcar.protocol.obd.Monitors
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.sci.ModuleCodes
import com.example.agenticcar.protocol.sci.ModuleValues
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.ui.board.BoardTemplates
import com.example.agenticcar.ui.board.LayoutAction
import com.example.agenticcar.ui.board.SignalStyle
import com.example.agenticcar.ui.board.TileType
import com.example.agenticcar.ui.theme.Palette
import com.example.agenticcar.ui.theme.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

class TextsTest {
    private val sources = File("src/main/java").walk().filter { it.extension == "kt" && it.name != "English.kt" }.toList()

    @After
    fun back() {
        Texts.language = Language.PORTUGUESE
    }

    private fun unescape(t: String) = t.replace("\\\"", "\"").replace("\\$", "$").replace("\\n", "\n")

    @Test
    fun everyTextInTheCodeHasEnglish() {
        val call = Regex("""\btr\(\s*"((?:[^"\\]|\\.)*)"""")
        val used = sources.flatMap { f -> call.findAll(f.readText()).map { unescape(it.groupValues[1]) } }.toSet()
        assertTrue("found ${used.size}", used.size > 500)
        assertEquals(emptySet<String>(), used - ENGLISH.keys)
    }

    /** An accent in a literal outside [tr] and outside the table is a text that would stay in Portuguese. */
    @Test
    fun noPortugueseIsLeftOutsideTheTable() {
        val literal = Regex(""""((?:[^"\\\n]|\\.)*[à-úÀ-Ú](?:[^"\\\n]|\\.)*)"""")
        val allowed = setOf("Português")
        val left = sources.flatMap { f ->
            f.readLines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("/*") || it.trim().startsWith("//") }
                .flatMap { l -> literal.findAll(l.substringBefore(" // ")).map { unescape(it.groupValues[1]) } }
                .filter { it !in allowed && it !in ENGLISH && "$" !in it && ENGLISH.keys.none { k -> it in k } }.map { "${f.name}: $it" }
        }
        assertEquals(emptyList<String>(), left)
    }

    /** What is built from tables rather than written at the point of use. */
    private fun fromTables(): Map<String, String> = buildMap {
        PidCatalog.knownSignals.forEach { put("signal ${it.key}", it.name); put("label ${it.key}", SignalStyle.label(it.id)) }
        put("raw signal", PidCatalog.rawSignal(0x99).name)
        DtcTable.known.forEach { c -> DtcTable.describe(c).run { put(c, title); checks.forEachIndexed { i, t -> put("$c $i", t) } } }
        ModuleCodes.known.forEach { c -> ModuleCodes.describe(c).run { put("module $c", title); checks.forEachIndexed { i, t -> put("module $c $i", t) } } }
        ModuleValues.all.forEach { put("value ${it.id}", it.label) }
        Monitors.decode(0x07FFFF).forEachIndexed { i, m -> put("monitor $i", m.name) }
        DiaryRepository.SUGGESTED_ITEMS.forEach { put("item $it", tr(it)) }
        BoardTemplates.all.forEach { put("template ${it.id}", tr(it.name)) }
        BoardTemplates.descriptions.forEach { (id, t) -> put("description $id", tr(t)) }
        listOf(Regime.entries.map { it.label }, EngineSetup.entries.map { it.label }, EngineControl.entries.map { it.label }, SimScenario.entries.map { it.label },
            TileType.entries.map { it.label }, LayoutAction.entries.map { it.label }, ThemeMode.entries.map { it.label }, Palette.entries.map { it.label })
            .forEachIndexed { i, l -> l.forEachIndexed { j, t -> put("enum $i $j", t) } }
    }

    @Test
    fun tablesChangeWithTheLanguage() {
        val portuguese = fromTables()
        Texts.language = Language.ENGLISH
        val english = fromTables()
        val sameInBoth = setOf("RPM", "MAF", "EGR", "Turbo", "Original", "Cherokee", "Altitude")
        val same = portuguese.filter { (k, v) -> english[k] == v && v !in sameInBoth }
        assertEquals(emptyMap<String, String>(), same)
        assertTrue(english.values.none { Regex("[à-úÀ-Ú{}]").containsMatchIn(it) })
        assertEquals("Fuel injector 3", DtcTable.describe("P0203").checks[1])
        Texts.language = Language.PORTUGUESE
        assertEquals(portuguese, fromTables())
    }

    @Test
    fun interfaceFilesMatch() {
        fun read(folder: String): Map<String, String> {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).getElementsByTagName("string")
            return (0 until nodes.length).map { nodes.item(it) }.filter { it.attributes.getNamedItem("translatable")?.nodeValue != "false" }
                .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
        }
        val pt = read("values")
        val en = read("values-en")
        assertEquals(pt.keys, en.keys)
        val mark = Regex("""%\d\$[\d.]*[a-z]|%%""")
        for ((k, v) in pt) assertEquals(k, mark.findAll(v).map { it.value }.sorted().toList(), mark.findAll(en.getValue(k)).map { it.value }.sorted().toList())
        assertTrue(en.values.none { Regex("[à-úÀ-Ú]").containsMatchIn(it) })
    }

    @Test
    fun marksAreFilledOnce() {
        assertEquals("a {1} e b", tr("{0} e {1}", "a {1}", "b"))
        assertEquals("anything the user typed", tr("anything the user typed"))
    }

    @Test
    fun phoneLanguageDecidesTheFirstOne() {
        assertEquals(Language.PORTUGUESE, Language.forDevice(Locale.forLanguageTag("pt-PT")))
        assertEquals(Language.ENGLISH, Language.forDevice(Locale.forLanguageTag("de-DE")))
    }

    @Test
    fun numbersFollowTheLanguage() {
        assertEquals("1,5;\"a;b\"\n", Csv.row(listOf(Csv.number(1.5, 1), "a;b")))
        Texts.language = Language.ENGLISH
        assertEquals("1.5,\"a,b\"\n", Csv.row(listOf(Csv.number(1.5, 1), "a,b")))
        assertEquals(1234.5, parseDecimal("1,234.5")!!, 0.0)
        assertEquals(210_500.0, parseDecimal("210,500", grouped = true)!!, 0.0)
        assertEquals(5.99, parseDecimal("5,99")!!, 0.0)
        assertEquals(6.39, parseDecimal("6.39")!!, 0.0)
    }
}
