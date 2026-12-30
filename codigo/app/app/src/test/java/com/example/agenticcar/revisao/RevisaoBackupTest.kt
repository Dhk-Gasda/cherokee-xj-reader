package com.example.agenticcar.revisao

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.data.db.TelemetryDatabase
import com.example.agenticcar.diary.DiaryRepository
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.testTrip
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The trips hold the places visited: they never go to the cloud, and the diary still does. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class RevisaoBackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.isDirectory }

    private fun rules(path: String, section: String): List<Element> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, path)).documentElement
        val parent = if (root.tagName == section) root else root.getElementsByTagName(section).item(0) as Element
        return (0 until parent.childNodes.length).mapNotNull { parent.childNodes.item(it) as? Element }
    }

    private fun Element.covers(file: String): Boolean {
        val (domain, name) = file.split(":")
        val path = getAttribute("path")
        return getAttribute("domain") == domain && (path == "." || name == path || name.startsWith("$path/"))
    }

    /** Android's own rule: with an include only the included goes, and an exclude always wins. */
    private fun goes(rules: List<Element>, file: String, direct: Boolean): Boolean {
        val includes = rules.filter { it.tagName == "include" }
        val included = includes.isEmpty() ||
            includes.any { it.covers(file) && (direct || it.getAttribute("requireFlags").isEmpty()) }
        return included && rules.none { it.tagName == "exclude" && it.covers(file) }
    }

    private val places = listOf(
        "database:telemetry.db", "database:telemetry.db-wal", "database:telemetry.db-shm", "database:telemetry.db-journal",
        "file:rede/0001.log", "sharedpref:board_trips.xml", "sharedpref:checkup.xml", "sharedpref:diary.xml",
    )
    private val settings = settingsFiles().filter { it != "mcp_auth" && "sharedpref:$it.xml" !in places }.map { "sharedpref:$it.xml" } + "file:diario/diario.json"
    private val codes = "sharedpref:mcp_auth.xml"

    /** Read from the code, so that a new settings file cannot be forgotten in the list of Android 9 to 11. */
    private fun settingsFiles(): Set<String> {
        val name = Regex("""getSharedPreferences\((?:"(\w+)"|PREFS)""")
        val constant = Regex("""const val PREFS = "(\w+)"""")
        return File(res.parentFile, "java").walk().filter { it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            name.findAll(text).map { it.groupValues[1].ifEmpty { constant.find(text)!!.groupValues[1] } }
        }.toSet()
    }

    private fun check(rules: List<Element>, direct: Boolean, trips: Boolean) {
        places.forEach { assertEquals(it, trips, goes(rules, it, direct)) }
        settings.forEach { assertTrue(it, goes(rules, it, direct)) }
        assertFalse(goes(rules, codes, direct))
    }

    @Test
    fun regras_viagensSoNaPassagemDireta() {
        assertTrue(settings.size >= 8)
        val android12 = "xml/data_extraction_rules.xml"
        check(rules(android12, "cloud-backup"), direct = false, trips = false)
        check(rules(android12, "device-transfer"), direct = true, trips = true)
        val android9 = rules("xml-v28/backup_rules.xml", "full-backup-content")
        check(android9, direct = false, trips = false)
        check(android9, direct = true, trips = true)
        val android8 = rules("xml/backup_rules.xml", "full-backup-content")
        check(android8, direct = false, trips = false)
        check(android8, direct = true, trips = false)
    }

    @Test
    fun diario_voltaNoCelularNovoSemAsViagens() = runBlocking<Unit> {
        val old = TelemetryDatabase.build(context)
        old.telemetryDao().upsertTrips(listOf(testTrip(1_000, km = 12.5)))
        DiaryRepository(old.diaryDao(), context).run {
            addItem("Correia", 90_000, null)
            val item = state.first().items.single { it.item.name == "Correia" }.item
            addService(ServiceEntity(itemId = item.id, t = 5, km = 200_000.5, title = "Troca da \"correia\"", cost = 120.0))
            addService(ServiceEntity(itemId = null, t = 6, km = 200_100.0, title = "Reparo", part = "X1", note = "duas\nlinhas"))
            addFueling(FuelingEntity(t = 7, km = 200_200.0, litres = 40.5, pricePerL = 6.19, fullTank = true))
            setOdometer(200_300.0)
            deleteItem(state.first().items.first { it.item.name == "Pneus" }.item)
        }
        val before = DiaryRepository(old.diaryDao(), context).state.first()
        old.close()

        // What Android would bring from the cloud: the copy, without the database nor diary.xml.
        context.deleteDatabase(TelemetryDatabase.NAME)
        context.getSharedPreferences("diary", Context.MODE_PRIVATE).edit().clear().commit()

        val new = TelemetryDatabase.build(context)
        val repository = DiaryRepository(new.diaryDao(), context)
        // Writing before anything was read must not lose the copy.
        repository.addItem("Buzina", null, null)
        val after = repository.state.first()
        assertEquals(before.items.map { it.item }.toSet(), after.items.map { it.item }.filter { it.name != "Buzina" }.toSet())
        assertEquals(before.services, after.services)
        assertEquals(before.fuelings, after.fuelings)
        assertEquals(before.lastReading, after.lastReading)
        assertTrue(new.telemetryDao().recentTrips(5).isEmpty())
        new.close()
    }

    @Test
    fun diario_deQuemSoAtualizouGanhaACopia_eCopiaEstragadaNaoAtrapalha() = runBlocking<Unit> {
        val db = TelemetryDatabase.build(context)
        val copy = File(context.filesDir, "diario/diario.json")
        db.diaryDao().insertItems(listOf(MaintenanceItemEntity(name = "Antigo")))
        context.getSharedPreferences("diary", Context.MODE_PRIVATE).edit().putBoolean("seeded", true).commit()
        assertFalse(copy.exists())
        assertEquals("Antigo", DiaryRepository(db.diaryDao(), context).state.first().items.single().item.name)
        assertTrue(copy.readText().contains("Antigo"))
        db.close()

        context.deleteDatabase(TelemetryDatabase.NAME)
        context.getSharedPreferences("diary", Context.MODE_PRIVATE).edit().clear().commit()
        copy.writeText("{\"version\":1,\"items\":[{")
        val fresh = TelemetryDatabase.build(context)
        assertEquals(DiaryRepository.SUGGESTED_ITEMS.size, DiaryRepository(fresh.diaryDao(), context).state.first().items.size)
        fresh.close()
    }

    @Test
    fun planilha_soComOQueTemSignificado() {
        listOf(PidCatalog.ID_RPM, PidCatalog.ID_COOLANT, PidCatalog.ID_GPS_LATITUDE, PidCatalog.ID_ROAD_GRADE, PidCatalog.ID_FUEL_RATE_EST)
            .forEach { assertTrue("$it", PidCatalog.inTripTable(it)) }
        listOf(PidCatalog.RAW_ID_BASE + 0x99, PidCatalog.ID_FUEL_TYPE, 0x7FFF)
            .forEach { assertFalse("$it", PidCatalog.inTripTable(it)) }
    }
}
