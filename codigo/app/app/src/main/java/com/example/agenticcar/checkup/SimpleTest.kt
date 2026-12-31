package com.example.agenticcar.checkup

import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr

/**
 * One cheap test that tells whether a suspect is the cause, before any part is replaced. They are common
 * workshop practice, written for the untouched 4.0, and none was tried on this car yet.
 */
object SimpleTest {
    private const val VACUUM = "Motor quente em marcha lenta: aperte com alicate de ponta protegida, uma por vez, as mangueiras de vácuo. Se a rotação mudar ou o chiado parar, a entrada de ar está ali. Fique longe da correia e da hélice."
    private const val FUEL = "Medir a pressão na flauta dos bicos com um manômetro, parado e depois acelerando. O manual pede 49 psi, mais ou menos 5, e ela não pode cair com carga. Motor frio e sem faísca por perto ao ligar o manômetro."
    private const val THROTTLE = "Chave ligada e motor desligado: aperte o pedal devagar até o fim, olhando a borboleta na tela. Ela deve subir sem saltos e sem voltar a zero."
    private const val PRESSURE = "Chave ligada e motor desligado: a pressão do coletor na tela deve marcar a do ar de fora, perto de {0} ao nível do mar. Se não marcar, o defeito é do sensor ou dos fios."
    private const val IDLE_VALVE = "Limpar o corpo de borboleta e a passagem do motor de passo com spray próprio, com o motor desligado e frio, e ouvir de novo a marcha lenta."
    private const val CHARGE = "Medir com multímetro, motor ligado e faróis acesos: primeiro nos polos da bateria, depois na saída do alternador. Mais de 0,3 V de diferença aponta cabo ou aperto, não o alternador."
    private const val SENSOR = "Motor quente a umas 2.000 rpm: a tensão da sonda na tela deve subir e descer sem parar, entre perto de 0,1 e 0,9 V. Se ficar parada, veja antes o conector e furos no escapamento."
    private const val FAN = "Parado e com o motor quente, ligue o ar-condicionado: a ventoinha elétrica deve ligar junto. Se não ligar, troque o relé por outro igual da caixa e teste de novo."
    private const val THERMOSTAT = "Na partida a frio, sinta a mangueira de cima do radiador, longe da hélice: se ela esquenta logo nos primeiros minutos, a válvula termostática está presa aberta."
    private const val WIGGLE = "Motor ligado e carro parado no P, com o freio puxado: mexa de leve no conector e nos fios do sensor. Se o motor falhar ou a rotação sumir na tela, o defeito está ali."
    private const val SPARK = "No escuro, com o motor ligado e sem encostar em nada, procure faíscas nos cabos de vela e na tampa do distribuidor."
    private const val BACK_PRESSURE = "Vacuômetro no coletor: parado, o ponteiro deve ficar firme entre 17 e 21 polegadas. Segure 2.500 rpm: se ele for caindo aos poucos, o escapamento está entupido."
    private const val BOOST = "Ligar um relógio de pressão ao coletor e comparar com o que aparece na tela, antes de mexer no turbo."
    private const val HOSES = "Com o motor desligado e frio, conferir o aperto das mangueiras do turbo ao motor e procurar óleo ou furo nelas."
    private const val TYRES = "Medir uma volta completa do pneu no chão, em metros, e comparar com a da medida original. Uma diferença parecida com a do GPS explica tudo."
    private const val CAP = "Trocar a tampa do tanque, ou limpar e apertar a dela, e rodar uns dias antes de trocar qualquer peça."
    private const val PEDAL = "Motor desligado: alguém pisa no pedal até o fim e você olha se a borboleta abre toda. Depois ponha um filtro de ar novo e grave outra viagem."

    /** By the title of the finding, as written in Portuguese. */
    private val byTitle = mapOf(
        "Mistura pobre em marcha lenta" to VACUUM,
        "Mistura pobre com o carro andando" to FUEL,
        "Mistura pobre" to VACUUM,
        "Mistura rica" to FUEL,
        "Sonda marcando mistura pobre com o pé embaixo" to FUEL,
        "Sonda lambda dianteira parada" to SENSOR,
        "Motor esquentando demais" to FAN,
        "Água mais quente que no motor original" to FAN,
        "Motor não chega à temperatura normal" to THERMOSTAT,
        "Rotação caiu a zero com o carro andando" to WIGGLE,
        "Alternador carregando pouco" to CHARGE,
        "Tensão de carga alta demais" to CHARGE,
        "Alternador não chega à tensão pedida" to CHARGE,
        "Marcha lenta alta" to VACUUM,
        "Marcha lenta baixa" to IDLE_VALVE,
        "Marcha lenta oscilando" to VACUUM,
        "Pressão do coletor baixa demais em marcha lenta" to PRESSURE,
        "Vácuo baixo em marcha lenta" to BACK_PRESSURE,
        "Sensor de posição da borboleta fora do normal" to THROTTLE,
        "Tensão mínima do sensor da borboleta fora do normal" to THROTTLE,
        "Pressão de turbo alta para o motor original" to BOOST,
        "Ar de admissão quente demais" to HOSES,
        "Velocidade diferente do GPS" to TYRES,
        "Pouco ar no motor com o pé embaixo" to PEDAL,
    )

    private val byCode: Map<String, String> = buildMap {
        fun all(codes: String, test: String) = codes.split(' ').forEach { put(it, test) }
        all("P0106 P0107 P0108 P1296 P1297", PRESSURE)
        all("P0121 P0122 P0123", THROTTLE)
        all("P0125 P0128 P1281", THERMOSTAT)
        all("P0130 P0131 P0132 P0133 P0134", SENSOR)
        all("P0171", VACUUM)
        all("P0172", FUEL)
        all("P0300 P0301 P0302 P0303 P0304 P0305 P0306 P0351", SPARK)
        all("P0320 P0340 P1391", WIGGLE)
        all("P0440 P0441 P0442 P0455 P0456", CAP)
        all("P0505 P1294", IDLE_VALVE)
        all("P0622 P1594 P1595 P1682", CHARGE)
    }

    val texts: List<String> get() = (byTitle.values + byCode.values).distinct()
    val titles: Set<String> get() = byTitle.keys

    /** The test for [finding]; without one of its own, the first and cheapest thing on its list. */
    fun of(finding: Finding): String {
        val own = byCode[finding.title.substringBefore(':')] ?: byTitle.entries.firstOrNull { tr(it.key) == finding.title }?.value
        return own?.let { tr(it, Units.text(100.0, "kPa")) } ?: finding.checks.firstOrNull()?.let { tr("Comece pelo mais simples da lista: {0}.", it) }.orEmpty()
    }
}
