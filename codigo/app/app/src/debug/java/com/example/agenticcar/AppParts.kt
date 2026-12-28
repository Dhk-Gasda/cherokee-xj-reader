package com.example.agenticcar

import com.example.agenticcar.checkup.CheckupService
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.data.TelemetryState
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.data.db.TelemetryDao
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.data.recording.TelemetryRecorder
import com.example.agenticcar.diary.CarExporter
import com.example.agenticcar.diary.DiaryRepository
import com.example.agenticcar.protocol.mcp.McpTokenStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Lets the tests reach the running app's own objects. Hilt only sees it here, and it is not in release builds. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppParts {
    fun recorder(): TelemetryRecorder
    fun state(): TelemetryState
    fun dao(): TelemetryDao
    fun diary(): DiaryRepository
    fun checkup(): CheckupService
    fun tokens(): McpTokenStore
    fun vehicle(): VehicleSettings
    fun alertSettings(): AlertSettings
    fun exporter(): CarExporter
    fun importer(): BoardTripImporter
}
