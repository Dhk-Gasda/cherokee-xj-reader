package com.example.agenticcar.revisao

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.AppParts
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.McpServerState
import com.example.agenticcar.data.recording.ObdSessionInfo
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.mcp.McpServerController
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.service.Elm327Link
import com.example.agenticcar.service.ObdLoggerService
import com.example.agenticcar.service.ObdSession
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.SimulatedCherokeeLink
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.net.Socket
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RevisaoAppTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val parts by lazy { EntryPointAccessors.fromApplication(app, AppParts::class.java) }

    private class Slow(val inner: Elm327Link, val extraMs: Long) : Elm327Link by inner {
        override suspend fun execute(command: String, timeoutMillis: Long): String { delay(extraMs); return inner.execute(command, timeoutMillis) }
    }

    private fun drive(extraMs: Long, minutes: Int): com.example.agenticcar.data.db.TripEntity {
        val before = runBlocking { parts.dao().recentTrips(1).firstOrNull()?.id }
        val base = System.currentTimeMillis() - minutes * 60_000L
        runTest {
            val link = Slow(SimulatedCherokeeLink(SimScenario.NORMAL, { currentTime }, Random(1)), extraMs)
            link.connect("x")
            withTimeoutOrNull(minutes * 60_000L) { ObdSession(link, parts.recorder(), "x", false, { currentTime }, { base + currentTime }).run {} }
        }
        parts.recorder().onDisconnected(base + minutes * 60_000L)
        return runBlocking { withTimeout(30_000) { var t = parts.dao().recentTrips(1).firstOrNull(); while (t?.endedAt == null || t.id == before) { delay(100); t = parts.dao().recentTrips(1).firstOrNull() }; t } }
    }

    private fun distance(extraMs: Long) = drive(extraMs, 30).let { println("REV pedido de ${150 + extraMs} ms: ${it.distanceKm} km, ${it.fuelUsedL} L em 30 min"); it.distanceKm }

    /** The provider remembers the folders of the previous test class. */
    @org.junit.Before fun forgetFolders() {
        val cache = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null)
        (cache as MutableMap<*, *>).clear()
    }

    @Test fun d2_distancia_leitorLento300ms() = assertEquals(distance(0), distance(150), 1.0)
    @Test fun d3_distancia_leitorLento500ms() = assertEquals(distance(0), distance(350), 1.0)

    @Test fun h1_viagemDe10Horas() {
        val t0 = System.currentTimeMillis()
        val trip = drive(0, 600)
        val t1 = System.currentTimeMillis()
        val file = runBlocking { parts.exporter().trip(trip) }
        val csv = app.cacheDir.parentFile!!.walk().filter { it.name.endsWith(".csv") }.maxByOrNull { it.lastModified() }!!
        val used = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1_000_000
        println("REV 10 h: ${trip.distanceKm} km, amostras ${trip.storedSamples}, bytes ${trip.storedBytes}, simular ${t1 - t0} ms, csv ${csv.length()} bytes em ${System.currentTimeMillis() - t1} ms ($file), memória $used MB")
        val last = csv.useLines { it.last() }
        println("REV última linha: ${last.take(120)}")
        val report = runBlocking { val a = System.currentTimeMillis(); parts.checkup().check(trip).also { println("REV check-up ${System.currentTimeMillis() - a} ms") } }
        assertTrue("${report.findings}", report.findings.isEmpty())
        assertTrue(trip.distanceKm in 380.0..470.0)
        assertTrue(trip.endedAt!! - trip.id > 9.9 * 3_600_000)
    }

    /** Killed without a goodbye: what is already in the database, and is the trip ever closed? */
    @Test fun h2_relogioVoltaNoMeioDaViagem_naoPerdeNemMisturaDados() {
        val r = parts.recorder(); val t = System.currentTimeMillis()
        r.onSessionStarted(ObdSessionInfo("x", null, null, null, listOf(PidCatalog.ID_RPM, PidCatalog.ID_SPEED), 1, false))
        fun second(at: Long) = r.onReadings(at, listOf(Reading(PidCatalog.ID_RPM, 1_800.0), Reading(PidCatalog.ID_SPEED, 60.0)))
        for (i in 0 until 600) second(t + i * 1_000L)
        for (i in 600 until 1_200) second(t + i * 1_000L - 3_600_000)
        val error = runCatching { r.onDisconnected(t + 1_200_000 - 3_600_000) }.exceptionOrNull()
        val trip = runBlocking { withTimeout(10_000) { var x = parts.dao().recentTrips(1).firstOrNull(); while (x?.endedAt == null) { delay(100); x = parts.dao().recentTrips(1).firstOrNull() }; x } }
        println("REV clock back: erro=$error, distância ${trip.distanceKm}, duração ${trip.endedAt!! - trip.id} ms")
        assertTrue("a viagem termina ${(trip.id - trip.endedAt!!) / 60_000} min antes de começar", trip.endedAt!! >= trip.id)
    }

    private fun raw(path: String, vararg headers: String): String = Socket("127.0.0.1", McpServerController.PORT).use { s ->
        s.soTimeout = 5_000
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
        s.getOutputStream().write(("POST $path HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nAccept: application/json, text/event-stream\r\nConnection: close\r\nContent-Length: ${body.length}\r\n" +
            headers.joinToString("") { "$it\r\n" } + "\r\n" + body).toByteArray())
        runCatching { s.getInputStream().bufferedReader().readText() }.getOrElse { "ERRO $it" }
    }

    @Test fun i1_tokenCurtoPeloTunel_recusadoEmQualquerEscrita() {
        shadowOf(app).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.POST_NOTIFICATIONS)
        val service = Robolectric.buildService(ObdLoggerService::class.java, ObdLoggerService.intent(app, ObdLoggerService.ACTION_MCP_START)).create().startCommand(0, 1)
        val end = System.currentTimeMillis() + 40_000
        while (parts.state().mcp.value.let { it !is McpServerState.Running && it != McpServerState.WaitingForWifi }) { assertTrue("${parts.state().mcp.value}", System.currentTimeMillis() < end); Thread.sleep(50) }
        val token = parts.tokens().access.value.localToken
        val base = McpServerController.PATH
        val tunnel = "CF-Ray: 1"
        fun code(r: String) = r.lineSequence().first()
        val encoded = "%%%02X".format(token[0].code) + token.drop(1)
        val results = linkedMapOf(
            "local sem tunel" to raw("$base/$token"), "tunel normal" to raw("$base/$token", tunnel),
            "tunel com %" to raw("$base/$encoded", tunnel), "tunel barra final" to raw("$base/$token/", tunnel),
            "tunel barra dupla" to raw("/$base/$token", tunnel), "tunel MAIUSCULA" to raw("${base.uppercase()}/$token", tunnel),
            "publico desligado" to raw("$base/${parts.tokens().access.value.publicToken}", tunnel),
            "publico desligado %" to raw("$base/%${"%02X".format(parts.tokens().access.value.publicToken[0].code)}${parts.tokens().access.value.publicToken.drop(1)}", tunnel),
        )
        results.forEach { (k, v) -> println("REV porta $k: ${code(v)} ferramentas=${"get_checkup" in v}") }
        service.destroy()
        assertTrue("controle", "get_checkup" in results.getValue("local sem tunel"))
        assertEquals("pedidos do túnel atendidos", emptyList<String>(), results.filter { it.key != "local sem tunel" && "get_checkup" in it.value }.keys.toList())
    }

    /** Tapping another reader while one is connected: the old session's goodbye must not close the new one. */
    @Test fun j1_trocaDeLeitor_naoFechaANova() {
        shadowOf(app).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.POST_NOTIFICATIONS)
        fun connect(s: SimScenario) = ObdLoggerService.intent(app, ObdLoggerService.ACTION_CONNECT).putExtra(ObdLoggerService.EXTRA_DEVICE_ADDRESS, s.address)
        val service = Robolectric.buildService(ObdLoggerService::class.java, connect(SimScenario.NORMAL)).create().startCommand(0, 1)
        fun waitConnected(name: String) { val end = System.currentTimeMillis() + 40_000
            while ((parts.state().obd.value as? ObdConnectionState.Connected)?.deviceName != name) { assertTrue("$name ${parts.state().obd.value}", System.currentTimeMillis() < end); Thread.sleep(20) } }
        waitConnected(SimScenario.NORMAL.label)
        service.get().onStartCommand(connect(SimScenario.FAULTS), 0, 2)
        waitConnected(SimScenario.FAULTS.label); Thread.sleep(1_500)
        assertTrue(parts.state().recorder.value.sessionActive)
        service.destroy()
    }
}
