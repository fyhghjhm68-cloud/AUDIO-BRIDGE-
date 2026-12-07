package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.audio.AudioBridgeUiState
import com.example.audio.LatencyMode
import com.example.audio.StreamStatus
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ConsoleOutline
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceElevated
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.OnElectricCyan
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReceiverBridgeScreen(
    uiState: AudioBridgeUiState,
    onBack: () -> Unit,
    onStartBridge: () -> Unit,
    onStopBridge: () -> Unit,
    onToggleLoopbackDemo: () -> Unit,
    onSelectLatencyMode: (LatencyMode) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onRoomCredentialsChange: (roomCode: String, pin: String) -> Unit,
    onVerifyPinClick: () -> Unit,
    onDismissPinAlert: () -> Unit,
    onOpenDesktopGuide: () -> Unit,
) {
    val context = LocalContext.current
    val rx = uiState.receiverState
    val isActive = rx.status == StreamStatus.LISTENING || rx.status == StreamStatus.STREAMING
    val isStreaming = rx.status == StreamStatus.STREAMING

    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { _ ->
            // Start foreground bridge regardless; notification simply won't show if user declines
            onStartBridge()
        }

    fun launchBridgeWithPermissionCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onStartBridge()
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Speaker / Bridge",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("receiver_back_button"),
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
                        Text("PC Setup", style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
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
                item {
                    AudioOutputRouteBanner(
                        route = uiState.activeOutputRoute,
                        isStreaming = isStreaming,
                    )
                }

                item {
                    WaveformTelemetryCard(
                        waveformBars = rx.waveformSamples,
                        latencyMs = if (isActive) rx.totalBridgeLatencyMs else uiState.latencyMode.baseTargetMs,
                        bitrateKbps = rx.bitrateKbps,
                        jitterMs = rx.jitterStats.measuredJitterMs,
                        isActive = isStreaming,
                        accentColor = ElectricCyan,
                        latencyLabel =
                            when {
                                isStreaming -> "LIVE BRIDGE LATENCY"
                                isActive -> "TARGET BUFFER LATENCY"
                                else -> "BRIDGE STANDBY"
                            },
                    )
                }

                item {
                    ReceiverRoomPinCard(
                        roomCode = rx.enteredRoomCode,
                        securityPin = rx.enteredSecurityPin,
                        pinAuthStatus = rx.pinAuthStatus,
                        pinErrorAlert = rx.pinErrorAlert,
                        onCredentialsChange = onRoomCredentialsChange,
                        onVerifyPinClick = onVerifyPinClick,
                    )
                }

                item {
                    VolumeControlCard(
                        volume = rx.volume,
                        onVolumeChange = onVolumeChange,
                        accentColor = ElectricCyan,
                    )
                }

                // Foreground Lock-Screen Status & Primary Toggle
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isActive) SignalEmeraldContainer.copy(alpha = 0.55f) else ConsoleSurface,
                        border =
                            BorderStroke(
                                1.dp,
                                if (isActive) SignalEmerald.copy(alpha = 0.5f) else ConsoleOutline,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (isActive) Icons.Filled.CheckCircle else Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = if (isActive) SignalEmerald else ElectricCyan,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text =
                                        when {
                                            isStreaming -> "Connected to ${rx.connectedPeerAddress}"
                                            isActive -> "Listening on UDP :${rx.listenPort} (Lock-Screen Safe)"
                                            else -> "Start Bridge to keep audio playing when locked"
                                        },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkPrimary,
                                )
                            }

                            if (rx.errorMessage != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AlertCoralContainer,
                                ) {
                                    Text(
                                        text = rx.errorMessage,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AlertCoral,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = {
                                        if (isActive) onStopBridge() else launchBridgeWithPermissionCheck()
                                    },
                                    colors =
                                        ButtonDefaults.buttonColors(
                                            containerColor = if (isActive) AlertCoral else ElectricCyan,
                                            contentColor = if (isActive) InkPrimary else OnElectricCyan,
                                        ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .height(52.dp)
                                            .testTag("toggle_receiver_bridge_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PowerSettingsNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isActive) "Stop Bridge" else "Start Bridge",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    )
                                }

                                OutlinedButton(
                                    onClick = onToggleLoopbackDemo,
                                    border =
                                        BorderStroke(
                                            1.dp,
                                            if (rx.isLoopbackDemoActive) SignalEmerald else ConsoleOutline,
                                        ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier =
                                        Modifier
                                            .height(52.dp)
                                            .testTag("loopback_test_button"),
                                ) {
                                    Icon(
                                        imageVector =
                                            if (rx.isLoopbackDemoActive) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = if (rx.isLoopbackDemoActive) SignalEmerald else ElectricCyan,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (rx.isLoopbackDemoActive) "Stop Test" else "Test Audio",
                                        color = InkPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    LatencyModeSelector(
                        selectedMode = uiState.latencyMode,
                        currentTargetMs = rx.jitterStats.targetDelayMs,
                        onModeSelected = onSelectLatencyMode,
                    )
                }

                item {
                    AdaptiveJitterBufferMeter(
                        stats = rx.jitterStats,
                        accentColor = ElectricCyan,
                        isSenderView = false,
                    )
                }

                // Local Network IP Endpoints for Desktop Connection
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = ConsoleSurface,
                        border = BorderStroke(1.dp, ConsoleOutline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "LOCAL NETWORK RECEIVER ADDRESSES",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                            )
                            if (uiState.localEndpoints.isEmpty()) {
                                Text(
                                    text = "No active Wi-Fi, Hotspot, or USB Tethering interface detected.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = InkSecondary,
                                )
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    uiState.localEndpoints.forEach { ep ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = ConsoleSurfaceElevated,
                                            border = BorderStroke(1.dp, ConsoleOutline),
                                            modifier =
                                                Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        val clipboard =
                                                            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                        clipboard.setPrimaryClip(
                                                            ClipData.newPlainText("IP", ep.ipAddress),
                                                        )
                                                        Toast.makeText(
                                                            context,
                                                            "Copied ${ep.ipAddress}",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                    },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "${ep.interfaceLabel}: ${ep.ipAddress}:${rx.listenPort}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = ElectricCyan,
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Icon(
                                                    imageVector = Icons.Filled.ContentCopy,
                                                    contentDescription = stringResource(R.string.cd_copy_ip),
                                                    tint = InkSecondary,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (rx.pinErrorAlert != null) {
        AlertDialog(
            onDismissRequest = onDismissPinAlert,
            containerColor = ConsoleSurface,
            titleContentColor = AlertCoral,
            textContentColor = InkPrimary,
            title = { Text("Incorrect Security PIN") },
            text = { Text(rx.pinErrorAlert) },
            confirmButton = {
                TextButton(onClick = onDismissPinAlert) {
                    Text("OK", color = ElectricCyan)
                }
            },
        )
    }
}
