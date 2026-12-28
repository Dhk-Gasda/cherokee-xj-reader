package com.example.agenticcar.revisao

import com.example.agenticcar.alerts.AlertEngine
import com.example.agenticcar.alerts.AlertKind
import com.example.agenticcar.alerts.AlertLevel
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.obd.PidCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Independent review. Each test states what the driver needs; one that fails today proves a defect. */
class RevisaoAlarmesTest {
    private val engine = AlertEngine()
    private var now = 1_000_000L

    private fun drive(seconds: Int, coolant: Double? = 98.0, volts: Double? = 14.1, rpm: Double? = 750.0, speed: Double = 0.0) = repeat(seconds) {
        now += 1_000
        engine.onReadings(now, listOfNotNull(
            rpm?.let { Reading(PidCatalog.ID_RPM, it) }, Reading(PidCatalog.ID_SPEED, speed),
            volts?.let { Reading(PidCatalog.ADAPTER_VOLTAGE_ID, it) }, coolant?.let { Reading(PidCatalog.ID_COOLANT, it) },
        ))
    }
    private fun quiet(seconds: Int) = repeat(seconds) { now += 1_000; engine.tick(now) }
    private fun sounding() = engine.audible(now)

    @Test fun controle_perdaAndandoAvisa() {
        engine.onConnected(now); drive(60, speed = 60.0, rpm = 1_800.0); engine.onLinkLost(now); quiet(5)
        assertEquals(AlertKind.CONNECTION_LOST, sounding()?.kind)
    }

    @Test fun a1_superaquecendoParado_ligacaoCai_alarmeNaoPodeSumir() {
        engine.onConnected(now); drive(60); drive(5, coolant = 118.0)
        assertEquals(AlertLevel.CRITICAL, sounding()?.level)
        engine.onLinkLost(now); quiet(1)
        assertNotNull("alarme sumiu com a água em 118 °C na última leitura", sounding())
    }

    @Test fun a2_ligacaoCaiNoSemaforo_precisaAvisar() {
        engine.onConnected(now); drive(120); engine.onLinkLost(now); quiet(600)
        assertNotNull("10 minutos sem leitor e nenhum aviso", sounding())
    }

    @Test fun a3_semRotacao_aguaNuncaLida_precisaAvisar() {
        engine.onConnected(now); drive(300, coolant = null, rpm = null, speed = 60.0)
        assertNotNull("5 min a 60 km/h sem água nem rotação", sounding())
    }

    @Test fun a4_relogioDoCelularVoltaUmaHora_faltaDeLeituraAvisa() {
        engine.onConnected(now); drive(60, speed = 60.0, rpm = 1_800.0)
        now -= 3_600_000
        drive(120, coolant = null, speed = 60.0, rpm = 1_800.0)
        assertNotNull("2 min sem leitura da água depois de o relógio voltar", sounding())
    }

    @Test fun controle_faltaDeLeituraAvisaSemMexerNoRelogio() {
        engine.onConnected(now); drive(60, speed = 60.0, rpm = 1_800.0)
        drive(120, coolant = null, speed = 60.0, rpm = 1_800.0)
        assertEquals(AlertKind.COOLANT_LOST, sounding()?.kind)
    }

    @Test fun a5_silenciado_eContinuaSubindo_tocaDeNovo() {
        engine.onConnected(now); drive(60); drive(5, coolant = 116.0); engine.silence(now); drive(60, coolant = 128.0)
        assertNotNull("silenciado em 116 °C, agora 128 °C", sounding())
    }

    @Test fun a6_sensorAberto_menos40_comMotorQuente_naoPassaPorFrio() {
        engine.onConnected(now); drive(600, coolant = 98.0); drive(120, coolant = -40.0)
        assertNotNull("água -40 °C por 2 min com motor ligado", sounding())
    }

    @Test fun a7_tensaoParaDeChegar_naoContaComoBoa() {
        engine.onConnected(now); drive(60); drive(600, volts = null)
        assertNotNull("10 min sem leitura de tensão com motor ligado", sounding())
    }

    @Test fun controle_naoTocaEmViagemNormal() {
        engine.onConnected(now); drive(3_600, speed = 60.0, rpm = 1_800.0)
        assertTrue(engine.active.isEmpty())
    }
}
