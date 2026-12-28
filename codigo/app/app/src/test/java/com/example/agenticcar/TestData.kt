package com.example.agenticcar

import com.example.agenticcar.data.db.TripEntity

fun testTrip(id: Long, km: Double = 0.0, fuel: Double? = null) = TripEntity(
    id = id, endedAt = id + 60_000, updatedAt = id + 60_000, vin = null, protocol = "A3", adapter = "teste", signalIds = "",
    distanceKm = km, fuelUsedL = fuel, idleSeconds = 0.0, movingSeconds = 0.0, maxSpeedKmh = null, maxRpm = null, maxCoolantC = null,
    dtcStored = null, dtcPending = null, milOn = null, freezeFrame = null, simulated = false, pidsPerRequest = 1,
    rawSamples = 0, storedSamples = 0, storedBytes = 0,
)
