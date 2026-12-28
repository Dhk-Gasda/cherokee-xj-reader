package com.example.agenticcar.bot

import android.Manifest
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.AppParts
import com.example.agenticcar.MainActivity
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.data.recording.DtcKind
import com.example.agenticcar.data.recording.ObdSessionInfo
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.obd.PidCatalog
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * A robot with the phone in its hands: it presses, types, scrolls, turns the phone and goes back at random,
 * dialogs included, while the car sends anything. It works on the screen's own semantics, as a screen reader
 * does, so it needs no list of what to press.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "pt-rBR-w360dp-h780dp-xhdpi")
class BotScreensTest {
    private val app: Context = ApplicationProvider.getApplicationContext<Application>()
    private val parts by lazy { EntryPointAccessors.fromApplication(app, AppParts::class.java) }
    private val nonsense = Regex("""NaN|Infinity|∞|\bnull\b|\{\d\}|%[sd]\b""")
    private val texts = listOf("", " ", "0", "-1", "1", "214.700", "214,700", "61,5", "1e300", "999999999999999999999", "0,0000001", "NaN", "Infinity", "²", "١٢٣",
        "óleo; \"5W-30\"\nfiltro", "%s {0} %d", "🚙".repeat(30), "a".repeat(5_000), "12", "240", "06/2026")

    private val sizes = listOf("+w360dp-h780dp-port", "+w780dp-h360dp-land", "+w320dp-h500dp-port")

    private fun composeRoots(): List<RootForTest> {
        fun find(v: View): List<RootForTest> = if (v is RootForTest) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { find(v.getChildAt(it)) } else emptyList()
        // Only the window on top can be touched.
        return WindowInspector.getGlobalWindowViews().filter { it.isShown }.map(::find).lastOrNull { it.isNotEmpty() }.orEmpty()
    }

    /** Empty while a window that just opened has not drawn anything yet. */
    private fun nodes(): List<SemanticsNode> = try {
        composeRoots().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
    } catch (e: NullPointerException) {
        if (e.stackTrace.first().methodName != "SemanticsNode") throw e
        emptyList()
    }

    /** False when the app started its screen again and the test environment, not the app, could not follow. */
    private fun live(ms: Long): Boolean = try {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        // On a phone every frame is drawn, and drawing brings the layout up to date. Nothing draws here.
        composeRoots().forEach { it.measureAndLayoutForTest() }
        true
    } catch (e: NullPointerException) {
        if (e.stackTrace.none { it.className.endsWith("ActivityController") && it.methodName == "windowFocusChanged" }) throw e
        false
    }

    private fun Random.madValue(): Double = when (nextInt(6)) {
        0 -> 0.0
        1 -> nextDouble(-50.0, 300.0)
        2 -> nextDouble(-1e6, 1e6)
        3 -> 1e15 * (nextDouble() - 0.5)
        else -> nextDouble(0.0, 150.0)
    }

    private fun madCar(r: Random, now: Long) {
        val recorder = parts.recorder()
        when (r.nextInt(12)) {
            0 -> parts.state().setObd(listOf(ObdConnectionState.Disconnected, ObdConnectionState.Connecting("x"), ObdConnectionState.Initializing("x"), ObdConnectionState.Connected("robô"), ObdConnectionState.Error("falhou")).random(r))
            1 -> recorder.onSessionStarted(ObdSessionInfo("robô", null, "3", null, PidCatalog.pids.values.flatMap { d -> d.signals.map { it.id } }, 1, r.nextBoolean()))
            2 -> recorder.onDisconnected(now)
            3 -> recorder.onDtcs(now, DtcKind.entries.random(r), List(r.nextInt(5)) { "P0%03d".format(r.nextInt(1000)) })
            4 -> recorder.onFreezeFrame(FreezeFrame("P0171", FreezeFrame.PIDS.associateWith { r.madValue() }))
            5 -> recorder.onSignalsLost(CcdDecoder.sharedSignals)
            else -> {
                val ids = PidCatalog.pids.values.flatMap { d -> d.signals.map { it.id } } + CcdDecoder.signals.map { it.id } + PidCatalog.ADAPTER_VOLTAGE_ID
                recorder.onReadings(now, List(r.nextInt(1, 12)) { Reading(ids.random(r), r.madValue()) } + if (r.nextInt(3) > 0) listOf(Reading(PidCatalog.ID_RPM, 900.0)) else emptyList())
            }
        }
    }

    private fun describe(n: SemanticsNode) = (n.config.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text } ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")).orEmpty().take(40)

