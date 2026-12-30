package com.example.agenticcar.protocol.obd

import com.example.agenticcar.text.tr
import com.example.agenticcar.protocol.ccd.CcdDecoder

/** How often a PID is polled. Fast-changing driver inputs get the bandwidth; constants are read rarely. */
enum class PollTier(val periodMillis: Long) {
    FAST(250L),
    MEDIUM(1_000L),
    SLOW(5_000L),
    STATIC(300_000L),
}

/**
 * One decoded quantity.
 *
 * [resolution] is the signal's native OBD step: values are stored as integers
 * `round(value / resolution)`, which is lossless for every linear PID.
 * [deadband] (same unit) suppresses storing changes no larger than it.
 */
data class SignalDef(
    val id: Int,
    val key: String,
    /** The name in Portuguese; {0} stands for [part]. */
    private val text: String,
    val unit: String,
    val resolution: Double,
    val deadband: Double = 0.0,
    /** Which of several equal parts this is, such as B1S1. */
    private val part: String = "",
) {
    val name: String get() = tr(text, part)
}

/** A Mode 01 PID: [dataBytes] after the PID byte, decoded into one value per entry of [signals]. */
class PidDef(
    val pid: Int,
    val dataBytes: Int,
    val tier: PollTier,
    val signals: List<SignalDef>,
    val decode: (IntArray) -> List<Double?>,
)

/**
 * SAE J1979 Mode 01 PID definitions.
 *
 * Signal ids: the PID itself for the primary value, `0x100 + pid` for a second
 * value packed in the same PID, [ADAPTER_VOLTAGE_ID] for `AT RV`, and
 * `RAW_ID_BASE + pid` for supported PIDs this catalog cannot decode.
 */
object PidCatalog {
    const val ADAPTER_VOLTAGE_ID = 0x1001
    const val RAW_ID_BASE = 0x2000

    // Well-known signal ids used by trip detection and analytics.
    const val ID_MIL = 0x01
    const val ID_DTC_COUNT = 0x101
    /** Self-test status, read by [Monitors]. */
    const val ID_MONITORS = 0x3011
    const val ID_ENGINE_LOAD = 0x04
    const val ID_COOLANT = 0x05
    const val ID_INTAKE_MAP = 0x0B
    const val ID_RPM = 0x0C
    const val ID_SPEED = 0x0D
    const val ID_TIMING_ADVANCE = 0x0E
    const val ID_INTAKE_AIR_TEMP = 0x0F
    const val ID_MAF = 0x10
    const val ID_THROTTLE = 0x11
    const val ID_MODULE_VOLTAGE = 0x42
    const val ID_FUEL_TYPE = 0x51
    const val ID_FUEL_RATE = 0x5E

    private const val PCT = 100.0 / 255.0
    private const val TRIM = 100.0 / 128.0
    private const val LAMBDA = 2.0 / 65536.0

    val adapterVoltage = SignalDef(
        ADAPTER_VOLTAGE_ID, "adapter_voltage", "Tensão da bateria na tomada OBD, medida pelo leitor", "V", 0.1, 0.1,
    )

    // Phone GPS, recorded alongside the ECU signals at ~1 Hz.
    const val ID_GPS_LATITUDE = 0x3001
    const val ID_GPS_LONGITUDE = 0x3002
    const val ID_GPS_ALTITUDE = 0x3003
    const val ID_GPS_SPEED = 0x3004
    const val ID_GPS_BEARING = 0x3005
    const val ID_GPS_ACCURACY = 0x3006
    const val ID_ROAD_GRADE = 0x3007

    val gpsSignals = listOf(
        // 1e-6 degrees is ~0.1 m; deltas between 1 Hz fixes stay small, so this costs ~2 bytes per fix.
        SignalDef(ID_GPS_LATITUDE, "gps_latitude", "Latitude do GPS", "°", 0.000001),
        SignalDef(ID_GPS_LONGITUDE, "gps_longitude", "Longitude do GPS", "°", 0.000001),
        SignalDef(ID_GPS_ALTITUDE, "gps_altitude", "Altitude em relação ao mar (GPS, ±5 a 15 m)", "m", 0.1, 1.0),
        SignalDef(ID_GPS_SPEED, "gps_speed", "Velocidade pelo GPS", "km/h", 0.1, 0.5),
        SignalDef(ID_GPS_BEARING, "gps_bearing", "Direção pelo GPS (0 = norte, sentido horário)", "°", 1.0, 3.0),
        SignalDef(ID_GPS_ACCURACY, "gps_accuracy", "Precisão horizontal do GPS (raio de 68 %)", "m", 1.0, 2.0),
        SignalDef(ID_ROAD_GRADE, "road_grade", "Inclinação da via, pela altitude do GPS suavizada em 100 m (+ = subida)", "%", 0.1, 0.3),
    )

