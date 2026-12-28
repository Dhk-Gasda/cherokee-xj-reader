package com.example.agenticcar.diary

import android.content.Context
import com.example.agenticcar.data.db.DiaryDao
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.OdometerEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.data.db.TripEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class ItemStatus(val item: MaintenanceItemEntity, val last: ServiceEntity?, val due: Due)

data class TripCostRow(val trip: TripEntity, val cost: FuelMath.TripCost?)

data class DiaryState(
    val loaded: Boolean = false,
    /** Most urgent first. */
    val items: List<ItemStatus> = emptyList(),
    /** Newest first, like every list here. */
    val services: List<ServiceEntity> = emptyList(),
    val fuelings: List<FuelingEntity> = emptyList(),
    val intervals: List<TankInterval> = emptyList(),
    val calibration: Calibration? = null,
    /** The last odometer reading typed in anywhere, and the estimate for now. */
    val lastReading: OdometerEntity? = null,
    val odometerKm: Double? = null,
    val trips: List<TripCostRow> = emptyList(),
)

/** The maintenance diary: what was done, what comes next, and what the driving costs. */
@Singleton
class DiaryRepository @Inject constructor(
    private val dao: DiaryDao,
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("diary", Context.MODE_PRIVATE)

    private val log = combine(dao.services(), dao.fuelings(), dao.odometer(), ::Triple)

    val state: Flow<DiaryState> =
        combine(dao.items(), log, dao.carTrips(), dao.recentTrips(TRIP_ROWS)) { items, (services, fuelings, readings), carTrips, recent ->
            build(items, services, fuelings, readings, carTrips, recent, LocalDate.now())
        }.onStart { seedOnce() }

    /** Suggestions without intervals: those must come from the car's service manual, not from this app. */
    private suspend fun seedOnce() {
        if (prefs.getBoolean(KEY_SEEDED, false)) return
        if (dao.itemCount() == 0) dao.insertItems(SUGGESTED_ITEMS.map { MaintenanceItemEntity(name = it) })
        prefs.edit().putBoolean(KEY_SEEDED, true).apply()
    }

    suspend fun addItem(name: String, intervalKm: Int?, intervalMonths: Int?) =
        dao.insertItems(listOf(MaintenanceItemEntity(name = name, intervalKm = intervalKm, intervalMonths = intervalMonths)))

    suspend fun updateItem(item: MaintenanceItemEntity) = dao.updateItem(item)

    /** Work already logged for the item stays in the history. */
    suspend fun deleteItem(item: MaintenanceItemEntity) = dao.deleteItem(item)

    suspend fun addService(service: ServiceEntity) = dao.insertService(service)

    suspend fun deleteService(service: ServiceEntity) = dao.deleteService(service)

    suspend fun addFueling(fueling: FuelingEntity) = dao.insertFueling(fueling)

    suspend fun deleteFueling(fueling: FuelingEntity) = dao.deleteFueling(fueling)

    suspend fun setOdometer(km: Double) = dao.insertOdometer(OdometerEntity(t = System.currentTimeMillis(), km = km))

    companion object {
        private const val KEY_SEEDED = "seeded"
        private const val TRIP_ROWS = 40

        val SUGGESTED_ITEMS = listOf(
            "Óleo do motor e filtro",
            "Filtro de ar",
            "Filtro de combustível",
            "Velas",
            "Cabos, tampa e rotor do distribuidor",
            "Fluido de arrefecimento",
            "Válvula termostática",
            "Correia de acessórios",
            "Óleo do câmbio",
            "Óleo da caixa de transferência (4x4)",
            "Óleo dos diferenciais",
            "Fluido de freio",
            "Freios",
            "Pneus",
            "Bateria",
        )

        fun TripEntity.toUse() = TripUse(t = id, km = distanceKm, fuelL = fuelUsedL)

        fun FuelingEntity.toFill() = Fill(t, km, litres, pricePerL, fullTank)

        /** Pure, so the whole diary can be tested without a database. */
        fun build(
            items: List<MaintenanceItemEntity>,
            services: List<ServiceEntity>,
            fuelings: List<FuelingEntity>,
            readings: List<OdometerEntity>,
            carTrips: List<TripEntity>,
            recentTrips: List<TripEntity>,
            today: LocalDate,
        ): DiaryState {
            val fills = fuelings.map { it.toFill() }
            val uses = carTrips.map { it.toUse() }
            val lastReading = (
                readings +
                    services.map { OdometerEntity(t = it.t, km = it.km) } +
                    fuelings.map { OdometerEntity(t = it.t, km = it.km) }
                ).maxWithOrNull(compareBy({ it.t }, { it.km }))
            val odometer = lastReading?.let { FuelMath.estimateOdometer(it.t, it.km, uses) }
            val intervals = FuelMath.intervals(fills)
            val calibration = FuelMath.calibration(intervals, uses)
            return DiaryState(
                loaded = true,
                items = items.map { item ->
                    val last = services.filter { it.itemId == item.id }.maxByOrNull { it.t }
                    ItemStatus(item, last, MaintenanceMath.due(item.intervalKm, item.intervalMonths, last?.km, last?.t, odometer, today))
                }.sortedBy { it.due.status },
                services = services,
                fuelings = fuelings,
                intervals = intervals.sortedByDescending { it.toT },
                calibration = calibration,
                lastReading = lastReading,
                odometerKm = odometer,
                trips = recentTrips.map { TripCostRow(it, FuelMath.tripCost(it.toUse(), fills, calibration)) },
            )
        }
    }
}
