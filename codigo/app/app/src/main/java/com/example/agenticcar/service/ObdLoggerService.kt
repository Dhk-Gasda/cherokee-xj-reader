package com.example.agenticcar.service

import com.example.agenticcar.text.AppLanguage
import com.example.agenticcar.text.AppUnits
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChangedBy
import android.content.res.Resources
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.agenticcar.MainActivity
import com.example.agenticcar.alerts.ActiveAlert
import com.example.agenticcar.alerts.AlertMonitor
import com.example.agenticcar.ui.alerts.message
import com.example.agenticcar.R
import com.example.agenticcar.data.McpServerState
import com.example.agenticcar.data.DeveloperSettings
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.TelemetryState
import com.example.agenticcar.data.location.AndroidLocationSource
import com.example.agenticcar.data.location.GradeEstimator
import com.example.agenticcar.data.location.SimulatedLocationSource
import com.example.agenticcar.data.network.WifiAddressMonitor
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.data.recording.TelemetryRecorder
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.service.board.BleBoardTransport
import com.example.agenticcar.service.board.BoardLink
import com.example.agenticcar.service.board.BoardUpdater
import com.example.agenticcar.service.board.RawBusLog
import com.example.agenticcar.service.board.RawBusSink
import com.example.agenticcar.service.board.SimulatedBoardTransport
import com.example.agenticcar.service.board.SimulatedProgram
import com.example.agenticcar.service.board.SimulatedTrips
import com.example.agenticcar.di.ApplicationScope
import com.example.agenticcar.protocol.mcp.CloudflareTunnel
import com.example.agenticcar.protocol.mcp.McpServerController
import com.example.agenticcar.protocol.mcp.McpTokenStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Foreground service that owns every long-lived resource:
 *  - the Bluetooth SPP socket and the [ObdSession] poll loop feeding [TelemetryRecorder],
 *  - the lifetime of the MCP server (bound to the current Wi-Fi address).
 *
 * Recording is committed by the process-wide TelemetryWriter, so a trip finished
 * during shutdown is still persisted. [onDestroy] cancels [serviceScope] and
 * closes sockets synchronously so no Bluetooth or network handle outlives the service.
 */
@AndroidEntryPoint
class ObdLoggerService : Service() {

    @Inject lateinit var telemetryState: TelemetryState
    @Inject lateinit var recorder: TelemetryRecorder
    @Inject lateinit var mcpController: McpServerController
    @Inject lateinit var wifiMonitor: WifiAddressMonitor
    @Inject lateinit var mcpTokens: McpTokenStore
    @Inject lateinit var tunnel: CloudflareTunnel
    @Inject lateinit var developer: DeveloperSettings
    @Inject lateinit var rawBusLog: RawBusLog
    @Inject lateinit var alerts: AlertMonitor
    @Inject lateinit var boardTrips: BoardTripImporter
    @Inject lateinit var boardUpdater: BoardUpdater
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var obdJob: Job? = null
    private var mcpJob: Job? = null
    private var notificationJob: Job? = null

