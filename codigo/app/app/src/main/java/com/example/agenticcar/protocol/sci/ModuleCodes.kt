package com.example.agenticcar.protocol.sci

import com.example.agenticcar.text.PerLanguage
import com.example.agenticcar.text.tr
import com.example.agenticcar.checkup.DtcInfo
import com.example.agenticcar.checkup.DtcTable
import com.example.agenticcar.protocol.sci.ModuleReading.Companion.hex

/**
 * Fault numbers of the engine module, after the list in the Chrysler Scanner project (GPL-3.0). Only those that
 * a 4.0 with the AW4 gearbox can have; the others stay as a number, because naming them would mislead.
 * The pairing with the standard codes was made here from the two descriptions.
 */
object ModuleCodes {

    /** Same fault as a standard code, which brings its explanation and checks. */
    private val standard: Map<Int, String> = mapOf(
        0x01 to "P0340", 0x02 to "P0601", 0x05 to "P1682", 0x06 to "P1594", 0x0A to "P1388", 0x0B to "P0622", 0x0F to "P1595",
        0x12 to "P0443", 0x13 to "P0203", 0x14 to "P0202", 0x15 to "P0201", 0x19 to "P0505", 0x1A to "P0122", 0x1B to "P0123",
        0x1E to "P0117", 0x1F to "P0118", 0x20 to "P0134", 0x21 to "P1281", 0x23 to "P0500", 0x24 to "P0107", 0x25 to "P0108",
        0x27 to "P1297", 0x28 to "P0320", 0x2B to "P0351", 0x2C to "P1389", 0x31 to "P1697", 0x39 to "P0112", 0x3A to "P0113",
        0x3D to "P0204", 0x3E to "P0132", 0x45 to "P0205", 0x46 to "P0206", 0x60 to "P1698", 0x65 to "P1282", 0x66 to "P0133",
        0x67 to "P0135", 0x69 to "P0141", 0x6A to "P0300", 0x6B to "P0301", 0x6C to "P0302", 0x6D to "P0303", 0x6E to "P0304",
        0x70 to "P0420", 0x71 to "P0441", 0x76 to "P0172", 0x77 to "P0171", 0x7E to "P0138", 0x80 to "P0125", 0x84 to "P0121",
        0x87 to "P1296", 0x89 to "P0700", 0x8A to "P1294", 0x95 to "P0462", 0x96 to "P0463", 0x97 to "P0460", 0x99 to "P1493",
        0x9A to "P1492", 0x9B to "P0131", 0x9C to "P0137", 0x9D to "P1391", 0xA0 to "P0442", 0xA1 to "P0455", 0xAE to "P0305",
        0xAF to "P0306", 0xB7 to "P1495", 0xB8 to "P1494", 0xBA to "P1398", 0xBB to "P1486", 0xCC to "P0133", 0xCD to "P0135",
        0xCE to "P0132", 0xCF to "P0131",
    )

    private val gearboxWiring get() = arrayOf(tr("Nível e estado do óleo do câmbio"), tr("Conector e fios do câmbio e do módulo dele"))

    private val own: Map<Int, DtcInfo> by PerLanguage { buildMap {
        fun code(id: Int, title: String, vararg checks: String) = put(id, DtcInfo(title, checks.toList()))
        code(0x10, tr("Circuito do relé do ar-condicionado"), tr("Relé do ar-condicionado: troque de lugar com outro igual para testar"), tr("Fusível e fios do relé"))
        code(0x72, tr("Interruptor de P e N do câmbio não muda de posição"), tr("Regulagem da alavanca"), tr("Conector e interruptor de P e N, no câmbio"))
        code(0x91, tr("Entrada falsa de ar com o motor da marcha lenta todo fechado"), tr("Mangueiras de vácuo"), tr("Junta do coletor de admissão"), tr("Base do corpo de borboleta"))
        code(0x92, tr("Alimentação de 5 V dos sensores baixa"), tr("Sensor em curto na linha de 5 V: desligue um por vez"), tr("Fios dos sensores"))
        code(0xC7, tr("Câmbio AW4: solenoide B não troca como devia"), *gearboxWiring, tr("Solenoide B"))
        code(0xCB, tr("Câmbio AW4: falha interna no módulo"), tr("Alimentação e aterramento do módulo do câmbio"), tr("Módulo do câmbio, com um especialista"))
        code(0xD3, tr("Câmbio AW4: solenoide B em curto com 12 V"), *gearboxWiring, tr("Solenoide B"))
        code(0xE0, tr("Sensor de temperatura da água com leitura incoerente"), tr("Nível do arrefecimento, com o motor frio"), tr("Conector do sensor"), tr("Válvula termostática"), tr("Sensor de temperatura da água"))
        code(0xEA, tr("Câmbio AW4: solenoide A ou C não funciona como devia"), *gearboxWiring, tr("Solenoides A e C"))
        code(0xEB, tr("Câmbio AW4: solenoide C em curto com o terra"), *gearboxWiring, tr("Solenoide C"))
        code(0xEC, tr("Câmbio AW4: solenoide C em curto com 12 V"), *gearboxWiring, tr("Solenoide C"))
        code(0xED, tr("Câmbio AW4: tensão de alimentação baixa"), tr("Bateria e alternador"), tr("Fusível e fios do módulo do câmbio"))
        code(0xEE, tr("Câmbio AW4: tensão de alimentação alta"), tr("Alternador e controle de carga"))
        code(0xEF, tr("O módulo do câmbio AW4 registrou uma falha própria"), *gearboxWiring, tr("Ler o módulo do câmbio com um aparelho que o acesse"))
    } }

    /** The standard code for the same fault, if there is one. */
    fun standardCode(id: Int): String? = standard[id]

    fun describe(id: Int): DtcInfo = standard[id]?.let(DtcTable::describe) ?: own[id] ?: DtcInfo(
        tr("Falha número {0}, sem explicação neste app", id.hex()), listOf(tr("Ler também os códigos comuns do OBD2"), tr("Mostrar o número ao Claude")),
    )

    val known: Set<Int> get() = standard.keys + own.keys
    val pairs: Collection<String> get() = standard.values
}
