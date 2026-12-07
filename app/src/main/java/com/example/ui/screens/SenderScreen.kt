package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.audio.AudioBridgeUiState
import com.example.audio.DiscoveredDevice
import com.example.audio.LatencyMode
import com.example.audio.SenderSourceMode
import com.example.audio.StreamStatus
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ConsoleOutline
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceElevated
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.WarmAmber
import com.example.ui.theme.WarmAmberContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SenderScreen(
    uiState: AudioBridgeUiState,
    onBack: () -> Unit,
    onSelectLatencyMode: (LatencyMode) -> Unit,
    onSelectSourceMode: (SenderSourceMode) -> Unit,
    onRegenerateRoomCode: () -> Unit,
    onRegeneratePin: () -> Unit,
    onUpdatePin: (String) -> Unit,
    onManualIpChange: (String) -> Unit,
    onManualPortChange: (String) -> Unit,
    onConnectToHost: (host: String, port: Int, name: String?) -> Unit,
    onStopStream: () -> Unit,
    onRefreshDevices: () -> Unit,
    onOpenDesktopGuide: () -> Unit,
) {
    val context = LocalContext.current
    val tx = uiState.senderState
    val isStreaming = tx.status == StreamStatus.STREAMING

    val micPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                onSelectSourceMode(SenderSourceMode.MICROPHONE_LINE_IN)
            }
        }

    fun selectSourceWithPermissionCheck(mode: SenderSourceMode) {
        if (mode == SenderSourceMode.MICROPHONE_LINE_IN &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            onSelectSourceMode(mode)
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Host / Audio Sender",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("sender_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = onOpenDesktopGuide,
                        border = BorderStroke(1.dp, ConsoleOutline),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 10.dp),
                    ) {
                        Text("PC Script", style = MaterialTheme.typography.labelLarge, color = WarmAmber)
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = ObsidianBg,
                        titleContentColor = InkPrimary,
                        navigationIconContentColor = InkPrimary,
                    ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Zero-Bluetooth Hardware Guarantee Badge
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WarmAmberContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BluetoothDisabled,
                                contentDescription = null,
                                tint = WarmAmber,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "No Bluetooth hardware or permissions required on Sender",
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkPrimary,
                            )
                        }
                    }
                }

                item {
                    val oneWayMs = ((tx.networkRttMs / 2) + tx.sendIntervalMs).coerceAtLeast(tx.sendIntervalMs)
                    WaveformTelemetryCard(
                        waveformBars = tx.waveformSamples,
                        latencyMs = if (isStreaming) oneWayMs else tx.sendIntervalMs,
                        bitrateKbps = tx.bitrateKbps,
                        jitterMs = tx.jitterStats.measuredJitterMs,
                        isActive = isStreaming,
                        accentColor = WarmAmber,
                        latencyLabel = if (isStreaming) "EST. SEND LATENCY" else "TX FRAME PACING",
                    )
                }

                item {
                    SenderRoomPinCard(
                        roomCode = tx.roomCode,
                        securityPin = tx.securityPin,
                        authorizedCount = tx.authorizedReceiverCount,
                        lastAuthAlert = tx.lastAuthAlert,
                        onRegenerateRoom = onRegenerateRoomCode,
                        onRegeneratePin = onRegeneratePin,
                        onPinChange = onUpdatePin,
                    )
                }

                if (tx.errorMessage != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AlertCoralContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = tx.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = AlertCoral,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                // Audio Capture Source Selector
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ConsoleSurface,
                        border = BorderStroke(1.dp, ConsoleOutline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "AUDIO INPUT SOURCE",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SenderSourceOption(
                                    title = SenderSourceMode.CALIBRATION_SYNTH.label,
                                    selected = tx.sourceMode == SenderSourceMode.CALIBRATION_SYNTH,
                                    icon = Icons.Filled.GraphicEq,
                                    onClick = { selectSourceWithPermissionCheck(SenderSourceMode.CALIBRATION_SYNTH) },
                                    modifier = Modifier.weight(1f).testTag("source_calibration_button"),
                                )
                                SenderSourceOption(
                                    title = SenderSourceMode.MICROPHONE_LINE_IN.label,
                                    selected = tx.sourceMode == SenderSourceMode.MICROPHONE_LINE_IN,
                                    icon = Icons.Filled.Mic,
                                    onClick = { selectSourceWithPermissionCheck(SenderSourceMode.MICROPHONE_LINE_IN) },
                                    modifier = Modifier.weight(1f).testTag("source_mic_button"),
                                )
                            }
                            Text(
                                text = tx.sourceMode.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkSecondary,
                            )
                        }
                    }
                }

                item {
                    LatencyModeSelector(
                        selectedMode = uiState.latencyMode,
                        currentTargetMs = tx.jitterStats.targetDelayMs,
                        onModeSelected = onSelectLatencyMode,
                        accentColor = WarmAmber,
                    )
                }

                item {
                    AdaptiveJitterBufferMeter(
                        stats = tx.jitterStats,
                        accentColor = WarmAmber,
                        isSenderView = true,
                    )
                }

                item {
                    DetectedDevicesSection(
                        devices = uiState.detectedDevices,
                        isScanning = uiState.isScanning,
                        selectedHost = tx.targetHost.takeIf { isStreaming },
                        onRefresh = onRefreshDevices,
                        onDeviceClick = { device: DiscoveredDevice ->
                            onConnectToHost(device.hostAddress, device.port, device.name)
                        },
                    )
                }

                item {
                    ManualIpConnectCard(
                        ipInput = uiState.manualIpInput,
                        portInput = uiState.manualPortInput,
                        isStreaming = isStreaming,
                        onIpChange = onManualIpChange,
                        onPortChange = onManualPortChange,
                        onConnectClick = {
                            val port = uiState.manualPortInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 49150
                            onConnectToHost(uiState.manualIpInput, port, null)
                        },
                        onDisconnectClick = onStopStream,
                    )
                }
            }
        }
    }
}

@Composable
private fun SenderSourceOption(
    title: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) WarmAmber.copy(alpha = 0.16f) else ConsoleSurfaceElevated,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) WarmAmber else ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) WarmAmber else InkSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) InkPrimary else InkSecondary,
            )
        }
    }
}
