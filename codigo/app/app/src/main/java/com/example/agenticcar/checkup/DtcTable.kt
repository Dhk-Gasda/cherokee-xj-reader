package com.example.agenticcar.checkup

import com.example.agenticcar.text.PerLanguage
import com.example.agenticcar.text.tr

/** What a trouble code says, and what to look at from the simplest and cheapest on. */
data class DtcInfo(
    val title: String,
    val checks: List<String>,
    /** The code points at the part or circuit itself; otherwise several faults set the same code. */
    val direct: Boolean = false,
)

/**
 * Codes likely on a 1998 Cherokee 4.0. The P1xxx meanings are Chrysler's; the same number means
 * something else on other makes. The checks are common practice, not the factory procedure.
 */
object DtcTable {

    /** Codes that only narrow the search down. */
    private val clues = buildSet {
        addAll("P0125 P0128 P1281 P0130 P0131 P0132 P0133 P0134 P0136 P0137 P0138 P0139 P0140 P0171 P0172 P0300 P0420 P0432".split(' '))
        addAll("P0440 P0441 P0442 P0455 P0456 P0505 P1294 P1297 P1391 P1398 P0700 P1594 P1682".split(' '))
        for (n in 1..6) add("P030$n")
    }

    private val wiring get() = tr("Conector e fios do sensor: folga, sujeira, fio partido ou encostado no escapamento")

