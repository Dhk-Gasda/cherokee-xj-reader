package com.example.agenticcar.diary

import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.agenticcar.data.db.TripEntity
import com.example.agenticcar.data.recording.BlockCodec.Point
import com.example.agenticcar.protocol.mcp.TelemetryQueries
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.obd.PollTier
import com.example.agenticcar.service.board.RawBusLog
import com.example.agenticcar.ui.board.SignalStyle
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Writes CSV files that can be sent to Claude, or opened in a spreadsheet, from Android's share sheet. */
@Singleton
class CarExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val queries: TelemetryQueries,
    private val rawBusLog: RawBusLog,
) {
    /** One row per second with every changing signal, the GPS position included. */
    suspend fun trip(trip: TripEntity): Intent = withContext(Dispatchers.IO) {
        val end = queries.tripEndMs(trip)
        val ids = trip.signalIds.split(',').mapNotNull { it.toIntOrNull() }
            .filter { PidCatalog.tierOf(it) != PollTier.STATIC && it < PidCatalog.RAW_ID_BASE || it >= PidCatalog.ID_GPS_LATITUDE }
        val series = queries.series(trip.id, ids, 0, end + 1)
        val prefix = if (trip.simulated) tr("simulada") else tr("viagem")
        share("${prefix}_${local(trip.id, "yyyy-MM-dd_HHmm")}.csv") { out -> writeTrip(out, trip.id, end, series) }
    }

    suspend fun diary(state: DiaryState): Intent = withContext(Dispatchers.IO) {
        share(tr("diario") + "_${local(System.currentTimeMillis(), "yyyy-MM-dd")}.csv") { it.append(diaryCsv(state)) }
    }

    /** The last record of the car's network, or null when there is none. */
    suspend fun rawBus(): Intent? = withContext(Dispatchers.IO) {
        val file = rawBusLog.latest() ?: return@withContext null
        share(file.name) { out -> file.bufferedReader().use { it.copyTo(out) } }
    }

    private fun share(name: String, write: (Writer) -> Unit): Intent {
        val dir = File(context.cacheDir, "exports").apply {
            deleteRecursively()
            mkdirs()
        }
        val file = File(dir, name)
        file.bufferedWriter().use(write)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The chooser shows and forwards the grant only through the clip data.
        send.clipData = android.content.ClipData.newRawUri(name, uri)
        return Intent.createChooser(send, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        private fun local(t: Long, pattern: String): String =
            Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, Locale.ROOT))

        /** Decimal comma and semicolons; the first column is `hora`, as in the project's other files. */
        fun writeTrip(out: Appendable, tripId: Long, endMs: Int, series: Map<Int, List<Point>>) {
            val ids = series.filterValues { it.isNotEmpty() }.keys.sorted()
            val header = ids.map { id ->
                val unit = SignalStyle.unit(id)
                SignalStyle.label(id) + if (unit.isEmpty()) "" else " ($unit)"
            }
            out.append(Csv.row(listOf(tr("hora"), tr("segundo")) + header))
            val decimals = ids.map(SignalStyle::decimals)
            for (second in 0..endMs / 1_000) {
                val t = second * 1_000
                val values = ids.mapIndexed { i, id -> Csv.number(TelemetryQueries.valueAt(series.getValue(id), t)?.let { SignalStyle.shown(id, it) }, decimals[i]) }
                out.append(Csv.row(listOf(local(tripId + t, "HH:mm:ss"), second.toString()) + values))
            }
        }

        fun diaryCsv(state: DiaryState): String = buildString {
            append(Csv.row(listOf(tr("data"), tr("quilometragem ({0})", Units.name("km")), tr("tipo"), tr("serviço"), tr("peça ou produto"), tr("custo") + Units.currencyNote, if (Units.system == UnitSystem.IMPERIAL) tr("galões") else tr("litros"), tr("tanque cheio"), tr("observação"), tr("próxima ({0})", Units.name("km")), tr("próxima (data)"))))
            val dueByService = state.items.mapNotNull { s -> s.last?.let { it.id to s.due } }.toMap()
            val rows = state.services.map { s ->
                val due = dueByService[s.id]
                s.t to listOf(
                    local(s.t, "yyyy-MM-dd"), Csv.number(Units.shown(s.km, "km"), 0), tr("serviço"), tr(s.title), s.part.orEmpty(), Csv.number(s.cost, 2), "", "",
                    s.note.orEmpty(), Csv.number(due?.nextKm?.let { Units.shown(it, "km") }, 0), due?.nextDate?.toString().orEmpty(),
                )
            } + state.fuelings.map { f ->
                f.t to listOf(
                    local(f.t, "yyyy-MM-dd"), Csv.number(Units.shown(f.km, "km"), 0), tr("abastecimento"), "", "", Csv.number(f.litres * f.pricePerL, 2),
                    Csv.number(Units.shown(f.litres, "L"), 2), if (f.fullTank) tr("sim") else tr("não"), "", "", "",
                )
            }
            rows.sortedBy { it.first }.forEach { append(Csv.row(it.second)) }
        }
    }
}
