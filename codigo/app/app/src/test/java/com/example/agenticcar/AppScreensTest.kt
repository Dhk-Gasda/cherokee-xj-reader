package com.example.agenticcar

import android.app.Application
import org.robolectric.Shadows.shadowOf
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowPowerManager
import java.net.URI
import java.net.Proxy
import java.net.HttpURLConnection
import com.example.agenticcar.service.ObdLoggerService
import com.example.agenticcar.protocol.mcp.McpServerController
import com.example.agenticcar.data.McpServerState
import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.FileProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.data.EngineSetup
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.service.ObdSession
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.service.SimulatedCherokeeLink
import com.example.agenticcar.checkup.Trend
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onLast
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * The real app, database and screens on a phone the size of a Galaxy S23, fed by the simulated
 * Cherokee. Screenshots go to `app/build/screens`. The forms are tested apart, in DiaryDialogsTest: opened
 * over the full app, any dialog with a text field keeps this test setup from ever becoming idle.
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "pt-rBR-w360dp-h780dp-xxhdpi")
class AppScreensTest {

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val app: Context = ApplicationProvider.getApplicationContext<Application>()
    private val parts by lazy { EntryPointAccessors.fromApplication(app, AppParts::class.java) }

    /** FileProvider remembers the folders for the whole process, and each test runs with new ones. */
    @Before
    fun forgetSharedFolders() {
        val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null)
        (cache as MutableMap<*, *>).clear()
    }

    /** Records [minutes] of driving that ended just now. [simulated] = false makes it count for the diary. */
    private fun drive(scenario: SimScenario, minutes: Int, simulated: Boolean = true, finish: Boolean = true, daysAgo: Int = 0) {
        val base = System.currentTimeMillis() - minutes * 60_000L - daysAgo * 86_400_000L
        runTest {
            val link = SimulatedCherokeeLink(scenario, { currentTime }, Random(1))
            link.connect(scenario.address)
            val session = ObdSession(link, parts.recorder(), scenario.label, simulated, { currentTime }, { base + currentTime })
            withTimeoutOrNull(minutes * 60_000L) { session.run {} }
        }
        if (!finish) return
        parts.recorder().onDisconnected(base + minutes * 60_000L)
        runBlocking { withTimeout(20_000) { while (parts.dao().recentTrips(1).firstOrNull()?.endedAt == null) delay(100) } }
    }

    private fun waitFor(text: String) = compose.waitUntil(15_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Lets background work, such as the board's periodic refresh, reach the screen. */
    private fun settle() {
        compose.waitForIdle()
        Thread.sleep(1_500)
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/screens/$name.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test
    fun firstStart_everyTabOpensEmpty() {
        waitFor("Carro")
        shot("01-carro-vazio")
        for (tab in listOf("Painel", "Check-up", "Diário", "Análise")) {
            compose.onNodeWithText(tab).performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Check-up").performClick()
        waitFor("aponta possíveis falhas")
        shot("02-checkup-vazio")
    }

    @Test
    fun faultyCar_isExplainedOnScreen() {
        drive(SimScenario.FAULTS, 15)
        val trip = runBlocking { parts.dao().recentTrips(1).first() }
        val report = runBlocking { parts.checkup().check(trip) }
        assertTrue("the text for Claude has the fuel trims", Regex("""V; \d+ %""").containsMatchIn(parts.checkup().text(trip, report)))
        assertTrue("${report.findings}", report.findings.any { it.title.startsWith("P0171") && "Quando a falha apareceu" in it.evidence })
        compose.onNodeWithText("Check-up").performClick()
        waitFor("P0171")
        shot("03-checkup-falhas")
        compose.onNodeWithText("Não deu para avaliar").performScrollTo()
        shot("04-checkup-meio")
        compose.onNodeWithText("Enviar ao Claude").performScrollTo()
        shot("05-checkup-fim")
    }

    /** The trip before a repair against the one after it, on the screen and for Claude, in both languages and units. */
    @Test
    fun repairedCar_isComparedWithTheTripBefore() {
        drive(SimScenario.BOARD_BEFORE, 15, daysAgo = 2)
        drive(SimScenario.BOARD_AFTER, 15)
        val (after, before) = runBlocking { withTimeout(20_000) { while (parts.dao().recentTrips(5).count { it.endedAt != null } < 2) delay(100) }; parts.dao().recentTrips(2) }
        val c = runBlocking { parts.checkup().compare(after, before) }
        assertEquals("the older is always the one before", before.id, c.before.id)
        val r = c.report
        assertTrue("${r.bands}", r.bands.count { it.shared } >= 3)
        assertTrue("${r.changes}", r.changes.any { it.trend == Trend.BETTER && it.title.startsWith("Mistura com o pé embaixo") })
        assertTrue("${r.gone} ${r.still} ${r.unsure}", r.gone.any { it.title == "Sonda marcando mistura pobre com o pé embaixo" })
        File("build/screens/comparacao.txt").apply { parentFile?.mkdirs() }.writeText(parts.checkup().text(c))
        val back = runBlocking { runCatching { parts.checkup().compare(after, after) }.exceptionOrNull() }
        assertEquals("Escolha duas viagens diferentes.", back?.message)

        compose.onNodeWithText("Check-up").performClick()
        waitFor("comparar com")
        shot("30-comparar")
        compose.onNodeWithText("Antes e depois: comparar com…").performScrollTo().performClick()
        compose.onAllNodes(hasText(" · ", substring = true) and hasClickAction()).onLast().performClick()
        waitFor(r.verdict.label)
        shot("31-comparacao")
        compose.onNodeWithText(com.example.agenticcar.checkup.Comparison.rpm(r.bands.last())).performScrollTo()
        shot("32-comparacao-faixas")
        compose.onNodeWithText("Enviar a comparação ao Claude").performScrollTo()
        shot("33-comparacao-fim")

        Texts.language = Language.ENGLISH
        Units.system = UnitSystem.IMPERIAL
        val text = parts.checkup().text(runBlocking { parts.checkup().compare(before, after) })
        File("build/screens/comparacao-en.txt").writeText(text)
        assertTrue(text, Regex("[à-úÀ-Ú]|°C|km|kPa").find(text) == null)
        Texts.language = Language.PORTUGUESE
        Units.system = UnitSystem.METRIC
    }

    /** The other way around: a car that got worse shows the suspect and the cheap test first. */
    @Test
    fun carThatGotWorse_showsSuspectAndTest() {
        drive(SimScenario.BOARD_AFTER, 15, daysAgo = 2)
        drive(SimScenario.BOARD_BEFORE, 15)
        runBlocking { withTimeout(20_000) { while (parts.dao().recentTrips(5).count { it.endedAt != null } < 2) delay(100) } }
        compose.onNodeWithText("Check-up").performClick()
        waitFor("comparar com")
        compose.onNodeWithText("Antes e depois: comparar com…").performScrollTo().performClick()
        compose.onAllNodes(hasText(" · ", substring = true) and hasClickAction()).onLast().performClick()
        waitFor("Próximo suspeito")
        waitFor("Teste barato")
        shot("34-comparacao-pior")
    }

    /** A stock trip is marked as normal, the profile changes to turbo, and the next trip is judged as such. */
    @Test
    fun turboProfile_changesAlarmsAndComparesWithTheOriginal() {
        drive(SimScenario.NORMAL, 15, simulated = false)
        val stock = runBlocking { parts.dao().recentTrips(1).first() }
        assertTrue(runBlocking { parts.checkup().markAsNormal(stock) })
        assertEquals(110.0, parts.alertSettings().thresholds.value.coolantAttentionC, 0.0)

        waitFor("Mudar carro ou motor")
        compose.onNodeWithText("Mudar carro ou motor").performScrollTo().performClick()
        compose.onNodeWithText("Turbo").performScrollTo().performClick()
        compose.onNodeWithText("Quem comanda o motor").performScrollTo()
        shot("13-perfil")
        compose.onNodeWithText("Salvar").performScrollTo().performClick()
        waitFor("Cherokee XJ 1998, motor 4,0, turbo")
        shot("14-perfil-salvo")
        assertEquals(EngineSetup.TURBO, parts.vehicle().profile.value.engine.setup)
        assertEquals(108.0, parts.alertSettings().thresholds.value.coolantAttentionC, 0.0)
        assertEquals("a reloaded profile is the same", parts.vehicle().profile.value, VehicleSettings(app).profile.value)

        Thread.sleep(50)
        drive(SimScenario.TURBO, 14, simulated = false)
        val trip = runBlocking { withTimeout(20_000) { var t = parts.dao().recentTrips(5); while (t.size < 2) { delay(100); t = parts.dao().recentTrips(5) }; t.first { it.id != stock.id } } }
        assertEquals("TURBO/FACTORY/0", trip.engineState)
        assertEquals("STOCK/FACTORY/0", stock.engineState)
        val report = runBlocking { parts.checkup().check(trip) }
        assertTrue("${report.findings}", report.findings.isEmpty())
        assertTrue(report.original.isNotEmpty())
        val text = parts.checkup().text(trip, report)
        assertTrue(text, "Motor nesta viagem: turbo" in text && "O mesmo com o motor original" in text)

        compose.onNodeWithText("Check-up").performClick()
        waitFor("O mesmo com o motor original")
        shot("15-checkup-turbo")
        compose.onNodeWithText("O mesmo com o motor original").performScrollTo()
        shot("16-checkup-turbo-comparacao")
    }

    @Test
    fun overheating_showsTheAlarmOnEveryTab() {
        drive(SimScenario.OVERHEAT, 3, finish = false)
        parts.state().setObd(ObdConnectionState.Connected(SimScenario.OVERHEAT.label))
        waitFor("°C")
        shot("06-carro-alarme")
        compose.onNodeWithText("Painel").performClick()
        settle()
        shot("07-painel-alarme")
    }

    @Test
    @Config(sdk = [35], qualifiers = "pt-rBR-w780dp-h360dp-land-xxhdpi")
    fun board_landscape() {
        drive(SimScenario.NORMAL, 5, finish = false)
        parts.state().setObd(ObdConnectionState.Connected(SimScenario.NORMAL.label))
        compose.onNodeWithText("Painel").performClick()
        settle()
        shot("08-painel-deitado")
    }

    @Test
    fun diary_countsTripsCostsAndServices() {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        runBlocking {
            val d = parts.diary()
            val oil = d.state.first { it.items.isNotEmpty() }.items.first { it.item.name.startsWith("Óleo do motor") }.item
            d.updateItem(oil.copy(intervalKm = 5_000, intervalMonths = 6))
            d.addService(ServiceEntity(itemId = oil.id, t = now - 100 * day, km = 210_000.0, title = oil.name, part = "5W-30, filtro novo", cost = 320.0))
            d.addFueling(FuelingEntity(t = now - 20 * day, km = 214_300.0, litres = 58.0, pricePerL = 6.29, fullTank = true))
            d.addFueling(FuelingEntity(t = now - 5 * day, km = 214_700.0, litres = 61.5, pricePerL = 6.39, fullTank = true))
        }
        drive(SimScenario.NORMAL, 12, simulated = false)
        val state = runBlocking { withTimeout(10_000) { parts.diary().state.first { it.trips.isNotEmpty() } } }
        val trip = state.trips.single()
        assertTrue("odometer ${state.odometerKm}", state.odometerKm!! in 214_704.0..214_714.0)
        assertEquals(400 / 61.5, state.intervals.single().kmPerL, 0.01)
        assertTrue("cost ${trip.cost}", trip.cost!!.cost!! in 2.0..25.0)

        val csv = runBlocking { parts.exporter().trip(trip.trip) }
        assertNotNull(csv)
        val file = File(app.cacheDir.parentFile!!.absolutePath).walk().first { it.name.endsWith(".csv") }
        file.copyTo(File("build/screens/viagem.csv").apply { parentFile?.mkdirs() }, overwrite = true)

        compose.onNodeWithText("Diário").performClick()
        waitFor("Óleo do motor")
        shot("09-diario")
        compose.onNodeWithText("Combustível").performClick()
        waitFor("km/L")
        shot("10-combustivel")
        compose.onNodeWithText("Viagens").performClick()
        waitFor("R$")
        shot("11-viagens")
        compose.onNodeWithText("Análise").performClick()
        settle()
        shot("12-analise")
    }

    /** The foreground service itself: connects, reads, records and stops, as the Connect button makes it do. */
    @Test
    fun service_connectsAndDisconnects() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
        fun command(action: String) = ObdLoggerService.intent(app, action).putExtra(ObdLoggerService.EXTRA_DEVICE_ADDRESS, SimScenario.NORMAL.address)
        val service = Robolectric.buildService(ObdLoggerService::class.java, command(ObdLoggerService.ACTION_CONNECT)).create().startCommand(0, 1)
        fun waitUntil(what: String, condition: () -> Boolean) {
            val end = System.currentTimeMillis() + 25_000
            while (!condition()) {
                assertTrue("$what: ${parts.state().obd.value}", System.currentTimeMillis() < end)
                Thread.sleep(50)
            }
        }
        waitUntil("connected") { parts.state().obd.value is ObdConnectionState.Connected }
        waitUntil("coolant") { parts.state().metrics.value.coolantTempCelsius != null }
        waitUntil("trip") { parts.state().metrics.value.tripActive }
        waitUntil("awake") { ShadowPowerManager.getLatestWakeLock()?.isHeld == true }

        service.get().onStartCommand(command(ObdLoggerService.ACTION_MCP_START), 0, 2)
        waitUntil("server") { parts.mcpAnswers() }
        val tools = ask("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")
        assertTrue(tools, "get_checkup" in tools && "get_diary" in tools && "get_comparison" in tools)
        val checkup = ask("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_checkup","arguments":{}}}""")
        assertTrue(checkup, "possible_faults" in checkup)
        val diary = ask("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"get_diary","arguments":{}}}""")
        assertTrue(diary, "do motor" in diary && "no_interval" in diary)
        fun knock(code: String) = (URI("http://127.0.0.1:${McpServerController.PORT}${McpServerController.PATH}/$code").toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection).responseCode
        repeat(10) { assertEquals(404, knock("errado$it")) }
        assertEquals("even the right code waits", 429, knock(parts.tokens().access.value.localToken))

        service.get().onStartCommand(command(ObdLoggerService.ACTION_STOP), 0, 3)
        waitUntil("disconnected") { parts.state().obd.value == ObdConnectionState.Disconnected }
        waitUntil("asleep") { ShadowPowerManager.getLatestWakeLock()?.isHeld == false }
        service.destroy()
        waitUntil("saved") { runBlocking { parts.dao().recentTrips(1).firstOrNull()?.endedAt != null } }
    }

    /** The same service with our own board, still simulated: it needs no other step from the user. */
    @Test
    fun service_readsTheBoardAndHidesAnOldTemperature() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
        fun command(action: String) = ObdLoggerService.intent(app, action).putExtra(ObdLoggerService.EXTRA_DEVICE_ADDRESS, SimScenario.BOARD.address)
        val service = Robolectric.buildService(ObdLoggerService::class.java, command(ObdLoggerService.ACTION_CONNECT)).create().startCommand(0, 1)
        fun waitUntil(what: String, condition: () -> Boolean) {
            val end = System.currentTimeMillis() + 40_000
            while (!condition()) {
                assertTrue("$what: ${parts.state().obd.value}", System.currentTimeMillis() < end)
                Thread.sleep(50)
            }
        }
        waitUntil("oil from the network") { CcdDecoder.ID_OIL_PRESSURE in parts.state().liveSignals.value }
        waitUntil("load from the diagnosis") { parts.state().metrics.value.engineLoadPercent != null }
        waitUntil("running") { (parts.state().metrics.value.rpm ?: 0) > 400 }
        compose.onNodeWithText("Painel").performClick()
        settle()
        compose.onNodeWithText("Cherokee", substring = true).performClick()
        waitFor("Placa própria")
        compose.onNodeWithText("Placa própria").performClick()
        settle()
        shot("13-painel-placa")
        compose.onNodeWithText("Carro").performClick()
        waitFor("Placa em modo só leitura")
        waitFor("Vigiando")
        shot("17-carro-placa")

        service.get().onStartCommand(command(ObdLoggerService.ACTION_STOP), 0, 2)
        waitUntil("disconnected") { parts.state().obd.value == ObdConnectionState.Disconnected }
        service.destroy()

        val t = System.currentTimeMillis()
        parts.recorder().onReadings(t, listOf(Reading(PidCatalog.ID_COOLANT, 95.0)))
        parts.recorder().dropStale(t + 9_000)
        assertEquals(95, parts.state().metrics.value.coolantTempCelsius)
        parts.recorder().dropStale(t + 11_000)
        assertEquals(null, parts.state().metrics.value.coolantTempCelsius)
        parts.recorder().onDisconnected(t)
    }

    /** From the button to the board answering with its new program, and the car read again afterwards. */
    @Test
    fun service_updatesTheBoard() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
        fun command(action: String) = ObdLoggerService.intent(app, action).putExtra(ObdLoggerService.EXTRA_DEVICE_ADDRESS, SimScenario.BOARD.address)
        waitFor("Carro")
        assertTrue("no board, no card", texts().none { it == "Programa da placa" })
        val service = Robolectric.buildService(ObdLoggerService::class.java, command(ObdLoggerService.ACTION_CONNECT)).create().startCommand(0, 1)
        compose.waitUntil(40_000) { parts.state().obd.value is ObdConnectionState.Connected }
        waitFor("A placa tem o programa 0.1.6, e este app traz o 0.1.7.")
        compose.onNodeWithText("Atualizar a placa").performScrollTo()
        shot("28-placa-atualizar")

        val shadow = shadowOf(app)
        while (shadow.nextStartedService != null) Unit
        compose.onNodeWithText("Atualizar a placa").performClick()
        compose.waitForIdle()
        val asked = shadow.nextStartedService
        assertEquals(ObdLoggerService.ACTION_UPDATE_BOARD, asked.action)
        service.get().onStartCommand(asked, 0, 2)
        compose.waitUntil(20_000) { texts().any { Regex("Enviando o programa: [1-9].*").matches(it) } }
        assertTrue("one update at a time", texts().none { it == "Atualizar a placa" })
        shot("29-placa-enviando")
        compose.waitUntil(90_000) { texts().any { it == "Placa atualizada para o programa 0.1.7." } }
        shot("30-placa-atualizada")
        compose.waitUntil(40_000) { parts.state().obd.value is ObdConnectionState.Connected }
        assertTrue(texts().none { it == "Atualizar a placa" })

        service.get().onStartCommand(command(ObdLoggerService.ACTION_STOP), 0, 3)
        compose.waitUntil(40_000) { parts.state().obd.value == ObdConnectionState.Disconnected }
        service.destroy()
        compose.waitUntil(10_000) { texts().none { it == "Programa da placa" } }
    }

    /** The record is turned on by hand, on the screen, and holds what the board heard on the next connection. */
    @Test
    fun rawBusRecord_isTurnedOnAndShared() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
        fun flip(title: String) = compose.onNode(isToggleable() and hasAnySibling(hasText(title))).performScrollTo().performClick()
        waitFor("Modo de teste")
        flip("Modo de teste")
        waitFor("Registro da rede do carro")
        assertEquals("nothing to send yet", null, runBlocking { parts.exporter().rawBus() })
        flip("Registro da rede do carro")
        compose.waitForIdle()
        compose.onNodeWithText("Enviar o último registro").performScrollTo()
        shot("18-registro-da-rede")

        fun command(action: String) = ObdLoggerService.intent(app, action).putExtra(ObdLoggerService.EXTRA_DEVICE_ADDRESS, SimScenario.BOARD.address)
        val service = Robolectric.buildService(ObdLoggerService::class.java, command(ObdLoggerService.ACTION_CONNECT)).create().startCommand(0, 1)
        compose.waitUntil(40_000) { CcdDecoder.ID_OIL_PRESSURE in parts.state().liveSignals.value }
        service.get().onStartCommand(command(ObdLoggerService.ACTION_STOP), 0, 2)
        compose.waitUntil(40_000) { parts.state().obd.value == ObdConnectionState.Disconnected }
        service.destroy()

        assertNotNull(runBlocking { parts.exporter().rawBus() })
        val lines = File(app.cacheDir, "exports").listFiles()!!.single { it.name.endsWith("_simulada.csv") }.readLines()
        assertTrue("$lines", lines.any { Regex(".*;sim;0C( [0-9A-F]{2}){5}").matches(it) })
        // Off again: the settings outlive this test.
        flip("Registro da rede do carro")
        flip("Modo de teste")
    }

    private fun AppParts.mcpAnswers() = state().mcp.value.let { it is McpServerState.Running || it == McpServerState.WaitingForWifi }

    private fun ask(body: String): String {
        val url = "http://127.0.0.1:${McpServerController.PORT}${McpServerController.PATH}/${parts.tokens().access.value.localToken}"
        val c = URI(url).toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Accept", "application/json, text/event-stream")
        c.outputStream.use { it.write(body.toByteArray()) }
        return (if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText()
    }

    /** Every text on the screen, however deep. */
    private fun texts(): List<String> = compose.onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }

    private fun assertEnglish(where: String) {
        compose.waitForIdle()
        // "Português" is how the language card names the other choice.
        val left = texts().filter { t -> t !in setOf("Português", "Idioma · Language") && Regex("[à-úÀ-Ú]|\\b(de|da|com|sem|para|carro|viagem)\\b").containsMatchIn(t) }
        assertTrue("$where: $left", left.isEmpty())
    }

    /** From Portuguese to English on the screen itself, through every tab, and back. */
    @Test
    fun language_changesEverywhereAtOnce() {
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        runBlocking {
            val d = parts.diary()
            val oil = d.state.first { it.items.isNotEmpty() }.items.first { it.item.name.startsWith("Óleo do motor") }.item
            d.updateItem(oil.copy(intervalKm = 5_000, intervalMonths = 6))
            d.addService(ServiceEntity(itemId = oil.id, t = now - 100 * day, km = 210_000.0, title = oil.name, cost = 320.0))
            d.addFueling(FuelingEntity(t = now - 20 * day, km = 214_300.0, litres = 58.0, pricePerL = 6.29, fullTank = true))
            d.addFueling(FuelingEntity(t = now - 5 * day, km = 214_700.0, litres = 61.5, pricePerL = 6.39, fullTank = true))
        }
        drive(SimScenario.FAULTS, 15)
        waitFor("Carro")
        compose.onNodeWithText("Idioma · Language").performScrollTo()
        shot("20-idioma")
        compose.onNodeWithText("English").performScrollTo().performClick()
        waitFor("Dashboard")
        assertEquals(Language.ENGLISH, Texts.language)
        assertEnglish("car")
        shot("21-en-car")
        compose.onNodeWithText("Dashboard").performClick()
        settle()
        assertEnglish("dashboard")
        shot("22-en-dashboard")
        compose.onNodeWithText("Check-up").performClick()
        waitFor("P0171")
        assertEnglish("check-up")
        shot("23-en-checkup")
        compose.onNodeWithText("Could not be assessed").performScrollTo()
        shot("24-en-checkup-middle")
        compose.onNodeWithText("Logbook").performClick()
        waitFor("Engine oil and filter")
        assertEnglish("logbook")
        shot("25-en-logbook")
        compose.onNodeWithText("Fuel").performClick()
        waitFor("km/L")
        assertEnglish("fuel")
        shot("26-en-fuel")
        compose.onNodeWithText("Trips").performClick()
        settle()
        assertEnglish("trips")
        compose.onNodeWithText("Analysis").performClick()
        settle()
        assertEnglish("analysis")
        shot("27-en-analysis")

        val trip = runBlocking { parts.dao().recentTrips(1).first() }
        val text = parts.checkup().text(trip, runBlocking { parts.checkup().check(trip) })
        File("build/screens/checkup-en.txt").writeText(text)
        assertTrue(text, Regex("[à-úÀ-Ú]").find(text) == null)

        compose.onNodeWithText("Car").performClick()
        compose.onNodeWithText("Português").performScrollTo().performClick()
        waitFor("Carro")
        assertEquals(Language.PORTUGUESE, Texts.language)
        compose.onNodeWithText("Diário").performClick()
        waitFor("Óleo do motor")
    }

    /** From metric to imperial on the screen itself, through the tabs, and back. */
    @Test
    fun units_changeEverywhereAtOnce() {
        val now = System.currentTimeMillis()
        runBlocking {
            val d = parts.diary()
            d.addFueling(FuelingEntity(t = now - 20 * 86_400_000L, km = 214_300.0, litres = 58.0, pricePerL = 6.29, fullTank = true))
            d.addFueling(FuelingEntity(t = now - 5 * 86_400_000L, km = 214_700.0, litres = 61.5, pricePerL = 6.39, fullTank = true))
        }
        drive(SimScenario.OVERHEAT, 15)
        val metric = Regex("""°C|km/h|km/L|\bkPa\b|\d km\b""")
        fun assertImperial(where: String) {
            compose.waitForIdle()
            val left = texts().filter { metric.containsMatchIn(it) && "Imperial:" !in it }
            assertTrue("$where: $left", left.isEmpty())
        }
        waitFor("Carro")
        compose.onNodeWithText("Imperial").performScrollTo().performClick()
        waitFor("Carro")
        assertEquals(UnitSystem.IMPERIAL, Units.system)
        compose.onNodeWithText("Unidades").performScrollTo()
        shot("30-unidades")
        assertImperial("car")
        compose.onNodeWithText("Painel").performClick()
        settle()
        assertImperial("dashboard")
        shot("31-imperial-painel")
        compose.onNodeWithText("Check-up").performClick()
        waitFor("°F")
        assertImperial("check-up")
        shot("32-imperial-checkup")
        compose.onNodeWithText("Diário").performClick()
        waitFor(" mi")
        assertImperial("diary")
        compose.onNodeWithText("Combustível").performClick()
        waitFor("mpg")
        assertImperial("fuel")
        shot("33-imperial-combustivel")
        compose.onNodeWithText("Viagens").performClick()
        settle()
        assertImperial("trips")
        compose.onNodeWithText("Análise").performClick()
        settle()
        assertImperial("analysis")
        val trip = runBlocking { parts.dao().recentTrips(1).first() }
        val text = parts.checkup().text(trip, runBlocking { parts.checkup().check(trip) })
        assertTrue(text, metric.find(text) == null)

        compose.onNodeWithText("Carro").performClick()
        compose.onNodeWithText("Métrico").performScrollTo().performClick()
        waitFor("Carro")
        assertEquals(UnitSystem.METRIC, Units.system)
    }

    /** A phone set to the United States opens in imperial units, with nobody choosing them. */
    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w360dp-h780dp-xxhdpi")
    fun americanPhone_startsInImperial() {
        waitFor("Logbook")
        assertEquals(UnitSystem.IMPERIAL, Units.system)
        assertEquals("\$", Units.currency)
    }

    /** A phone in any other language opens in English. */
    @Test
    @Config(sdk = [35], qualifiers = "es-rAR-w360dp-h780dp-xxhdpi")
    fun foreignPhone_startsInEnglish() {
        waitFor("Logbook")
        assertEnglish("first screen")
    }
}
