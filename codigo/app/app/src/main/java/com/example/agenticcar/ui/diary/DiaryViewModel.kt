package com.example.agenticcar.ui.diary

import com.example.agenticcar.text.tr
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.diary.CarExporter
import com.example.agenticcar.diary.DiaryRepository
import com.example.agenticcar.diary.DiaryState
import com.example.agenticcar.diary.TripCostRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DiaryViewModel @Inject constructor(
    private val diary: DiaryRepository,
    private val exporter: CarExporter,
) : ViewModel() {

    val state: StateFlow<DiaryState> = diary.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiaryState())

    fun setOdometer(km: Double) = launch { diary.setOdometer(km) }

    fun addService(service: ServiceEntity) = launch { diary.addService(service) }

    fun deleteService(service: ServiceEntity) = launch { diary.deleteService(service) }

    fun addFueling(fueling: FuelingEntity) = launch { diary.addFueling(fueling) }

    fun deleteFueling(fueling: FuelingEntity) = launch { diary.deleteFueling(fueling) }

    fun saveItem(existing: MaintenanceItemEntity?, name: String, km: Int?, months: Int?) = launch {
        if (existing == null) diary.addItem(name, km, months)
        else diary.updateItem(existing.copy(name = name, intervalKm = km, intervalMonths = months))
    }

    fun deleteItem(item: MaintenanceItemEntity) = launch { diary.deleteItem(item) }

    fun shareTrip(context: Context, row: TripCostRow) = share(context) { exporter.trip(row.trip) }

    fun shareDiary(context: Context) = share(context) { exporter.diary(state.value) }

    private fun share(context: Context, build: suspend () -> android.content.Intent) = launch {
        try {
            context.startActivity(build())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("DiaryViewModel", "Export failed", e)
            Toast.makeText(context, tr("Não consegui gerar o arquivo: {0}", e.message), Toast.LENGTH_LONG).show()
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
