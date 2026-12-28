package com.example.agenticcar.protocol.ccd

import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.obd.SignalDef

/**
 * Reads the messages that the modules of the 1998 Cherokee send each other on the CCD bus: id, data, sum.
 *
 * The conversions come from the project's 02-rede-ccd document, gathered for several Chrysler cars.
 * None has been checked on the real car. Those marked there as to be confirmed keep signals of their own,
 * named "a confirmar", and are never written over a standard reading.
 */
object CcdDecoder {
    const val ID_OIL_PRESSURE = 0x4001
    const val ID_FUEL_LEVEL = 0x4002
    const val ID_CHARGE_TARGET = 0x4003
    const val ID_LIMP_FLAGS = 0x4004
    const val ID_SECOND_TEMP = 0x4005
    const val ID_INTAKE_AIR = 0x4006
    const val ID_BARO = 0x4007
    const val ID_BRAKE = 0x4008
    const val ID_AIR_CONDITIONING = 0x4009
    const val ID_INTAKE_AIR_54 = 0x400A
    const val ID_THROTTLE_VOLTS = 0x400B
    const val ID_CRUISE_SPEED = 0x400C
    const val ID_IDLE_TARGET = 0x400D
    const val ID_ODOMETER = 0x400E
    const val ID_TRIP_METER = 0x400F
    const val ID_FUEL_LITRES = 0x4010

    val signals = listOf(
        SignalDef(ID_OIL_PRESSURE, "ccd_oil_pressure", "Pressão do óleo pela rede do carro (a confirmar no carro)", "psi", 0.5, 1.0),
        SignalDef(ID_FUEL_LEVEL, "ccd_fuel_level", "Nível do tanque pela rede do carro (a confirmar no carro)", "%", 100.0 / 255, 1.0),
        SignalDef(ID_CHARGE_TARGET, "ccd_charge_target", "Tensão de carga pedida pelo módulo do motor", "V", 0.0625, 0.07),
        SignalDef(ID_LIMP_FLAGS, "ccd_limp_flags", "Modo de emergência (bits: 0 água, 1 acelerador, 2 tensão de carga, 3 carga, 6 ar da admissão, 7 ambiente; a confirmar)", "bitmask", 1.0),
        SignalDef(ID_SECOND_TEMP, "ccd_second_temp", "Segunda temperatura da mensagem 8C: ar ou bateria (a confirmar no carro)", "°C", 1.0),
        SignalDef(ID_INTAKE_AIR, "ccd_intake_air", "Ar de admissão pela rede do carro (a confirmar no carro)", "°C", 1.0),
        SignalDef(ID_BARO, "ccd_baro", "Pressão atmosférica pela rede do carro (a confirmar no carro)", "kPa", KPA, 0.5),
        SignalDef(ID_BRAKE, "ccd_brake", "Pedal do freio, 1 = pisado (a confirmar no carro)", "bool", 1.0),
        SignalDef(ID_AIR_CONDITIONING, "ccd_ac", "Ar-condicionado, 1 = ligado (a confirmar no carro)", "bool", 1.0),
        SignalDef(ID_INTAKE_AIR_54, "ccd_intake_air_54", "Ar de admissão pela mensagem 54 (a confirmar no carro)", "°C", 1.0),
        SignalDef(ID_THROTTLE_VOLTS, "ccd_throttle_volts", "Sensor da borboleta acima do repouso (a confirmar no carro)", "V", 0.0196, 0.02),
        SignalDef(ID_CRUISE_SPEED, "ccd_cruise_speed", "Velocidade marcada no piloto automático (a confirmar no carro)", "km/h", 0.1, 0.5),
        SignalDef(ID_IDLE_TARGET, "ccd_idle_target", "Marcha lenta pedida pelo módulo do motor (a confirmar no carro)", "rpm", 8.0),
        SignalDef(ID_ODOMETER, "ccd_odometer", "Hodômetro pela rede do carro (a confirmar no carro)", "km", 0.1),
        SignalDef(ID_TRIP_METER, "ccd_trip_meter", "Hodômetro parcial pela rede do carro (a confirmar no carro)", "km", 0.1),
        SignalDef(ID_FUEL_LITRES, "ccd_fuel_litres", "Combustível no tanque pela rede do carro (a confirmar no carro)", "L", 0.1, 0.5),
    )

    /** Pressure step of one count: 0.1217 inHg. */
    private const val KPA = 0.1217 * 3.38639
    private const val KM_PER_MILE = 1.609344
    private const val LITRES_PER_GALLON = 3.785412

