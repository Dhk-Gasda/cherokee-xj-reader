package com.example.agenticcar.protocol.mcp

import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import android.content.Context
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.checkup.CannotCompare
import com.example.agenticcar.checkup.CheckupService
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.data.TelemetryState
import com.example.agenticcar.data.db.EventEntity
import com.example.agenticcar.data.db.SignalStatsRow
import com.example.agenticcar.data.db.TelemetryDao
import com.example.agenticcar.data.db.TelemetryDatabase
import com.example.agenticcar.data.db.TripEntity
import com.example.agenticcar.data.location.GradeEstimator
import com.example.agenticcar.data.recording.BlockCodec
import com.example.agenticcar.data.recording.DtcKind
import com.example.agenticcar.diary.DiaryRepository
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.obd.SignalDef
import dagger.hilt.android.qualifiers.ApplicationContext
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/** Builds the MCP [Server] and registers the read-only telemetry tools. */
@Singleton
class ObdMcpTools @Inject constructor(
    private val dao: TelemetryDao,
    private val queries: TelemetryQueries,
    private val state: TelemetryState,
    private val diary: DiaryRepository,
    private val checkup: CheckupService,
    private val vehicle: VehicleSettings,
    @ApplicationContext private val context: Context,
) {
    fun createServer(): Server {
        val server = Server(
            serverInfo = Implementation(name = "cherokee-xj", version = "1.2.0"),
            options = ServerOptions(
                capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false)),
            ),
            instructionsProvider = { instructions() },
        )

        server.addTool(
            name = "get_vehicle_info",
            description = "Vehicle identity and capabilities: VIN, OBD protocol, adapter, and every signal the ECU supports " +
                "(key, name, unit, polling tier). Call this first to learn which signal keys exist.",
        ) { _ -> tool { vehicleInfo() } }

        server.addTool(
            name = "get_latest_metrics",
            description = "Live snapshot while the car is connected: every current signal value, trip status and recorder stats.",
        ) { _ -> tool { latestMetrics() } }

        server.addTool(
            name = "list_trips",
            description = "Recorded trips (engine-on sessions), newest first, with distance, duration, fuel used and " +
                "economy, max speed/RPM/coolant, idle share and moving average speed.",
            inputSchema = schema(required = emptyList()) {
                number("limit", "Max trips to return (default 20).")
            },
        ) { request -> tool { listTrips(request.arguments.int("limit") ?: 20) } }

        server.addTool(
            name = "get_trip_summary",
            description = "Full summary of one trip: min/max/mean of every recorded signal, trip metrics, event counts and " +
                "derived insights (time in speed and RPM bands, warm-up time, charging and resting voltage). Defaults to " +
                "the latest trip. Alternatively pass start_timestamp/end_timestamp (epoch ms) for per-signal stats over " +
                "any window, which may span trips.",
            inputSchema = schema(required = emptyList()) {
                number("trip_id", "Trip id from list_trips (epoch ms of trip start). Defaults to the latest trip.")
                number("start_timestamp", "Window start, epoch milliseconds (window mode).")
                number("end_timestamp", "Window end, epoch milliseconds. Defaults to now.")
            },
        ) { request ->
            tool {
                val args = request.arguments
                val start = args.long("start_timestamp")
                if (start != null) windowSummary(start, args.long("end_timestamp") ?: System.currentTimeMillis())
                else tripSummary(args.long("trip_id"))
            }
        }

        server.addTool(
            name = "get_signal_series",
            description = "Time series of chosen signals for one trip, resampled into equal buckets on a shared time axis " +
                "(seconds from trip start). Use small max_points for overviews and a narrow from_s/to_s window to zoom in. " +
                "Values are bucket means (or min/max via stat); null means no data.",
            inputSchema = schema(required = listOf("signals")) {
                stringArray("signals", "Signal keys, e.g. [\"rpm\",\"speed\",\"stft_b1\"]. See get_vehicle_info.")
                number("trip_id", "Trip id. Defaults to the latest trip.")
                number("from_s", "Window start, seconds from trip start (default 0).")
                number("to_s", "Window end, seconds from trip start (default trip end).")
                number("max_points", "Buckets to return, 2-1000 (default 120).")
                enumString("stat", "Aggregate per bucket (default mean).", listOf("mean", "min", "max"))
            },
        ) { request -> tool { signalSeries(request.arguments) } }

        server.addTool(
            name = "get_route",
            description = "GPS track of a trip, resampled to at most max_points: rows of [t_s, latitude, longitude, " +
                "altitude_m, gps_speed_kmh, road_grade_pct] plus GPS distance, bounding box and altitude range. " +
                "Use it to map the route or relate engine behaviour to hills (combine with get_signal_series).",
            inputSchema = schema(required = emptyList()) {
                number("trip_id", "Trip id. Defaults to the latest trip.")
                number("max_points", "Track points to return, 2-2000 (default 300).")
            },
        ) { request -> tool { route(request.arguments.long("trip_id"), request.arguments.int("max_points") ?: 300) } }

        server.addTool(
            name = "get_events",
            description = "Detected events, newest first: HARSH_BRAKING, HARSH_ACCELERATION (value = km/h per second), " +
                "OVER_REV, OVERHEAT, LOW_CHARGING_VOLTAGE, MIL_ON/MIL_OFF, DTC_STORED/PENDING/PERMANENT/CLEARED (code = DTC).",
            inputSchema = schema(required = emptyList()) {
                number("trip_id", "Only events of this trip.")
                string("type", "Only this event type.")
                number("limit", "Max events (default 50).")
            },
        ) { request ->
            tool {
                val args = request.arguments
                events(args.long("trip_id"), args.string("type"), args.int("limit") ?: 50)
            }
        }

        server.addTool(
            name = "get_diagnostics",
            description = "Engine health: stored, pending and permanent trouble codes, check-engine light, DTC count, " +
                "distance/time with MIL on and since codes were cleared. Live when connected, otherwise from history.",
        ) { _ -> tool { diagnostics() } }

        server.addTool(
            name = "get_storage_stats",
            description = "Database size and compression: trips, readings received vs samples stored, bytes per reading.",
        ) { _ -> tool { storageStats() } }

        server.addTool(
            name = "get_checkup",
            description = "The app's own check-up of one trip, in the language chosen in the app: possible faults with evidence and what to check first, " +
                "averages per driving situation, what looked fine and what could not be judged. General limits, not factory ones.",
            inputSchema = schema(required = emptyList()) {
                number("trip_id", "Trip id. Defaults to the latest trip.")
            },
        ) { request -> tool { checkup(request.arguments.long("trip_id")) } }

        server.addTool(
            name = "get_comparison",
            description = "Before and after a repair: sets two trips side by side with the pedal down, by rpm band (medians, warm engine), plus idle, " +
                "fuel trims, voltage and coolant. Says what got better or worse, which faults are gone, the next suspect, one cheap test for it and " +
                "what is still missing. The older trip is taken as the one before.",
            inputSchema = schema(required = listOf("before_trip_id", "after_trip_id")) {
                number("before_trip_id", "Trip made before the repair, from list_trips.")
                number("after_trip_id", "Trip made after it.")
            },
        ) { request -> tool { comparison(request.arguments.long("before_trip_id"), request.arguments.long("after_trip_id")) } }

        server.addTool(
            name = "get_diary",
            description = "Maintenance diary: odometer (last reading and estimate), each maintenance item with its interval and what " +
                "is due, services done, fuelings, km/L measured at the pump, and the estimated cost of recent trips, in the money of `currency`.",
        ) { _ -> tool { diary() } }

        return server
    }

    // region Tools

    private suspend fun vehicleInfo(): JsonObject {
        val rs = state.recorder.value
        val latest = dao.recentTrips(1).firstOrNull()
        val signalIds = if (rs.sessionActive) state.liveSignals.value.keys.sorted() else latest?.signalIdList().orEmpty()
        return buildJsonObject {
            val car = vehicle.profile.value
            putJsonObject("car") {
                put("name", car.name)
                put("year", car.year)
                put("engine_l", car.displacementL)
                put("engine_now", car.engine.label)
                put("manifold_sensor_reads_boost", car.engine.boostSensor)
                put("owner_notes", car.notes)
            }
            put("source", if (rs.sessionActive) "live" else "last_trip")
            put("vin", if (rs.sessionActive) rs.vin else latest?.vin)
            put("obd_protocol", if (rs.sessionActive) rs.protocol else latest?.protocol)
            put("adapter", rs.adapterVersion ?: latest?.adapter)
            put("pids_per_request", if (rs.sessionActive) rs.batchSize else latest?.pidsPerRequest)
            put("fuel_type", lastValue(PidCatalog.ID_FUEL_TYPE)?.let(::fuelTypeName))
            putJsonArray("signals") {
                signalIds.mapNotNull(PidCatalog::signal).forEach { def ->
                    addJsonObject {
                        put("key", def.key)
                        put("name", def.name)
                        put("unit", def.unit)
                        put("tier", PidCatalog.tierOf(def.id).name.lowercase())
                    }
                }
            }
        }
    }

    private fun latestMetrics(): JsonObject {
        val metrics = state.metrics.value
        val rs = state.recorder.value
        return buildJsonObject {
            put("obd_connection", state.obd.value::class.simpleName)
            put("trip_active", metrics.tripActive)
            put("trip_id", metrics.tripStartedAt)
            put("last_updated_at", metrics.lastUpdatedAt?.let(::iso))
            putJsonObject("recorder") {
                put("trip_readings", rs.tripReadings)
                put("trip_stored_samples", rs.tripStoredSamples)
                put("trip_stored_bytes", rs.tripStoredBytes)
            }
            val live = state.liveSignals.value
            if (live.isEmpty()) {
                put("note", "Not connected to the car. Use list_trips and get_trip_summary for recorded data.")
            }
            putJsonObject("values") {
                live.toSortedMap().forEach { (id, v) -> PidCatalog.signal(id)?.let { put(it.key, round(v, it.resolution)) } }
            }
        }
    }

    private suspend fun listTrips(limit: Int): JsonObject {
        val trips = dao.recentTrips(limit.coerceIn(1, 500))
        return buildJsonObject { putJsonArray("trips") { trips.forEach { add(tripJson(it)) } } }
    }

    private suspend fun tripSummary(tripId: Long?): JsonObject {
        val trip = (if (tripId != null) dao.trip(tripId) else dao.recentTrips(1).firstOrNull())
            ?: return buildJsonObject { put("error", if (tripId != null) "No trip $tripId" else "No trips recorded yet") }
        val insights = queries.insights(trip)
        val eventCounts = dao.eventCounts(trip.id)
        val stats = dao.tripStats(trip.id)
        return buildJsonObject {
            put("trip", tripJson(trip))
            putJsonObject("insights") {
                putJsonObject("speed_band_minutes") { insights.speedBandMinutes.forEach { (k, v) -> put(k, round2(v)) } }
                putJsonObject("rpm_band_minutes") { insights.rpmBandMinutes.forEach { (k, v) -> put(k, round2(v)) } }
                put("warm_up_minutes_to_80c", insights.warmUpMinutesTo80C?.let(::round2))
                put("charging_voltage_mean", insights.chargingVoltageMean?.let(::round2))
                put("resting_voltage_min", insights.restingVoltageMin?.let(::round2))
                val elevation = insights.elevation
                if (elevation == null) {
                    put("elevation", "no GPS recorded for this trip")
                } else {
                    putJsonObject("elevation") {
                        put("min_altitude_m", round(elevation.minAltitudeM, 1.0))
                        put("max_altitude_m", round(elevation.maxAltitudeM, 1.0))
                        put("climb_m", round(elevation.climbM, 1.0))
                        put("descent_m", round(elevation.descentM, 1.0))
                        putJsonObject("by_road_grade") {
                            elevation.gradeBands.forEach { (band, g) ->
                                putJsonObject(band) {
                                    put("minutes", round2(g.minutes))
                                    put("mean_engine_load_pct", g.meanEngineLoadPct?.let { round(it, 0.1) })
                                    put("mean_rpm", g.meanRpm?.let { round(it, 1.0) })
                                    put("mean_fuel_rate_l_h", g.meanFuelRateLh?.let(::round2))
                                    put("mean_maf_g_s", g.meanMafGs?.let(::round2))
                                    put("mean_speed_kmh", g.meanSpeedKmh?.let { round(it, 0.1) })
                                }
                            }
                        }
                    }
                }
            }
            putJsonObject("event_counts") { eventCounts.forEach { put(it.type, it.count) } }
            put("signals", statsJson(stats))
        }
    }

    private suspend fun windowSummary(start: Long, end: Long): JsonObject {
        if (end < start) return buildJsonObject { put("error", "end_timestamp must not be before start_timestamp") }
        return buildJsonObject {
            put("window_start", iso(start))
            put("window_end", iso(end))
            put("granularity", "1 minute blocks")
            put("signals", statsJson(dao.statsBetween(start, end)))
        }
    }

    private suspend fun signalSeries(args: JsonObject?): JsonObject {
        val keys = args.stringList("signals")
        if (keys.isEmpty()) return buildJsonObject { put("error", "Pass at least one signal key in 'signals'.") }
        val trip = args.long("trip_id")?.let { dao.trip(it) } ?: dao.recentTrips(1).firstOrNull()
            ?: return buildJsonObject { put("error", "No trips recorded yet") }

        val defs = keys.mapNotNull(PidCatalog::signal)
        val unknown = keys.filter { PidCatalog.signal(it) == null }
        val tripEnd = queries.tripEndMs(trip)
        val from = ((args.double("from_s") ?: 0.0) * 1000).toInt().coerceIn(0, tripEnd)
        val to = ((args.double("to_s")?.times(1000))?.toInt() ?: tripEnd).coerceIn(from + 1, maxOf(tripEnd, from + 1))
        val buckets = (args.int("max_points") ?: 120).coerceIn(2, 1000)
        val stat = args.string("stat") ?: "mean"
        val series = queries.series(trip.id, defs.map { it.id }, from, to)
        val width = (to - from) / buckets.toDouble()

        return buildJsonObject {
            put("trip_id", trip.id)
            put("from_s", from / 1000.0)
            put("to_s", to / 1000.0)
            put("bucket_s", round2(width / 1000.0))
            put("stat", stat)
            putJsonArray("t_s") { repeat(buckets) { b -> add(round2((from + b * width) / 1000.0)) } }
            putJsonObject("series") {
                defs.forEach { def ->
                    val values = TelemetryQueries.resample(series[def.id].orEmpty(), from, to, buckets, stat)
                    put(def.key, buildJsonArray { values.forEach { add(round(it, def.resolution)) } })
                }
            }
            putJsonObject("units") { defs.forEach { put(it.key, it.unit) } }
            if (unknown.isNotEmpty()) putJsonArray("unknown_signals") { unknown.forEach { add(it) } }
        }
    }

    private suspend fun route(tripId: Long?, maxPoints: Int): JsonObject {
        val trip = tripId?.let { dao.trip(it) } ?: dao.recentTrips(1).firstOrNull()
            ?: return buildJsonObject { put("error", "No trips recorded yet") }
        val end = queries.tripEndMs(trip)
        val ids = listOf(
            PidCatalog.ID_GPS_LATITUDE, PidCatalog.ID_GPS_LONGITUDE, PidCatalog.ID_GPS_ALTITUDE,
            PidCatalog.ID_GPS_SPEED, PidCatalog.ID_ROAD_GRADE,
        )
        val s = queries.series(trip.id, ids, 0, end + 1)
        val lat = s[PidCatalog.ID_GPS_LATITUDE].orEmpty()
        val lon = s[PidCatalog.ID_GPS_LONGITUDE].orEmpty()
        if (lat.isEmpty() || lon.isEmpty()) return buildJsonObject {
            put("trip_id", trip.id)
            put("error", "No GPS recorded for this trip (location permission off, or no fix).")
        }

        // Distance over the full-resolution track, pairing each latitude with the longitude held at that time.
        var distanceM = 0.0
        var prev: Pair<Double, Double>? = null
        for (p in lat) {
            val lo = TelemetryQueries.valueAt(lon, p.tMs) ?: continue
            prev?.let { (pLat, pLon) -> distanceM += GradeEstimator.haversineM(pLat, pLon, p.value, lo) }
            prev = p.value to lo
        }

        val buckets = maxPoints.coerceIn(2, 2000)
        val columns = ids.map { id -> TelemetryQueries.resample(s[id].orEmpty(), 0, end + 1, buckets, "mean") }
        val width = (end + 1) / buckets.toDouble()
        val altitudes = s[PidCatalog.ID_GPS_ALTITUDE].orEmpty().map { it.value }
        return buildJsonObject {
            put("trip_id", trip.id)
            put("gps_distance_km", round2(distanceM / 1000))
            put("columns", buildJsonArray {
                listOf("t_s", "latitude", "longitude", "altitude_m", "gps_speed_kmh", "road_grade_pct").forEach { add(it) }
            })
            putJsonArray("points") {
                for (b in 0 until buckets) {
                    val la = columns[0][b] ?: continue
                    val lo = columns[1][b] ?: continue
                    add(buildJsonArray {
                        add(round2(b * width / 1000))
                        add(round(la, 0.000001))
                        add(round(lo, 0.000001))
                        add(columns[2][b]?.let { round(it, 1.0) })
                        add(columns[3][b]?.let { round(it, 1.0) })
                        add(columns[4][b]?.let { round(it, 0.1) })
                    })
                }
            }
            putJsonObject("bounding_box") {
                put("min_lat", round(lat.minOf { it.value }, 0.000001))
                put("max_lat", round(lat.maxOf { it.value }, 0.000001))
                put("min_lon", round(lon.minOf { it.value }, 0.000001))
                put("max_lon", round(lon.maxOf { it.value }, 0.000001))
            }
            if (altitudes.isNotEmpty()) {
                put("min_altitude_m", round(altitudes.min(), 1.0))
                put("max_altitude_m", round(altitudes.max(), 1.0))
            }
        }
    }

    private suspend fun events(tripId: Long?, type: String?, limit: Int): JsonObject {
        val events = dao.events(tripId, type?.uppercase(), limit.coerceIn(1, 1000))
        return buildJsonObject { putJsonArray("events") { events.forEach { add(eventJson(it)) } } }
    }

    private suspend fun diagnostics(): JsonObject {
        val rs = state.recorder.value
        val history = if (rs.sessionActive) emptyMap() else DtcKind.entries.associateWith { dao.events(null, it.eventType, 100) }
        val indicators = listOf(0x01, 0x101, 0x21, 0x4D, 0x31, 0x30, 0x4E)
            .mapNotNull { id -> PidCatalog.signal(id)?.let { def -> lastValue(id)?.let { def to it } } }
        return buildJsonObject {
            put("source", if (rs.sessionActive) "live" else "history")
            if (rs.sessionActive) {
                putJsonArray("stored_dtcs") { rs.dtcStored.forEach { add(it) } }
                putJsonArray("pending_dtcs") { rs.dtcPending.forEach { add(it) } }
                putJsonArray("permanent_dtcs") { rs.dtcPermanent.forEach { add(it) } }
            } else {
                // Offline: the most recent sighting of each code per kind.
                for ((kind, events) in history) {
                    putJsonArray(kind.eventType.lowercase().removePrefix("dtc_") + "_dtcs_seen") {
                        events.distinctBy { it.code }.forEach { e ->
                            addJsonObject {
                                put("code", e.code)
                                put("last_seen", iso(e.t))
                            }
                        }
                    }
                }
            }
            putJsonObject("indicators") {
                indicators.forEach { (def, value) -> put(def.key, round(value, def.resolution)) }
            }
        }
    }

    private suspend fun checkup(tripId: Long?): JsonObject {
        val trip = (if (tripId != null) dao.trip(tripId) else dao.recentTrips(1).firstOrNull())
            ?: return buildJsonObject { put("error", if (tripId != null) "No trip $tripId" else "No trips recorded yet") }
        val report = checkup.check(trip)
        return buildJsonObject {
            put("trip_id", trip.id)
            put("simulated", trip.simulated)
            put("engine", EngineState.decode(trip.engineState).label)
            put("possible_faults", report.findings.size)
            put("report", checkup.text(trip, report))
        }
    }

    private suspend fun comparison(beforeId: Long?, afterId: Long?): JsonObject {
        fun error(text: String) = buildJsonObject { put("error", text) }
        if (beforeId == null || afterId == null) return error("before_trip_id and after_trip_id are required, see list_trips")
        val one = dao.trip(beforeId) ?: return error("No trip $beforeId")
        val other = dao.trip(afterId) ?: return error("No trip $afterId")
        val c = try { checkup.compare(one, other) } catch (e: CannotCompare) { return error(e.message.orEmpty()) }
        val r = c.report
        return buildJsonObject {
            put("before_trip_id", c.before.id)
            put("after_trip_id", c.after.id)
            put("simulated", c.after.simulated)
            put("verdict", r.verdict.name.lowercase())
            put("next_suspect", r.suspect?.title)
            put("cheap_test", r.test)
            put("pedal_down_s_before", r.secondsBefore)
            put("pedal_down_s_after", r.secondsAfter)
            putJsonArray("pedal_down_by_rpm") {
                r.bands.forEach { b ->
                    addJsonObject {
                        put("from_rpm", b.fromRpm)
                        put("to_rpm", b.toRpm)
                        for ((name, s) in listOf("before" to b.before, "after" to b.after)) if (s != null) putJsonObject(name) {
                            put("seconds", s.seconds)
                            put("manifold_kpa", s.mapKpa?.let { round(it, 0.1) })
                            put("o2_v", s.oxygenV?.let { round(it, 0.01) })
                            put("timing_deg", s.timingDeg?.let { round(it, 0.1) })
                        }
                    }
                }
            }
            put("report", checkup.text(c))
        }
    }

    private suspend fun diary(): JsonObject {
        val d = diary.state.first()
        return buildJsonObject {
            put("currency", Units.currency)
            put("odometer_km_estimate", d.odometerKm?.let { round(it, 1.0) })
            put("odometer_last_reading_km", d.lastReading?.km)
            put("odometer_last_reading_at", d.lastReading?.t?.let(::iso))
            putJsonArray("items") {
                d.items.forEach { s ->
                    addJsonObject {
                        put("name", tr(s.item.name))
                        put("interval_km", s.item.intervalKm)
                        put("interval_months", s.item.intervalMonths)
                        put("status", s.due.status.name.lowercase())
                        put("last_km", s.last?.km)
                        put("last_at", s.last?.t?.let(::iso))
                        put("next_km", s.due.nextKm)
                        put("next_date", s.due.nextDate?.toString())
                    }
                }
            }
            putJsonArray("services") {
                d.services.forEach { s ->
                    addJsonObject {
                        put("at", iso(s.t))
                        put("km", s.km)
                        put("title", tr(s.title))
                        put("part", s.part)
                        put("cost", s.cost)
                        put("note", s.note)
                    }
                }
            }
            putJsonArray("fuelings") {
                d.fuelings.forEach { f ->
                    addJsonObject {
                        put("at", iso(f.t))
                        put("km", f.km)
                        put("litres", f.litres)
                        put("price_per_litre", f.pricePerL)
                        put("full_tank", f.fullTank)
                    }
                }
            }
            putJsonArray("measured_km_per_litre") {
                d.intervals.forEach { i ->
                    addJsonObject {
                        put("until", iso(i.toT))
                        put("km", i.km)
                        put("litres", round2(i.litres))
                        put("km_per_litre", round2(i.kmPerL))
                    }
                }
            }
            put("fuel_estimate_correction", d.calibration?.factor?.let(::round2))
            putJsonArray("trip_costs") {
                d.trips.forEach { row ->
                    addJsonObject {
                        put("trip_id", row.trip.id)
                        put("simulated", row.trip.simulated)
                        put("engine", EngineState.decode(row.trip.engineState).label)
                        put("distance_km", round2(row.trip.distanceKm))
                        put("litres", row.cost?.litres?.let(::round2))
                        put("cost", row.cost?.cost?.let(::round2))
                    }
                }
            }
        }
    }

    private suspend fun storageStats(): JsonObject {
        val totals = dao.storageTotals()
        val readings = totals.readingCount ?: 0L
        val stored = totals.storedCount ?: 0L
        fun fileBytes(suffix: String) = context.getDatabasePath(TelemetryDatabase.NAME + suffix).length()
        val dbBytes = fileBytes("")
        // The WAL is a reusable journal that SQLite checkpoints back into the main file; it is not
        // permanent storage, so it is reported separately and excluded from the per-reading figure.
        val walBytes = fileBytes("-wal")
        val payload = totals.byteCount ?: 0L
        return buildJsonObject {
            put("trips", dao.tripCount())
            put("signal_blocks", totals.blockCount)
            put("readings_received", readings)
            put("samples_stored", stored)
            put("stored_fraction", if (readings > 0) round2(stored.toDouble() / readings) else null)
            put("sample_payload_bytes", payload)
            put("payload_bytes_per_reading", if (readings > 0) round2(payload.toDouble() / readings) else null)
            put("database_file_bytes", dbBytes)
            put("wal_journal_bytes", walBytes)
        }
    }

    // endregion

    // region JSON helpers

    private fun tripJson(trip: TripEntity): JsonObject = buildJsonObject {
        val durationS = ((trip.endedAt ?: trip.updatedAt) - trip.id) / 1000.0
        put("trip_id", trip.id)
        put("started_at", iso(trip.id))
        put("ended_at", trip.endedAt?.let(::iso))
        put("active", trip.endedAt == null)
        put("duration_min", round2(durationS / 60))
        put("distance_km", round2(trip.distanceKm))
        put("fuel_used_l", trip.fuelUsedL?.let(::round2))
        put("fuel_l_per_100km", trip.fuelUsedL?.takeIf { trip.distanceKm > 0.5 }?.let { round2(it / trip.distanceKm * 100) })
        put("max_speed_kmh", trip.maxSpeedKmh)
        put("avg_moving_speed_kmh", if (trip.movingSeconds > 0) round2(trip.distanceKm / (trip.movingSeconds / 3600)) else null)
        put("idle_pct", if (durationS > 0) round2(trip.idleSeconds / durationS * 100) else null)
        put("max_rpm", trip.maxRpm)
        put("max_coolant_c", trip.maxCoolantC)
        put("simulated", trip.simulated)
        put("recorded_by_board_alone", BoardTripImporter.fromBoard(trip))
        put("date_uncertain", BoardTripImporter.dateUnknown(trip))
        put("engine", EngineState.decode(trip.engineState).label)
        put("vin", trip.vin)
        put("pids_per_request", trip.pidsPerRequest)
        put("readings", trip.rawSamples)
        put("stored_samples", trip.storedSamples)
    }

    private fun statsJson(rows: List<SignalStatsRow>): JsonObject = buildJsonObject {
        rows.sortedBy { it.signalId }.forEach { row ->
            val def = PidCatalog.signal(row.signalId) ?: return@forEach
            putJsonObject(def.key) {
                put("min", round(row.minValue, def.resolution))
                put("max", round(row.maxValue, def.resolution))
                put("mean", round(row.meanValue, def.resolution / 10))
                put("unit", def.unit)
                put("readings", row.readings)
            }
        }
    }

    private fun eventJson(e: EventEntity): JsonObject = buildJsonObject {
        put("t", iso(e.t))
        put("trip_id", e.tripId)
        put("trip_offset_s", e.tripId?.let { round2((e.t - it) / 1000.0) })
        put("type", e.type)
        put("code", e.code)
        put("value", e.value)
    }

    /** Live value if connected, else the last recorded value. */
    private suspend fun lastValue(signalId: Int): Double? {
        state.liveSignals.value[signalId]?.let { return it }
        val block = dao.latestBlock(signalId) ?: return null
        val res = PidCatalog.signal(signalId)?.resolution ?: 1.0
        return BlockCodec.decode(block.data, block.startMs, res).lastOrNull()?.value
    }

    private fun TripEntity.signalIdList(): List<Int> = signalIds.split(',').mapNotNull { it.trim().toIntOrNull() }

    private fun fuelTypeName(code: Double): String = when (code.toInt()) {
        1 -> "petrol"
        2 -> "methanol"
        3 -> "ethanol"
        4 -> "diesel"
        5 -> "lpg"
        6 -> "cng"
        7 -> "propane"
        8 -> "electric"
        in 9..23 -> "bifuel_or_hybrid (code ${code.toInt()})"
        else -> "unknown (code ${code.toInt()})"
    }

    private fun iso(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

    // endregion

    private suspend fun tool(block: suspend () -> JsonObject): CallToolResult =
        try {
            val json = block()
            CallToolResult(content = listOf(TextContent(json.toString())), structuredContent = json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CallToolResult(content = listOf(TextContent("Error: ${e.message ?: e::class.simpleName}")), isError = true)
        }

    companion object {
        /**
         * Written for Claude, in English; only the language and the units of its answers follow the app.
         * With [anyOwner] the text holds for every choice, for a program that hands it out before knowing them.
         */
        fun instructions(anyOwner: Boolean = false): String {
            val brazil = Units.country == "BR" && !anyOwner
            return INSTRUCTIONS
                .replace("LANGUAGE", if (anyOwner) "the language the owner writes in" else if (Texts.language == Language.PORTUGUESE) "Portuguese" else "English")
                .replace("COUNTRY", if (brazil) " in Brazil" else "")
                .replace(
                    "PETROL",
                    if (brazil) "the local petrol has up to 32 % ethanol, which alone\nmay add 10-15 %."
                    else "ethanol in the petrol alone also raises them: about\n3-4 % for E10, 10-15 % for Brazilian petrol, which has up to 32 %.",
                )
                .replace(
                    "UNITS",
                    when {
                        anyOwner -> "The data here is metric, but the text of get_checkup comes in the units the\nowner chose: use those in your answers, converting what is not in them. Gallons are US gallons."
                        Units.system == UnitSystem.IMPERIAL -> "The data here is metric, except the text of get_checkup, but the owner\nreads miles, °F, psi and US gallons: convert every figure in your answers."
                        else -> "The owner reads metric units."
                    },
                )
        }

        private val INSTRUCTIONS = """
            OBD-II telemetry recorded from the user's car through an ELM327 adapter on their phone.
            Data model: trips are engine-on sessions (trip_id = start time, epoch ms). Each trip stores every signal the
            ECU supports as a compressed time series: a value holds until the next stored point (step-hold), the error is
            bounded by a small per-signal deadband, and stats (min/max/mean) are exact. Events flag harsh driving, faults
            and threshold crossings.
            Suggested workflow: get_vehicle_info (signal keys) -> list_trips -> get_trip_summary(trip_id) ->
            get_signal_series for detail (start with max_points ~100, then zoom with from_s/to_s) -> get_events and
            get_diagnostics for faults. When the phone had a GPS fix, trips also hold gps_latitude/longitude/altitude,
            gps_speed and road_grade (% over 100 m, + = uphill): get_route returns the track, and get_trip_summary
            compares engine load, RPM and fuel use across slope bands. fuel_used_l comes from the fuel_rate PID when
            the car has it, else from MAF, else from fuel_rate_est (speed-density from MAP, intake temperature, RPM
            and the engine size set in the app, assumed 75 % volumetric efficiency, uncorrected); it is null when none
            apply. get_diary has the consumption measured at the pump and the corrected cost of each trip. GPS altitude is
            accurate to ±5-15 m, so trust grades over hundreds of metres, not single points.

            The car is a Jeep Cherokee XJCOUNTRY; get_vehicle_info has its year, engine and changes as typed by the owner.
            Answer in LANGUAGE, in plain words. UNITS
            Limits were gathered for the 1998 4.0, which talks ISO 9141-2, so expect only a few readings per second. A common OBD2 reader should not show oil pressure.
            Start a diagnosis with get_checkup, then look at the series yourself. Fuel trims (stft/ltft) beyond about ±10 %
            above this car's own normal suggest a mixture problem; PETROL The electric fan starts at 103-106 °C, so up to 108 °C at idle can be normal; charging voltage should be about
            13.5-14.7 V with the engine running. Figures are from forums and an online copy of the service manual, not measured on this car. Say what the
            data shows and what it cannot show, name suspects from the simplest and cheapest on, and never present one as
            certain. Before suggesting a new part, give one cheap test that would confirm or clear the suspect, and ask for another
            trip afterwards. After any repair use get_comparison with the trip before and the one after, and tell the owner what is still
            missing, not only what got better: a fault under load hides in the averages of a whole trip, and a second fault may remain. Each trip says what the engine was like then (engine): never compare fuel trims across different
            engines, and take the trips on the original engine as the reference for coolant and voltage. The factory manifold sensor stops near
            1 bar, so boost is invisible unless manifold_sensor_reads_boost is true, and the factory oxygen sensor only tells rich from lean. With a
            programmable ECU (such as FuelTech) in charge, trims, oxygen sensor and codes of the factory module may not describe the engine.
            With the owner's own reader board, get_checkup also carries what the engine module said on Chrysler's own line (SCI). Its fault
            numbers and conversions were written down for the SBEC3 module of other Chryslers and not checked on this Jeep: treat the
            numbers as clues and never as confirmed faults.
            Trips with recorded_by_board_alone were recorded by the board with no phone around: only the car's network (rpm, speed, coolant, volts,
            manifold pressure and the like, up to one sample per second), without fault codes, fuel trims or GPS. With date_uncertain the board had lost power
            and only the order of the trips is known.
            Trips marked simulated come from the app's test mode, not from the car.
        """.trimIndent()

        fun round(v: Double?, resolution: Double): Double? {
            if (v == null || !v.isFinite()) return null
            // Enough decimals to show the stored resolution: 1e-6° GPS coordinates need 6 (~0.1 m).
            val decimals = ceil(-log10(resolution) - 1e-9).toInt().coerceIn(0, 7)
            val f = 10.0.pow(decimals)
            return (v * f).roundToLong() / f
        }

        fun round2(v: Double): Double = (v * 100).roundToLong() / 100.0

        fun JsonObject?.primitive(key: String): JsonPrimitive? = this?.get(key) as? JsonPrimitive

        fun JsonObject?.long(key: String): Long? = primitive(key)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

        fun JsonObject?.int(key: String): Int? = long(key)?.toInt()

        fun JsonObject?.double(key: String): Double? = primitive(key)?.doubleOrNull

        fun JsonObject?.string(key: String): String? = primitive(key)?.contentOrNull

        /** Accepts a JSON array of strings or a comma-separated string. */
        fun JsonObject?.stringList(key: String): List<String> = when (val v = this?.get(key)) {
            is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            is JsonPrimitive -> v.contentOrNull?.split(',')?.map { it.trim() }.orEmpty()
            else -> emptyList()
        }.filter { it.isNotEmpty() }

        /** Small DSL for tool input schemas. */
        class SchemaBuilder(private val props: JsonObjectBuilder) {
            fun number(name: String, description: String) = props.putJsonObject(name) {
                put("type", "number")
                put("description", description)
            }
            fun string(name: String, description: String) = props.putJsonObject(name) {
                put("type", "string")
                put("description", description)
            }
            fun enumString(name: String, description: String, values: List<String>) = props.putJsonObject(name) {
                put("type", "string")
                put("description", description)
                putJsonArray("enum") { values.forEach { add(it) } }
            }
            fun stringArray(name: String, description: String) = props.putJsonObject(name) {
                put("type", "array")
                putJsonObject("items") { put("type", "string") }
                put("description", description)
            }
        }

        fun schema(required: List<String>, block: SchemaBuilder.() -> Unit): ToolSchema = ToolSchema(
            properties = buildJsonObject { SchemaBuilder(this).block() },
            required = required.ifEmpty { null },
        )
    }
}
