package com.example.agenticcar.ui.dashboard

import com.example.agenticcar.data.BoardMode
import com.example.agenticcar.data.LiveMetrics
import com.example.agenticcar.data.McpServerState
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.RecorderStatus
import com.example.agenticcar.protocol.mcp.McpAccess
import com.example.agenticcar.protocol.mcp.TunnelConfig
import com.example.agenticcar.protocol.mcp.TunnelState
import com.example.agenticcar.service.BondedDevice

data class DashboardUiState(
    val permissionsGranted: Boolean = false,
    /** Optional: enables the GPS track, altitude and road grade. */
    val locationGranted: Boolean = false,
    val devices: List<BondedDevice> = emptyList(),
    val selectedDeviceAddress: String? = null,
    val obd: ObdConnectionState = ObdConnectionState.Disconnected,
    val boardMode: BoardMode? = null,
    val metrics: LiveMetrics = LiveMetrics(),
    val liveSignals: Map<Int, Double> = emptyMap(),
    val recorder: RecorderStatus = RecorderStatus(),
    val wifiIpv4: String? = null,
    val mcp: McpServerState = McpServerState.Stopped,
    val mcpAccess: McpAccess? = null,
    val tunnel: TunnelState = TunnelState.Off,
    /** Developer options: offers the simulated adapter. */
    val developerMode: Boolean = false,
    /** Every message of the car's network is being kept in a file. */
    val rawBus: Boolean = false,
) {
    val mcpEnabled: Boolean get() = mcp !is McpServerState.Stopped
    val obdActive: Boolean get() = obd !is ObdConnectionState.Disconnected
}

sealed interface DashboardEvent {
    data class PermissionsChanged(val granted: Boolean, val locationGranted: Boolean) : DashboardEvent
    data class DeviceSelected(val address: String) : DashboardEvent
    data object ConnectClicked : DashboardEvent
    data object DisconnectClicked : DashboardEvent
    data class McpToggled(val enabled: Boolean) : DashboardEvent
    data object McpNewTokenClicked : DashboardEvent
    data class PublicAccessToggled(val enabled: Boolean) : DashboardEvent
    data class TunnelConfigSaved(val config: TunnelConfig) : DashboardEvent
    data class DeveloperModeToggled(val enabled: Boolean) : DashboardEvent
    data class RawBusToggled(val enabled: Boolean) : DashboardEvent
    data object RawBusShareClicked : DashboardEvent
}
