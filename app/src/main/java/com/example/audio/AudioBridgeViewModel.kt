package com.example.audio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AudioBridgeUiState(
    val latencyMode: LatencyMode = LatencyMode.GAMING_VIDEO_LOW_LATENCY,
    val activeOutputRoute: AudioOutputRoute =
        AudioOutputRoute(
            routeType = RouteType.PHONE_SPEAKER,
            deviceName = "Built-in Speaker",
            label = "Routing to Phone Speaker",
        ),
    val detectedDevices: List<DiscoveredDevice> = emptyList(),
    val isScanning: Boolean = false,
    val localEndpoints: List<LocalNetworkEndpoint> = emptyList(),
    val manualIpInput: String = "",
    val manualPortInput: String = AudioProtocol.DEFAULT_STREAM_PORT.toString(),
    val receiverState: ReceiverBridgeState = ReceiverBridgeState(),
    val senderState: SenderStreamState = SenderStreamState(),
    val webSyncState: WebSyncServerState = WebSyncServerState(),
)

class AudioBridgeViewModel(application: Application) : AndroidViewModel(application) {
    private val locator = AudioBridgeLocator.getInstance(application)
    private val prefsRepo = locator.preferencesRepository
    private val discoveryService = locator.discoveryService
    private val outputMonitor = locator.outputMonitor
    private val receiverEngine = locator.receiverEngine
    private val senderService = locator.senderService
    private val webSyncServer = locator.webSyncServer

    private val localEndpoints = MutableStateFlow(NetworkUtils.getLocalEndpoints())
    private val manualIpInput = MutableStateFlow("")
    private val manualPortInput = MutableStateFlow(AudioProtocol.DEFAULT_STREAM_PORT.toString())

    val uiState: StateFlow<AudioBridgeUiState> =
        combine(
            prefsRepo.preferencesFlow,
            outputMonitor.activeRoute,
            discoveryService.detectedDevices,
            discoveryService.isScanning,
            localEndpoints,
            manualIpInput,
            manualPortInput,
            receiverEngine.state,
            senderService.state,
            webSyncServer.state,
        ) { values ->
            val prefs = values[0] as AudioBridgePreferences
            val route = values[1] as AudioOutputRoute
            @Suppress("UNCHECKED_CAST")
            val devices = values[2] as List<DiscoveredDevice>
            val scanning = values[3] as Boolean
            @Suppress("UNCHECKED_CAST")
            val endpoints = values[4] as List<LocalNetworkEndpoint>
            val manualIp = values[5] as String
            val manualPort = values[6] as String
            val rxState = values[7] as ReceiverBridgeState
            val txState = values[8] as SenderStreamState
            val webState = values[9] as WebSyncServerState

            AudioBridgeUiState(
                latencyMode = prefs.latencyMode,
                activeOutputRoute = route,
                detectedDevices = devices,
                isScanning = scanning,
                localEndpoints = endpoints,
                manualIpInput = manualIp,
                manualPortInput = manualPort,
                receiverState = rxState,
                senderState = txState,
                webSyncState = webState,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AudioBridgeUiState(),
        )

    init {
        discoveryService.startDiscovery()
        webSyncServer.start()
        viewModelScope.launch {
            prefsRepo.preferencesFlow.collect { prefs ->
                receiverEngine.updateLatencyMode(prefs.latencyMode)
                senderService.updateLatencyMode(prefs.latencyMode)
                if (manualIpInput.value.isBlank() && prefs.lastTargetIp.isNotBlank()) {
                    manualIpInput.value = prefs.lastTargetIp
                }
            }
        }
    }

    fun setLatencyMode(mode: LatencyMode) {
        receiverEngine.updateLatencyMode(mode)
        senderService.updateLatencyMode(mode)
        viewModelScope.launch {
            prefsRepo.setLatencyMode(mode)
        }
    }

    fun setReceiverVolume(volume: Float) {
        receiverEngine.setVolume(volume)
    }

    fun updateReceiverRoomCredentials(roomCode: String, securityPin: String) {
        receiverEngine.updateRoomCredentials(roomCode, securityPin)
    }

    fun verifyReceiverRoomPin() {
        val currentSender = senderService.state.value
        val host = manualIpInput.value.trim()
        val port = manualPortInput.value.toIntOrNull()?.coerceIn(1024, 65535)
            ?: AudioProtocol.DEFAULT_STREAM_PORT
        receiverEngine.verifyPinWithSender(
            senderHost = host,
            senderPort = port,
            expectedLocalRoom = currentSender.roomCode,
            expectedLocalPin = currentSender.securityPin,
        )
    }

    fun dismissReceiverPinAlert() {
        receiverEngine.dismissPinAlert()
    }

    fun regenerateSenderRoomCode() {
        senderService.regenerateRoomCode()
    }

    fun regenerateSenderPin() {
        senderService.regenerateSecurityPin()
    }

    fun updateSenderPin(pin: String) {
        senderService.updateSecurityPin(pin)
    }

    fun toggleWebSyncServer() {
        if (webSyncServer.state.value.isRunning) {
            webSyncServer.stop()
        } else {
            refreshNetworkEndpoints()
            webSyncServer.start()
        }
    }

    fun startReceiverBridge() {
        refreshNetworkEndpoints()
        outputMonitor.refreshRoute()
        val port = manualPortInput.value.toIntOrNull()?.coerceIn(1024, 65535)
            ?: AudioProtocol.DEFAULT_STREAM_PORT
        ReceiverBridgeForegroundService.start(getApplication(), port)
    }

    fun stopReceiverBridge() {
        ReceiverBridgeForegroundService.stop(getApplication())
    }

    fun toggleLoopbackDemo() {
        outputMonitor.refreshRoute()
        if (receiverEngine.state.value.status == StreamStatus.IDLE) {
            ReceiverBridgeForegroundService.start(getApplication(), AudioProtocol.DEFAULT_STREAM_PORT)
        }
        receiverEngine.toggleLoopbackDemo()
    }

    fun updateManualIp(ip: String) {
        manualIpInput.value = ip
    }

    fun updateManualPort(port: String) {
        manualPortInput.value = port.filter { it.isDigit() }.take(5)
    }

    fun setSenderSourceMode(sourceMode: SenderSourceMode) {
        senderService.updateSourceMode(sourceMode)
    }

    fun connectAndStreamTo(
        host: String,
        port: Int = manualPortInput.value.toIntOrNull()?.coerceIn(1024, 65535)
            ?: AudioProtocol.DEFAULT_STREAM_PORT,
        deviceName: String? = null,
    ) {
        manualIpInput.value = host
        viewModelScope.launch {
            prefsRepo.setLastTargetIp(host)
        }
        senderService.startStreaming(
            targetHost = host,
            targetPort = port,
            targetDeviceName = deviceName,
        )
    }

    fun stopSenderStream() {
        senderService.stop()
    }

    fun refreshDiscovery() {
        refreshNetworkEndpoints()
        discoveryService.refreshDiscovery()
    }

    fun refreshNetworkEndpoints() {
        localEndpoints.value = NetworkUtils.getLocalEndpoints()
        outputMonitor.refreshRoute()
    }

    override fun onCleared() {
        discoveryService.stopDiscovery()
        super.onCleared()
    }
}