    private val table: Map<String, DtcInfo> by PerLanguage { buildMap {
        fun code(codes: String, title: String, vararg checks: String) =
            codes.split(' ').forEach { put(it, DtcInfo(title, checks.toList(), direct = it !in clues)) }

        code("P0106 P0107 P0108", tr("Sensor de pressão do coletor (MAP)"), wiring, tr("Mangueira ou encaixe do sensor no coletor"), tr("Sensor MAP"))
        code("P1296", tr("Sensor MAP sem alimentação de 5 V"), wiring, tr("Outro sensor em curto na mesma linha de 5 V"))
        code("P1297", tr("MAP não muda da chave ligada para a partida"), tr("Mangueira ou encaixe do sensor no coletor"), wiring, tr("Sensor MAP"))
        code("P0112 P0113", tr("Sensor de temperatura do ar"), wiring, tr("Sensor de temperatura do ar"))
        code("P0117 P0118", tr("Sensor de temperatura da água"), tr("Nível do arrefecimento, com o motor frio"), wiring, tr("Sensor de temperatura da água"))
        code("P0121 P0122 P0123", tr("Sensor de posição da borboleta (TPS)"), wiring, tr("Cabo do acelerador e batente da borboleta"), tr("Sensor TPS"))
        code("P0125 P0128 P1281", tr("Motor demora demais para esquentar"), tr("Válvula termostática presa aberta"), tr("Nível do arrefecimento, com o motor frio"), tr("Sensor de temperatura da água"))
        code("P0130 P0131 P0132 P0133 P0134", tr("Sonda lambda antes do catalisador"), wiring, tr("Vazamento no escapamento antes da sonda"), tr("Sonda lambda dianteira"))
        code("P0135", tr("Aquecedor da sonda lambda dianteira"), tr("Fusível do aquecedor da sonda"), wiring, tr("Sonda lambda dianteira"))
        code("P0136 P0137 P0138 P0139 P0140", tr("Sonda lambda depois do catalisador"), wiring, tr("Vazamento no escapamento"), tr("Sonda lambda traseira"))
        code("P0141", tr("Aquecedor da sonda lambda traseira"), tr("Fusível do aquecedor da sonda"), wiring, tr("Sonda lambda traseira"))
        code("P0171", tr("Mistura pobre: falta combustível ou sobra ar"), tr("Entrada falsa de ar: mangueiras de vácuo e junta do coletor"), tr("Vazamento no escapamento antes da sonda"), tr("Filtro e pressão de combustível (manual: 49 psi, mais ou menos 5)"), tr("Sonda lambda dianteira"))
        code("P0172", tr("Mistura rica: sobra combustível"), tr("Filtro de ar"), tr("Purga do cânister presa aberta"), tr("Pressão de combustível alta"), tr("Bico injetor vazando"), tr("Sonda lambda dianteira"))
        for (n in 1..6) code("P020$n", tr("Circuito do bico injetor do cilindro {0}", n), tr("Conector e fios do bico {0}", n), tr("Bico injetor {0}", n))
        code("P0300", tr("Falha de combustão em vários cilindros"), tr("Se a luz da injeção piscar, alivie o pé e pare logo: isso estraga o catalisador"), tr("Velas, cabos, tampa e rotor do distribuidor"), tr("Entrada falsa de ar"), tr("Pressão de combustível"), tr("Compressão dos cilindros"))
        for (n in 1..6) code("P030$n", tr("Falha de combustão no cilindro {0}", n), tr("Se a luz da injeção piscar, alivie o pé e pare logo: isso estraga o catalisador"), tr("Vela e cabo: passe para outro cilindro e veja se o código acompanha"), tr("Tampa e rotor do distribuidor"), tr("Bico injetor {0}", n), tr("Compressão do cilindro {0}", n))
        code("P0320", tr("Sem sinal do sensor de rotação"), tr("Conector e fios do sensor de rotação, na capa do câmbio"), tr("Sensor de rotação (CKP)"))
        code("P0340", tr("Sem sinal do sensor de fase"), tr("Conector e fios do sensor, no distribuidor"), tr("Sensor de fase (CMP)"))
        code("P1391", tr("Sinal de rotação ou de fase some às vezes"), tr("Conectores e fios dos sensores de rotação e de fase"), tr("Sensor de rotação (CKP)"), tr("Sensor de fase (CMP)"))
        code("P1398", tr("O módulo não conseguiu aprender a referência para medir falhas de combustão"), tr("Sensor de rotação (CKP) e sua fixação"), tr("Dentes da cremalheira do volante"))
        code("P0351", tr("Circuito da bobina de ignição"), tr("Conector e fios da bobina"), tr("Bobina de ignição"))
        code("P0420 P0432", tr("Catalisador com baixa eficiência"), tr("Vazamento no escapamento"), tr("Sonda lambda traseira"), tr("Mistura rica ou falha de combustão, que estragam o catalisador"), tr("Catalisador"))
        code("P0440 P0441 P0442 P0443 P0455 P0456", tr("Sistema de vapores do tanque"), tr("Tampa do tanque: aperto e vedação"), tr("Mangueiras do cânister"), tr("Válvula de purga"))
        code("P1486 P1494 P1495", tr("Bomba de teste de vazamento dos vapores do tanque"), tr("Mangueiras do cânister dobradas ou soltas"), tr("Conector da bomba de teste"), tr("Bomba de teste de vazamento"))
        code("P0460 P0461 P0462 P0463", tr("Sensor de nível do tanque"), wiring, tr("Boia do tanque"))
        code("P0500", tr("Sensor de velocidade"), wiring, tr("Sensor de velocidade, na caixa de transferência ou no câmbio"))
        code("P0505", tr("Controle da marcha lenta"), tr("Corpo de borboleta e passagem do motor de passo sujos"), tr("Entrada falsa de ar"), tr("Motor de passo da marcha lenta (IAC)"))
        code("P1294", tr("Marcha lenta fora do valor pedido pelo módulo"), tr("Entrada falsa de ar"), tr("Corpo de borboleta e motor de passo sujos"), tr("Motor de passo da marcha lenta (IAC)"))
        code("P1282", tr("Circuito do relé da bomba de combustível"), tr("Relé da bomba: troque de lugar com outro igual para testar"), tr("Fusível e fios do relé"))
        code("P1388", tr("Circuito do relé de desligamento automático (ASD)"), tr("Relé ASD: troque de lugar com outro igual para testar"), tr("Fusível e fios do relé"))
        code("P1389", tr("Relé ASD acionado, mas sem tensão no módulo"), tr("Relé ASD e fusível"), tr("Fios entre o relé e o módulo"))
        code("P1491", tr("Circuito do relé da ventoinha elétrica"), tr("Relé e fusível da ventoinha"), tr("Conector e motor da ventoinha"))
        code("P1492 P1493", tr("Sensor de temperatura da bateria"), wiring, tr("Sensor sob a bandeja da bateria"))
        code("P0622", tr("Circuito de campo do alternador"), tr("Conector e fios do alternador"), tr("Correia de acessórios"), tr("Alternador"))
        code("P1594", tr("Tensão de carga alta demais"), tr("Conexões da bateria e do alternador"), tr("Fios do campo do alternador"), tr("Alternador"))
        code("P1682", tr("Tensão de carga baixa demais"), tr("Correia de acessórios"), tr("Polos da bateria e cabo do alternador"), tr("Alternador"))
        code("P0601 P1697", tr("Falha interna no módulo do motor"), tr("Alimentação e aterramento do módulo"), tr("Módulo do motor, com um especialista"))
        code("P1698", tr("Um módulo não recebe mensagens da rede do carro"), tr("Conectores do módulo do câmbio e do motor"), tr("Fios da rede de dados"))
        code("P0700", tr("O módulo do câmbio registrou uma falha própria"), tr("Ler o câmbio com um aparelho que acesse esse módulo"))
        code("P1595", tr("Circuito do piloto automático"), tr("Conector e fios do piloto automático"))
    } }

    fun describe(code: String): DtcInfo = table[code] ?: DtcInfo(
        when {
            code.startsWith("P1") -> tr("Código próprio da Chrysler, sem explicação neste app")
            else -> tr("Código sem explicação neste app")
        },
        listOf(tr("Procurar o código no manual de serviço da 98 ou perguntar ao Claude")),
    )

    val known: Set<String> get() = table.keys
}
