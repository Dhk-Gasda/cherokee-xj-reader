package com.example.agenticcar.ui.checkup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.agenticcar.checkup.BandStats
import com.example.agenticcar.checkup.Comparison
import com.example.agenticcar.checkup.ComparisonReport
import com.example.agenticcar.checkup.Trend
import com.example.agenticcar.checkup.TripComparison
import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr

/** What changed between two trips: the answer first, then the next suspect, then the figures behind it. */
@Composable
internal fun ComparisonView(comparison: TripComparison) {
    val r = comparison.report
    val type = MaterialTheme.typography
    Text(r.verdict.label, style = type.headlineSmall)
    Text(tr("Antes: {0}", comparison.before.title()) + "\n" + tr("Depois: {0}", comparison.after.title()), style = type.bodyMedium)
    r.suspect?.let { suspect ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Próximo suspeito") + if (suspect.direct) tr(" · medido direto") else tr(" · pista"), style = type.labelLarge)
                Text(suspect.title, style = type.titleMedium)
                Text(suspect.evidence, style = type.bodyMedium)
                Text(tr("Teste barato antes de trocar peça"), style = type.labelLarge)
                Text(r.test.orEmpty(), style = type.bodyMedium)
            }
        }
    }
    if (r.gone.isNotEmpty()) ListCard(tr("O que sumiu"), r.gone.map { it.title })
    for ((trend, title) in listOf(Trend.BETTER to tr("Melhorou"), Trend.WORSE to tr("Piorou"))) {
        val list = r.changes.filter { it.trend == trend }
        if (list.isNotEmpty()) ListCard(title, list.map { "${it.title}. ${it.evidence}" })
    }
    if (r.bands.isNotEmpty()) BandCard(r)
    ListCard(tr("O que ainda falta"), r.remaining)
    if (r.notes.isNotEmpty()) ListCard(tr("Cuidado ao comparar"), r.notes)
    val same = r.changes.filter { it.trend == Trend.SAME }
    if (same.isNotEmpty()) ListCard(tr("Sem mudança clara"), same.map { "${it.title}. ${it.evidence}" })
    Text(
        tr("São suspeitas para conferir, não um diagnóstico. “Pista” quer dizer que outras causas dão o mesmo sinal."),
        style = type.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun BandCard(r: ComparisonReport) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Com o pé embaixo, por rotação"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("Antes → depois. Valor do meio de cada faixa, com o motor quente: {0} s antes, {1} s depois.", r.secondsBefore, r.secondsAfter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BandRow(listOf("rpm", tr("Coletor") + "\n" + Units.name("kPa"), tr("Sonda") + "\nV", tr("Avanço") + "\n°"), header = true)
            r.bands.forEach { b ->
                fun pair(unit: String, decimals: Int, value: (BandStats) -> Double?) =
                    Comparison.share(b.before?.let(value), unit, decimals) + " → " + Comparison.share(b.after?.let(value), unit, decimals)
                BandRow(listOf(Comparison.rpm(b), pair("kPa", 0) { it.mapKpa }, pair("V", 2) { it.oxygenV }, pair("°", 0) { it.timingDeg }), header = false)
            }
        }
    }
}

@Composable
private fun BandRow(cells: List<String>, header: Boolean) {
    Row(Modifier.fillMaxWidth()) {
        cells.forEachIndexed { i, cell ->
            Text(
                cell,
                Modifier.weight(if (i == 2) 1.25f else 1f),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
            )
        }
    }
}