    /** Computed by the app, never read from the car. */
    const val ID_FUEL_RATE_EST = 0x3010

    val derivedSignals = listOf(
        SignalDef(
            ID_FUEL_RATE_EST, "fuel_rate_est",
            "Consumo estimado, para carros sem sensor de fluxo de ar: usa pressão do coletor, temperatura do ar, " +
                "rotação, tamanho do motor e rendimento volumétrico suposto de 75 %. Não corrigido pelo posto",
            "L/h", 0.05, 0.1,
        ),
    )

    private val defs = ArrayList<PidDef>()

    init {
        multi(0x01, 4, PollTier.SLOW,
            SignalDef(ID_MIL, "mil_on", "Luz de injeção (MIL) acesa, 1 = acesa", "bool", 1.0),
            SignalDef(ID_DTC_COUNT, "dtc_count", "Quantidade de códigos de falha confirmados", "count", 1.0),
            SignalDef(ID_MONITORS, "monitor_status", "Autotestes do OBD-II (bytes B, C e D do PID 01, big-endian)", "bitmask", 1.0),
        ) { b -> listOf(if (b[0] and 0x80 != 0) 1.0 else 0.0, (b[0] and 0x7F).toDouble(), be(b, 1, 3).toDouble()) }
        multi(0x03, 2, PollTier.MEDIUM,
            SignalDef(0x03, "fuel_system_1_status", "Sistema de combustível 1 (1 malha aberta a frio, 2 malha fechada, 4 malha aberta por carga, 8 malha aberta por falha, 16 malha fechada com falha)", "code", 1.0),
            SignalDef(0x103, "fuel_system_2_status", "Sistema de combustível 2 (mesmos códigos)", "code", 1.0),
        ) { b -> listOf(b[0].toDouble(), b[1].toDouble()) }

        linear(0x04, 1, PollTier.FAST, "engine_load", "Carga calculada do motor", "%", PCT, deadband = 1.0)
        linear(0x05, 1, PollTier.MEDIUM, "coolant_temp", "Temperatura da água do motor", "°C", 1.0, -40.0)
        linear(0x06, 1, PollTier.MEDIUM, "stft_b1", "Ajuste curto de combustível, banco 1", "%", TRIM, -100.0, 1.5)
        linear(0x07, 1, PollTier.MEDIUM, "ltft_b1", "Ajuste longo de combustível, banco 1", "%", TRIM, -100.0)
        linear(0x08, 1, PollTier.MEDIUM, "stft_b2", "Ajuste curto de combustível, banco 2", "%", TRIM, -100.0, 1.5)
        linear(0x09, 1, PollTier.MEDIUM, "ltft_b2", "Ajuste longo de combustível, banco 2", "%", TRIM, -100.0)
        linear(0x0A, 1, PollTier.SLOW, "fuel_pressure", "Pressão de combustível (manométrica)", "kPa", 3.0)
        linear(0x0B, 1, PollTier.FAST, "intake_map", "Pressão absoluta do coletor de admissão", "kPa", 1.0)
        linear(0x0C, 2, PollTier.FAST, "rpm", "Rotação do motor", "rpm", 0.25, deadband = 20.0)
        linear(0x0D, 1, PollTier.FAST, "speed", "Velocidade do carro", "km/h", 1.0)
        linear(0x0E, 1, PollTier.FAST, "timing_advance", "Avanço da ignição, cilindro 1", "°", 0.5, -64.0, 1.0)
        linear(0x0F, 1, PollTier.MEDIUM, "intake_air_temp", "Temperatura do ar de admissão", "°C", 1.0, -40.0)
        linear(0x10, 2, PollTier.FAST, "maf", "Fluxo de massa de ar", "g/s", 0.01, deadband = 0.2)
        linear(0x11, 1, PollTier.FAST, "throttle_pos", "Posição absoluta da borboleta", "%", PCT, deadband = 0.8)
        linear(0x13, 1, PollTier.STATIC, "o2_sensors_present", "Sondas lambda presentes (máscara de bits, 2 bancos)", "bitmask", 1.0)
        linear(0x1C, 1, PollTier.STATIC, "obd_standard", "Padrão OBD do carro (código)", "code", 1.0)
        linear(0x1D, 1, PollTier.STATIC, "o2_sensors_present_4bank", "Sondas lambda presentes (máscara de bits, 4 bancos)", "bitmask", 1.0)
        linear(0x1F, 2, PollTier.SLOW, "run_time", "Tempo desde a partida", "s", 1.0, deadband = 4.0)
        linear(0x21, 2, PollTier.STATIC, "distance_with_mil", "Distância rodada com a luz de injeção acesa", "km", 1.0)
        linear(0x22, 2, PollTier.MEDIUM, "fuel_rail_pressure_rel", "Pressão da flauta em relação ao vácuo do coletor", "kPa", 0.079, deadband = 1.0)
        linear(0x23, 2, PollTier.MEDIUM, "fuel_rail_pressure", "Pressão da flauta (diesel ou injeção direta)", "kPa", 10.0, deadband = 100.0)
        linear(0x2C, 1, PollTier.MEDIUM, "commanded_egr", "EGR comandada", "%", PCT, deadband = 1.0)
        linear(0x2D, 1, PollTier.MEDIUM, "egr_error", "Erro da EGR", "%", TRIM, -100.0, 1.5)
        linear(0x2E, 1, PollTier.MEDIUM, "evap_purge", "Purga do cânister comandada", "%", PCT, deadband = 1.0)
        linear(0x2F, 1, PollTier.SLOW, "fuel_level", "Nível do tanque", "%", PCT, deadband = 1.0)
        linear(0x30, 1, PollTier.STATIC, "warmups_since_clear", "Aquecimentos desde a limpeza dos códigos", "count", 1.0)
        linear(0x31, 2, PollTier.STATIC, "distance_since_clear", "Distância desde a limpeza dos códigos", "km", 1.0)
        multi(0x32, 2, PollTier.SLOW,
            SignalDef(0x32, "evap_vapor_pressure", "Pressão de vapor do cânister", "Pa", 0.25, 5.0),
        ) { b -> listOf(((b[0] shl 8) or b[1]).toShort() / 4.0) }
        linear(0x33, 1, PollTier.SLOW, "baro_pressure", "Pressão atmosférica", "kPa", 1.0)
        listOf("b1s1", "b2s1", "b1s2", "b2s2").forEachIndexed { i, pos ->
            linear(0x3C + i, 2, PollTier.SLOW, "catalyst_temp_$pos", "Temperatura do catalisador {0}", "°C", 0.1, -40.0, 5.0, pos.uppercase())
        }
        linear(0x42, 2, PollTier.MEDIUM, "module_voltage", "Tensão no módulo do motor", "V", 0.001, deadband = 0.05)
        linear(0x43, 2, PollTier.FAST, "absolute_load", "Carga absoluta", "%", PCT, deadband = 2.0)
        linear(0x44, 2, PollTier.MEDIUM, "commanded_lambda", "Lambda comandado", "λ", LAMBDA, deadband = 0.005)
        linear(0x45, 1, PollTier.MEDIUM, "relative_throttle", "Posição relativa da borboleta", "%", PCT, deadband = 0.8)
        linear(0x46, 1, PollTier.SLOW, "ambient_temp", "Temperatura ambiente", "°C", 1.0, -40.0)
        linear(0x47, 1, PollTier.MEDIUM, "throttle_pos_b", "Posição absoluta da borboleta B", "%", PCT, deadband = 0.8)
        linear(0x48, 1, PollTier.MEDIUM, "throttle_pos_c", "Posição absoluta da borboleta C", "%", PCT, deadband = 0.8)
        linear(0x49, 1, PollTier.FAST, "accel_pedal_d", "Posição do acelerador D", "%", PCT, deadband = 0.8)
        linear(0x4A, 1, PollTier.FAST, "accel_pedal_e", "Posição do acelerador E", "%", PCT, deadband = 0.8)
        linear(0x4B, 1, PollTier.MEDIUM, "accel_pedal_f", "Posição do acelerador F", "%", PCT, deadband = 0.8)
        linear(0x4C, 1, PollTier.MEDIUM, "commanded_throttle", "Atuador da borboleta comandado", "%", PCT, deadband = 0.8)
        linear(0x4D, 2, PollTier.STATIC, "time_with_mil", "Tempo com a luz de injeção acesa", "min", 1.0)
        linear(0x4E, 2, PollTier.STATIC, "time_since_clear", "Tempo desde a limpeza dos códigos", "min", 1.0)
        linear(0x51, 1, PollTier.STATIC, "fuel_type", "Tipo de combustível (1 gasolina, 2 metanol, 3 etanol, 4 diesel, 5 GLP, 6 GNV, 8 elétrico, 9+ bicombustível ou híbrido)", "code", 1.0)
        linear(0x52, 1, PollTier.STATIC, "ethanol_pct", "Porcentagem de etanol", "%", PCT)
        linear(0x53, 2, PollTier.SLOW, "evap_abs_pressure", "Pressão absoluta de vapor do cânister", "kPa", 0.005, deadband = 0.05)
        linear(0x54, 2, PollTier.SLOW, "evap_pressure", "Pressão de vapor do cânister (faixa ampla)", "Pa", 1.0, -32767.0, 5.0)
        dualTrim(0x55, "stft_secondary_b1", "stft_secondary_b3", "Ajuste curto da sonda secundária", "banco 1", "banco 3")
        dualTrim(0x56, "ltft_secondary_b1", "ltft_secondary_b3", "Ajuste longo da sonda secundária", "banco 1", "banco 3")
        dualTrim(0x57, "stft_secondary_b2", "stft_secondary_b4", "Ajuste curto da sonda secundária", "banco 2", "banco 4")
        dualTrim(0x58, "ltft_secondary_b2", "ltft_secondary_b4", "Ajuste longo da sonda secundária", "banco 2", "banco 4")
        linear(0x59, 2, PollTier.MEDIUM, "fuel_rail_abs_pressure", "Pressão absoluta da flauta", "kPa", 10.0, deadband = 100.0)
        linear(0x5A, 1, PollTier.FAST, "relative_pedal", "Posição relativa do acelerador", "%", PCT, deadband = 0.8)
        linear(0x5B, 1, PollTier.SLOW, "hybrid_battery_pct", "Vida restante da bateria híbrida", "%", PCT)
        linear(0x5C, 1, PollTier.MEDIUM, "oil_temp", "Temperatura do óleo do motor", "°C", 1.0, -40.0)
        linear(0x5D, 2, PollTier.MEDIUM, "injection_timing", "Ponto de injeção", "°", 1.0 / 128.0, -210.0, 0.5)
        linear(0x5E, 2, PollTier.FAST, "fuel_rate", "Consumo do motor", "L/h", 0.05, deadband = 0.1)
        linear(0x5F, 1, PollTier.STATIC, "emission_standard", "Norma de emissões do carro (código)", "code", 1.0)
        linear(0x61, 1, PollTier.FAST, "driver_demand_torque", "Torque pedido pelo motorista", "%", 1.0, -125.0, 1.0)
        linear(0x62, 1, PollTier.FAST, "actual_torque", "Torque atual", "%", 1.0, -125.0, 1.0)
        linear(0x63, 2, PollTier.STATIC, "reference_torque", "Torque de referência", "Nm", 1.0)
        linear(0xA6, 4, PollTier.SLOW, "odometer", "Hodômetro", "km", 0.1)

        // O2 sensors: narrowband 0x14-0x1B, wideband voltage type 0x24-0x2B, wideband current type 0x34-0x3B.
        listOf("b1s1", "b1s2", "b1s3", "b1s4", "b2s1", "b2s2", "b2s3", "b2s4").forEachIndexed { i, pos ->
            val label = pos.uppercase()
            multi(0x14 + i, 2, PollTier.MEDIUM,
                SignalDef(0x14 + i, "o2_${pos}_voltage", "Tensão da sonda lambda {0}", "V", 0.005, 0.05, part = label),
                SignalDef(0x114 + i, "o2_${pos}_stft", "Ajuste curto da sonda lambda {0}", "%", TRIM, 1.5, part = label),
            ) { b -> listOf(b[0] * 0.005, if (b[1] == 0xFF) null else (b[1] - 128) * TRIM) }
            multi(0x24 + i, 4, PollTier.MEDIUM,
                SignalDef(0x24 + i, "o2_${pos}_lambda", "Lambda da sonda de banda larga {0}", "λ", LAMBDA, 0.005, part = label),
                SignalDef(0x124 + i, "o2_${pos}_wb_voltage", "Tensão da sonda de banda larga {0}", "V", 8.0 / 65536.0, 0.02, part = label),
            ) { b -> listOf(be(b, 0, 2) * LAMBDA, be(b, 2, 2) * 8.0 / 65536.0) }
            multi(0x34 + i, 4, PollTier.MEDIUM,
                SignalDef(0x34 + i, "o2_${pos}_lambda_c", "Lambda da sonda de banda larga {0} (por corrente)", "λ", LAMBDA, 0.005, part = label),
                SignalDef(0x134 + i, "o2_${pos}_current", "Corrente da sonda de banda larga {0}", "mA", 1.0 / 256.0, 0.05, part = label),
            ) { b -> listOf(be(b, 0, 2) * LAMBDA, be(b, 2, 2) / 256.0 - 128.0) }
        }
    }