    @Test
    fun monkey() {
        // Frames follow the clock; otherwise a spinning wheel would keep the test at the same instant for ever.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val lost = AtomicReference<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> lost.compareAndSet(null, e) }
        shadowOf(app as Application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
        val now = System.currentTimeMillis()
        runBlocking {
            val item = parts.diary().state.first { it.items.isNotEmpty() }.items.first().item
            parts.diary().addService(ServiceEntity(itemId = item.id, t = now - 86_400_000L, km = 210_000.0, title = item.name, part = "filtro", cost = 320.0))
            parts.diary().addFueling(FuelingEntity(t = now - 86_400_000L * 3, km = 214_300.0, litres = 58.0, pricePerL = 6.29, fullTank = true))
        }
        var presses = 0
        val seen = HashSet<String>()
        try {
            hunt("screens") { r ->
                val trail = ArrayList<String>()
                RuntimeEnvironment.setQualifiers(sizes.random(r))
                RuntimeEnvironment.setFontScale(listOf(1f, 1f, 2f).random(r))
                var controller = Robolectric.buildActivity(MainActivity::class.java).setup()
                try {
                    live(300)
                    var time = System.currentTimeMillis()
                    repeat(150) {
                        time += r.nextLong(1, 4_000)
                        repeat(r.nextInt(4)) { madCar(r, time) }
                        val all = nodes()
                        for (n in all) for (t in n.config.getOrNull(SemanticsProperties.Text).orEmpty()) {
                            // What was typed may say anything.
                            if (texts.none { it.length > 2 && it.take(200).trim() in t.text }) assertNull("$trail: ${t.text}", nonsense.find(t.text))
                        }
                        val typing = all.filter { SemanticsActions.SetText in it.config && SemanticsProperties.Disabled !in it.config }
                        val pressing = all.filter { SemanticsActions.OnClick in it.config && SemanticsProperties.Disabled !in it.config }
                        when (r.nextInt(20)) {
                            0 -> { trail += "back"; controller.get().onBackPressedDispatcher.onBackPressed() }
                            1 -> { 
                                trail += "turn"
                                val saved = Bundle()
                                controller.pause().stop().saveInstanceState(saved).destroy()
                                RuntimeEnvironment.setQualifiers(sizes.random(r))
                                controller = Robolectric.buildActivity(MainActivity::class.java).setup(saved)
                            }
                            2 -> { trail += "away"; controller.pause().stop(); live(2_000); controller.start().resume() }
                            3, 4, 5 -> all.filter { SemanticsActions.ScrollBy in it.config }.randomOrNull(r)?.let { trail += "scroll"; it.config[SemanticsActions.ScrollBy].action?.invoke(0f, r.nextInt(-3_000, 3_000).toFloat()) }
                            6, 7, 8, 9 -> typing.randomOrNull(r)?.let { val t = texts.random(r); trail += "type ${t.take(12)}"; it.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(t)) }
                            10 -> all.filter { SemanticsActions.SetProgress in it.config }.randomOrNull(r)?.let { trail += "slide"; it.config[SemanticsActions.SetProgress].action?.invoke(r.nextDouble(-10.0, 500.0).toFloat()) }
                            11 -> all.filter { SemanticsActions.OnLongClick in it.config && SemanticsActions.SetText !in it.config }.randomOrNull(r)?.let { trail += "hold"; it.config[SemanticsActions.OnLongClick].action?.invoke() }
                            else -> pressing.randomOrNull(r)?.let {
                                trail += describe(it)
                                seen += describe(it)
                                presses++
                                it.config[SemanticsActions.OnClick].action?.invoke()
                            }
                        }
                        if (!live(r.nextLong(16, 700))) {
                            controller.pause().stop().destroy()
                            controller = Robolectric.buildActivity(MainActivity::class.java).setup()
                        }
                        if (r.nextInt(12) == 0) controller.get().window.decorView.let { v -> if (v.width > 0) v.draw(Canvas(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888))) }
                        lost.get()?.let { throw it }
                    }
                } catch (e: Throwable) {
                    throw AssertionError("after $trail", e)
                } finally {
                    controller.pause().stop().destroy()
                    parts.recorder().onDisconnected(System.currentTimeMillis())
                }
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        println("BOT screens: $presses presses on ${seen.size} different things")
        ShadowLog.getLogsForTag("TelemetryWriter").orEmpty().firstOrNull()?.let { throw AssertionError(it.msg, it.throwable) }
        assertTrue(presses > 100)
    }
}