    /** Whole length of the messages used here; a different one is not the message we know. */
    private val lengths = mapOf(
        0xE4 to 4, 0x24 to 4, 0xD4 to 4, 0x8C to 4, 0x0C to 6, 0xA4 to 4, 0x25 to 3, 0xEC to 4, 0x54 to 4,
        0x42 to 4, 0x95 to 4, 0xCC to 4, 0xCE to 6, 0xEE to 5,
    )

    val ids: Set<Int> get() = lengths.keys

    /** Standard signals that the network also carries, on top of its own [signals]. */
    val sharedSignals = setOf(
        PidCatalog.ID_RPM, PidCatalog.ID_INTAKE_MAP, PidCatalog.ID_SPEED, PidCatalog.ID_COOLANT, PidCatalog.ADAPTER_VOLTAGE_ID,
    )

    /** The last byte is the sum of all the others. */
    fun sumMatches(message: IntArray): Boolean =
        message.size >= 2 && message.dropLast(1).sum() and 0xFF == message.last()

    /** The readings in one whole message; empty when it is damaged, unknown or says nothing useful. */
    fun decode(message: IntArray): List<Reading> {
        if (message.isEmpty() || lengths[message[0]] != message.size || !sumMatches(message)) return emptyList()
        fun d(i: Int) = message[i].toDouble()
        fun joined(count: Int) = (1..count).fold(0L) { sum, i -> sum shl 8 or message[i].toLong() }.toDouble()
        fun bit(n: Int) = (message[1] shr n and 1).toDouble()
        return when (message[0]) {
            0xE4 -> listOf(Reading(PidCatalog.ID_RPM, d(1) * 32), Reading(PidCatalog.ID_INTAKE_MAP, d(2) * KPA))
            0x24 -> listOf(Reading(PidCatalog.ID_SPEED, d(2)))
            0xD4 -> listOf(Reading(PidCatalog.ADAPTER_VOLTAGE_ID, d(1) * 0.0625), Reading(ID_CHARGE_TARGET, d(2) * 0.0625))
            0x8C -> listOf(Reading(PidCatalog.ID_COOLANT, d(1) - 128), Reading(ID_SECOND_TEMP, d(2) - 128))
            // Its coolant and battery repeat 8C and D4, which are the better known ones.
            0x0C -> listOf(Reading(ID_OIL_PRESSURE, d(2) * 0.5), Reading(ID_INTAKE_AIR, d(4) - 64))
            0xA4 -> listOf(Reading(ID_BRAKE, bit(2)), Reading(ID_AIR_CONDITIONING, bit(3)))
            0x25 -> listOf(Reading(ID_FUEL_LEVEL, d(1) * 100 / 255))
            0xEC -> listOf(Reading(ID_LIMP_FLAGS, d(1)))
            0x54 -> if (message[1] == 0xFF && message[2] == 0xFF) emptyList() else {
                listOf(Reading(ID_BARO, d(1) * KPA), Reading(ID_INTAKE_AIR_54, d(2) - 128))
            }
            0x42 -> listOf(Reading(ID_THROTTLE_VOLTS, d(1) * 0.0196), Reading(ID_CRUISE_SPEED, d(2) * 0.5 * KM_PER_MILE))
            0x95 -> listOf(Reading(ID_FUEL_LITRES, d(2) * 0.125 * LITRES_PER_GALLON))
            0xCC -> if (message[2] == 0xFF) emptyList() else listOf(Reading(ID_IDLE_TARGET, d(2) * 8))
            0xCE -> listOf(Reading(ID_ODOMETER, joined(4) * 0.000125 * KM_PER_MILE))
            0xEE -> listOf(Reading(ID_TRIP_METER, joined(3) * 0.016 * KM_PER_MILE))
            else -> emptyList()
        }
    }
}

/**
 * Joins the two ways one board can see the same quantity. A standard OBD-II answer is finer and better
 * defined, so while it keeps arriving the bus copy of that signal is left out: two sources taking turns
 * would look like a value jumping up and down.
 */
class SourceMerger(private val freshMs: Long = 5_000) {
    private val answeredAt = HashMap<Int, Long>()

    fun fromObd(t: Long, readings: List<Reading>): List<Reading> {
        for (r in readings) answeredAt[r.signalId] = t
        return readings
    }

    fun fromBus(t: Long, readings: List<Reading>): List<Reading> = readings.filterNot { answered(t, it.signalId) }

    /** Whether the standard diagnosis has given this signal recently. */
    fun answered(t: Long, signalId: Int): Boolean = answeredAt[signalId]?.let { t - it <= freshMs } == true
}