    val pids: Map<Int, PidDef> = defs.associateBy { it.pid }
    private val signalsById: Map<Int, SignalDef> =
        (defs.flatMap { it.signals } + adapterVoltage + gpsSignals + derivedSignals + CcdDecoder.signals).associateBy { it.id }
    private val signalsByKey: Map<String, SignalDef> = signalsById.values.associateBy { it.key }

    /** Every decodable signal (ECU, adapter, GPS and derived), in id order. */
    val knownSignals: List<SignalDef> = signalsById.values.sortedBy { it.id }
    private val rawKey = Regex("pid_([0-9a-f]{2})_raw")

    fun signal(id: Int): SignalDef? =
        signalsById[id] ?: if (id in RAW_ID_BASE until RAW_ID_BASE + 0x100) rawSignal(id - RAW_ID_BASE) else null

    fun signal(key: String): SignalDef? =
        signalsByKey[key] ?: rawKey.matchEntire(key)?.let { rawSignal(it.groupValues[1].toInt(16)) }

    fun rawSignal(pid: Int) = SignalDef(
        RAW_ID_BASE + pid, "pid_%02x_raw".format(pid), "PID {0} do modo 01 (não decodificado, big-endian)", "raw", 1.0,
        part = "%02X".format(pid),
    )

    fun signalsOf(pid: Int): List<SignalDef> = pids[pid]?.signals ?: listOf(rawSignal(pid))