    @Volatile private var activeLink: Elm327Link? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        serviceScope.launch {
            // The channels carry names that Android shows in its settings.
            AppLanguage.current.drop(1).collect { createNotificationChannel() }
        }
    }

    /** The interface texts in the language in use, which may change while the service runs. */
    private val words: Resources get() = AppLanguage.wrap(this).resources

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!promoteToForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (notificationJob == null) notificationJob = serviceScope.launch { keepNotificationUpdated() }

        Log.i(TAG, "command ${intent?.action}")
        when (intent?.action) {
            ACTION_SILENCE -> alerts.silence()
            ACTION_CONNECT -> intent.getStringExtra(EXTRA_DEVICE_ADDRESS)?.let(::startObd)
            ACTION_UPDATE_BOARD -> intent.getStringExtra(EXTRA_DEVICE_ADDRESS)?.let { startObd(it, updateFirst = true) }
            ACTION_DISCONNECT -> stopObd()
            ACTION_MCP_START -> startMcp()
            ACTION_MCP_STOP -> stopMcp()
            ACTION_MCP_REBIND -> if (mcpJob != null) serviceScope.launch { mcpController.rebind() }
            ACTION_STOP -> {
                stopObd()
                stopMcp()
            }
        }
        stopIfIdle()
        // Not sticky: after a process kill the user reconnects from the dashboard,
        // rather than the service silently restarting without a device address.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        // Close the RFCOMM socket now instead of waiting for coroutine cancellation.
        activeLink?.close()
        activeLink = null
        // Unbinding Netty blocks for up to the grace period; do it off the main thread
        // in a scope that outlives this service instance.
        tunnel.stop()
        appScope.launch { mcpController.stop() }
        alerts.reset()
        NotificationManagerCompat.from(this).cancel(ALERT_NOTIFICATION_ID)
        // Ends and persists any open trip even if the poll coroutine has not unwound yet.
        recorder.onDisconnected(System.currentTimeMillis())
        telemetryState.setObd(ObdConnectionState.Disconnected)
        super.onDestroy()
    }

    // region OBD

    private fun startObd(address: String, updateFirst: Boolean = false) {
        val before = obdJob
        before?.cancel()
        obdJob = serviceScope.launch {
            if (updateFirst) {
                // Android allows one link to the board at a time, so the old one ends first.
                before?.join()
                updateBoard(address)
            }
            launch { alerts.run() }
            launch {
                while (isActive) {
                    delay(1_000)
                    recorder.dropStale(System.currentTimeMillis())
                }
            }
            launch { keepAlertNotificationUpdated() }
            launch { stayAwakeWhileWatching() }
            // GPS shares the OBD session's lifetime: stopping the session stops location updates.
            launch { recordGps(simulated = SimScenario.byAddress(address) != null) }
            connectLoop(address)
        }
    }

    private suspend fun updateBoard(address: String) {
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:placa")
        lock.setReferenceCounted(false)
        lock.acquire(UPDATE_LIMIT_MILLIS)
        try {
            telemetryState.setObd(ObdConnectionState.Connecting(address))
            boardUpdater.run(address) { boardLink(address, null)!!.also { activeLink = it } }
        } finally {
            lock.release()
        }
    }

    /** With the screen off the phone may doze and delay the alarm, so the processor is held awake while there is something to watch. */
    private suspend fun stayAwakeWhileWatching() {
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:alarmes")
        lock.setReferenceCounted(false)
        try {
            combine(telemetryState.obd, alerts.state, telemetryState.liveSignals) { obd, alarm, live ->
                mustStayAwake(obd, alarm.active.isNotEmpty(), live[PidCatalog.ID_GPS_SPEED])
            }
                .distinctUntilChanged()
                // No time limit: a trip has none, and the lock ends with this coroutine.
                .collect { needed -> if (needed) lock.acquire() else lock.release() }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    /** Feeds 1 Hz GPS fixes (and the derived road grade) into the same trips as the ECU signals. */
    private suspend fun recordGps(simulated: Boolean) {
        val source = when {
            simulated -> SimulatedLocationSource(telemetryState)
            AndroidLocationSource.hasPermission(this) -> AndroidLocationSource(applicationContext)
            else -> return
        }
        val grade = GradeEstimator()
        try {
            source.fixes().collect { fix ->
                val readings = buildList {
                    add(Reading(PidCatalog.ID_GPS_LATITUDE, fix.latitude))
                    add(Reading(PidCatalog.ID_GPS_LONGITUDE, fix.longitude))
                    fix.altitudeM?.let { add(Reading(PidCatalog.ID_GPS_ALTITUDE, it)) }
                    fix.speedMs?.let { add(Reading(PidCatalog.ID_GPS_SPEED, it * 3.6)) }
                    fix.bearingDeg?.let { add(Reading(PidCatalog.ID_GPS_BEARING, it)) }
                    fix.accuracyM?.let { add(Reading(PidCatalog.ID_GPS_ACCURACY, it)) }
                    grade.update(fix.latitude, fix.longitude, fix.altitudeM, fix.speedMs, fix.accuracyM)
                        ?.let { add(Reading(PidCatalog.ID_ROAD_GRADE, it)) }
                }
                recorder.onReadings(System.currentTimeMillis(), readings)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Losing GPS must never stop OBD recording.
            Log.w(TAG, "GPS recording stopped", e)
        }
    }

    private fun stopObd() {
        obdJob?.cancel()
        obdJob = null
        activeLink?.close()
        boardUpdater.forget()
        alerts.reset()
        NotificationManagerCompat.from(this).cancel(ALERT_NOTIFICATION_ID)
        recorder.onDisconnected(System.currentTimeMillis())
        telemetryState.setObd(ObdConnectionState.Disconnected)
    }

    /** Kept here so that the simulated board remembers its new program between connections. */
    private val simulatedProgram = SimulatedProgram()

    /** A link to our own board, real or simulated; null when [address] is some other reader. */
    private suspend fun boardLink(address: String, raw: RawBusSink?): BoardLink? {
        val scenario = SimScenario.byAddress(address)
        val transport = when {
            scenario?.board == true -> SimulatedBoardTransport(scenario, trips = SimulatedTrips.sample(), program = simulatedProgram)
            scenario != null -> return null
            else -> {
                val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return null
                if (!BleBoardTransport.isBoard(applicationContext, adapter, address)) return null
                BleBoardTransport(applicationContext, adapter)
            }
        }
        return BoardLink(transport, telemetryState::setBoardMode, raw, onHello = { boardUpdater.onHello(address, it) })
    }

    /** Connects, initialises and polls; reconnects with a delay after any link failure. */
    private suspend fun connectLoop(address: String) {
        val scenario = SimScenario.byAddress(address)
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (scenario == null && adapter == null) {
            telemetryState.setObd(ObdConnectionState.Error(words.getString(R.string.error_no_bluetooth)))
            return
        }
        var idleTries = 0
        while (serviceScope.isActive) {
            var session: ObdSession? = null
            var taken = false
            var ready = false
            val raw = if (developer.rawBus.value) rawBusLog.open(simulated = scenario != null) else null
            val link: Elm327Link = boardLink(address, raw)
                ?: if (scenario != null) SimulatedCherokeeLink(scenario) else ObdBluetoothManager(applicationContext, requireNotNull(adapter))
            activeLink = link
            var bringing: Job? = null
            try {
                telemetryState.setObd(ObdConnectionState.Connecting(address))
                val name = link.connect(address)
                telemetryState.setObd(ObdConnectionState.Initializing(name))
                (link as? TripSource)?.let { source -> bringing = serviceScope.launch { boardTrips.bring(source, simulated = scenario != null) } }
                session = ObdSession(link, recorder, name, simulated = scenario != null)
                session.run(
                    onReady = {
                        idleTries = 0
                        ready = true
                        telemetryState.setObd(ObdConnectionState.Connected(name))
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A user disconnect closes the socket, surfacing here as an IOException.
                currentCoroutineContext().ensureActive()
                taken = e is BoardTakenException
                val carSilent = e is CarSilentException || session?.carWentQuiet == true
                alerts.onLinkLost(System.currentTimeMillis(), carSilent)
                // A parked car, a sleeping board and a reader without power look alike: nothing to connect to and
                // no alarm. With an alarm on, every second counts.
                val parked = (carSilent || !ready) && alerts.state.value.active.isEmpty()
                idleTries = if (parked) idleTries + 1 else 0
                telemetryState.setObd(ObdConnectionState.Error(e.message ?: e::class.simpleName.orEmpty()))
                if (parked) finishBringing(link, bringing)
            } finally {
                bringing?.cancel()
                link.close()
                raw?.close()
                if (activeLink === link) activeLink = null
                telemetryState.setBoardMode(null)
                // Closes the open trip; the writer persists it independently of this scope.
                recorder.onDisconnected(System.currentTimeMillis())
            }
            // The alarms stay on, without a connection, until the user takes the board back.
            if (taken) awaitCancellation()
            waitToReconnect(reconnectDelayMillis(idleTries))
        }
    }

    /** With the car parked there is nothing to watch, so the link stays up for the board's trips; the car coming to life ends that. */
    private suspend fun finishBringing(link: Elm327Link, bringing: Job?) {
        withTimeoutOrNull(BRINGING_LIMIT_MILLIS) {
            while (bringing?.isActive == true && link.isConnected && (link as? BusSource)?.busAlive != true) delay(500)
        }
    }

    /** Waits [millis], but no longer than the shortest wait once the GPS says that the car is moving. */
    private suspend fun waitToReconnect(millis: Long) {
        delay(RECONNECT_DELAY_MILLIS)
        var left = millis - RECONNECT_DELAY_MILLIS
        while (left > 0 && (telemetryState.liveSignals.value[PidCatalog.ID_GPS_SPEED] ?: 0.0) < DRIVING_KMH) {
            delay(1_000)
            left -= 1_000
        }
    }

    // endregion

    // region MCP

    @OptIn(FlowPreview::class)
    private fun startMcp() {
        if (mcpJob != null) return
        // Reflect the request immediately so the switch does not look ignored while Wi-Fi resolves.
        telemetryState.setMcp(McpServerState.Starting)
        mcpJob = serviceScope.launch {
            launch {
                // Rebind whenever the Wi-Fi address changes; without Wi-Fi only 127.0.0.1 (the
                // tunnel) is served. Brief drop-outs are ignored rather than tearing down clients.
                wifiMonitor.ipv4.debounce { ip -> if (ip == null) WIFI_LOSS_DEBOUNCE_MILLIS else 0L }.collectLatest { ip ->
                    Log.i(TAG, "MCP Wi-Fi address: $ip")
                    mcpController.start(ip)
                }
            }
            // The public tunnel runs exactly while public access is on (and MCP is on).
            mcpTokens.access.map { it.publicEnabled to it.tunnel }.distinctUntilChanged().collect { (enabled, config) ->
                if (enabled) tunnel.start(config, McpServerController.PORT) else tunnel.stop()
            }
        }
    }

    private fun stopMcp() {
        mcpJob?.cancel()
        mcpJob = null
        tunnel.stop()
        appScope.launch { mcpController.stop() }
    }

    // endregion

    private fun stopIfIdle() {
        if (obdJob == null && mcpJob == null) stopSelf()
    }

    // region Notification

    private fun promoteToForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // The location type is only allowed (and only needed) once location permission is granted.
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                (if (AndroidLocationSource.hasPermission(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(words.getString(R.string.notification_starting)), type)
        true
    } catch (e: SecurityException) {
        // connectedDevice type requires BLUETOOTH_CONNECT on Android 14+.
        false
    } catch (e: IllegalStateException) {
        // ForegroundServiceStartNotAllowedException when started from the background.
        false
    }

    private suspend fun keepNotificationUpdated() {
        combine(telemetryState.obd, telemetryState.metrics.map { it.tripActive }, telemetryState.mcp, AppLanguage.current) { obd, trip, mcp, _ ->
            listOf(obd.label(), if (trip) words.getString(R.string.notification_trip_active) else null, mcp.label())
                .filterNotNull()
                .joinToString(" · ")
        }
            // The language is part of it: the button changes even where the text is the same.
            .distinctUntilChangedBy { it to AppLanguage.current.value }
            .collect { text ->
                if (canPostNotifications()) {
                    @Suppress("MissingPermission") // checked by canPostNotifications()
                    NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(text))
                }
            }
    }

    /** A heads-up warning over whatever app is in front, with a button to silence the sound. */
    private suspend fun keepAlertNotificationUpdated() {
        combine(alerts.state, AppLanguage.current, AppUnits.current) { s, language, units -> (language to units) to s.active.firstOrNull()?.let { it to s.silenced } }
            // The value changes with every reading; the notification only needs the level.
            .distinctUntilChanged { (oldLanguage, old), (newLanguage, new) ->
                oldLanguage == newLanguage && old?.first?.kind == new?.first?.kind && old?.first?.level == new?.first?.level && old?.second == new?.second
            }
            .collect { (_, current) ->
                val manager = NotificationManagerCompat.from(this)
                if (current == null) {
                    manager.cancel(ALERT_NOTIFICATION_ID)
                } else if (canPostNotifications()) {
                    @Suppress("MissingPermission") // checked by canPostNotifications()
                    manager.notify(ALERT_NOTIFICATION_ID, buildAlertNotification(current.first, silenced = current.second))
                }
            }
    }

    private fun buildAlertNotification(alert: ActiveAlert, silenced: Boolean): Notification {
        val message = alert.message(words)
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_obd)
            .setContentTitle(message.title)
            .setContentText(message.action)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.action))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(silenced)
            .setContentIntent(openApp)
        if (!silenced) {
            val silence = PendingIntent.getService(
                this, 2, intent(this, ACTION_SILENCE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, words.getString(R.string.alert_silence), silence)
        }
        return builder.build()
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ObdLoggerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_obd)
            .setContentTitle(words.getString(R.string.notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp)
            .addAction(0, words.getString(R.string.notification_action_stop), stop)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            words.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        val alertChannel = NotificationChannel(
            ALERT_CHANNEL_ID,
            words.getString(R.string.notification_alert_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            // AlarmSounder makes the sound and the vibration, on the alarm volume.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, alertChannel))
    }

    private fun ObdConnectionState.label(): String = when (this) {
        ObdConnectionState.Disconnected -> words.getString(R.string.obd_disconnected)
        is ObdConnectionState.Connecting -> words.getString(R.string.obd_connecting, deviceName)
        is ObdConnectionState.Initializing -> words.getString(R.string.obd_initializing, deviceName)
        is ObdConnectionState.Connected -> words.getString(R.string.obd_connected, deviceName)
        is ObdConnectionState.Error -> words.getString(R.string.obd_error, message)
    }

    private fun McpServerState.label(): String? = when (this) {
        McpServerState.Stopped -> null
        McpServerState.Starting -> words.getString(R.string.mcp_starting)
        McpServerState.WaitingForWifi -> words.getString(R.string.mcp_waiting_wifi)
        is McpServerState.Running -> words.getString(R.string.mcp_running, url ?: words.getString(R.string.mcp_no_wifi_short))
        is McpServerState.Error -> words.getString(R.string.mcp_error, message)
    }

    // endregion

    companion object {
        const val ACTION_CONNECT = "com.example.agenticcar.action.CONNECT"
        const val ACTION_UPDATE_BOARD = "com.example.agenticcar.action.UPDATE_BOARD"
        const val ACTION_DISCONNECT = "com.example.agenticcar.action.DISCONNECT"
        const val ACTION_MCP_START = "com.example.agenticcar.action.MCP_START"
        const val ACTION_MCP_STOP = "com.example.agenticcar.action.MCP_STOP"
        /** Re-serve MCP under the current token after it was regenerated. */
        const val ACTION_MCP_REBIND = "com.example.agenticcar.action.MCP_REBIND"
        const val ACTION_STOP = "com.example.agenticcar.action.STOP"
        const val ACTION_SILENCE = "com.example.agenticcar.action.SILENCE"
        const val EXTRA_DEVICE_ADDRESS = "device_address"

        private const val TAG = "ObdLoggerService"
        private const val CHANNEL_ID = "obd_logger"
        private const val NOTIFICATION_ID = 1001
        private const val ALERT_CHANNEL_ID = "car_alerts"
        private const val ALERT_NOTIFICATION_ID = 1002

        private const val RECONNECT_DELAY_MILLIS = 5_000L
        private const val DRIVING_KMH = 15.0

        /**
         * With the ignition off the car stays silent for hours, and every attempt wakes the reader up on the
         * car's own battery. After a few quick tries they are spaced out to one a minute.
         */
        internal fun reconnectDelayMillis(idleTries: Int): Long =
            (RECONNECT_DELAY_MILLIS shl (idleTries - 3).coerceIn(0, 4)).coerceAtMost(60_000L)

        /** Between tries on a parked car the phone may sleep: holding it awake for hours would drain it for nothing. */
        internal fun mustStayAwake(obd: ObdConnectionState, alarmActive: Boolean, gpsKmh: Double?): Boolean =
            obd is ObdConnectionState.Connected || obd is ObdConnectionState.Initializing ||
                obd !is ObdConnectionState.Disconnected && (alarmActive || (gpsKmh ?: 0.0) >= DRIVING_KMH)

        /** Only a limit for the processor lock; the update itself takes a few minutes. */
        private const val UPDATE_LIMIT_MILLIS = 1_800_000L
        private const val BRINGING_LIMIT_MILLIS = 300_000L
        private const val WIFI_LOSS_DEBOUNCE_MILLIS = 3_000L

        fun intent(context: Context, action: String): Intent =
            Intent(context, ObdLoggerService::class.java).setAction(action)
    }
}