    /** Changes along the trip and has a known meaning: what goes in the CSV and in the charts. */
    fun inTripTable(signalId: Int): Boolean =
        signal(signalId) != null && tierOf(signalId) != PollTier.STATIC && (signalId < RAW_ID_BASE || signalId >= ID_GPS_LATITUDE)

    fun tierOf(signalId: Int): PollTier = when {
        signalId == ADAPTER_VOLTAGE_ID -> PollTier.MEDIUM
        signalId in ID_GPS_LATITUDE..ID_ROAD_GRADE -> PollTier.MEDIUM
        signalId == ID_FUEL_RATE_EST -> PollTier.FAST
        signalId in CcdDecoder.ID_OIL_PRESSURE..CcdDecoder.ID_FUEL_LITRES -> PollTier.MEDIUM
        signalId < 0x200 -> pids[signalId and 0xFF]?.tier ?: PollTier.SLOW
        else -> PollTier.SLOW
    }

    /** PIDs 00, 20, 40… only report which other PIDs are supported. */
    fun isBitmapPid(pid: Int) = pid % 0x20 == 0

    private fun be(b: IntArray, from: Int, count: Int): Long {
        var r = 0L
        for (i in from until from + count) r = (r shl 8) or b[i].toLong()
        return r
    }

    private fun linear(
        pid: Int,
        bytes: Int,
        tier: PollTier,
        key: String,
        name: String,
        unit: String,
        scale: Double,
        offset: Double = 0.0,
        deadband: Double = 0.0,
        part: String = "",
    ) {
        // resolution == scale, so the stored integer is exactly the raw ECU value.
        defs += PidDef(pid, bytes, tier, listOf(SignalDef(pid, key, name, unit, scale, deadband, part))) { b ->
            listOf(be(b, 0, bytes) * scale + offset)
        }
    }

    private fun multi(pid: Int, bytes: Int, tier: PollTier, vararg signals: SignalDef, decode: (IntArray) -> List<Double?>) {
        defs += PidDef(pid, bytes, tier, signals.toList(), decode)
    }

    private fun dualTrim(pid: Int, keyA: String, keyB: String, name: String, bankA: String, bankB: String) {
        multi(pid, 2, PollTier.MEDIUM,
            SignalDef(pid, keyA, "$name, $bankA", "%", TRIM, 1.5),
            SignalDef(0x100 + pid, keyB, "$name, $bankB", "%", TRIM, 1.5),
        ) { b -> listOf((b[0] - 128) * TRIM, (b[1] - 128) * TRIM) }
    }
}
