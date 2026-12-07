package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.AudioBridgeUiState
import com.example.audio.DiscoveredDevice
import com.example.audio.LatencyMode
import com.example.audio.StreamStatus
import com.example.ui.theme.ConsoleOutline
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceElevated
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.WarmAmber

@Composable
fun HomeScreen(
    uiState: AudioBridgeUiState,
    onOpenSender: () -> Unit,
    onOpenReceiver: () -> Unit,
    onOpenWebSync: () -> Unit,
    onOpenDesktopGuide: () -> Unit,
    onSelectLatencyMode: (LatencyMode) -> Unit,
    onRefreshDevices: () -> Unit,
    onDeviceQuickConnect: (DiscoveredDevice) -> Unit,
) {
    val isRxActive =
        uiState.receiverState.status == StreamStatus.LISTENING ||
            uiState.receiverState.status == StreamStatus.STREAMING
    val isTxActive = uiState.senderState.status == StreamStatus.STREAMING
    val anyStreaming =
        uiState.receiverState.status == StreamStatus.STREAMING || isTxActive

    val activeLatencyMs =
        when {
            uiState.receiverState.status == StreamStatus.STREAMING ->
                uiState.receiverState.totalBridgeLatencyMs
            isTxActive ->
                (uiState.senderState.networkRttMs / 2).coerceAtLeast(1) +
                    uiState.senderState.sendIntervalMs
            else -> uiState.latencyMode.baseTargetMs
        }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    HomeTopHeader(
                        primaryIp = uiState.localEndpoints.firstOrNull()?.ipAddress,
                        primaryLabel = uiState.localEndpoints.firstOrNull()?.interfaceLabel,
                        onOpenDesktopGuide = onOpenDesktopGuide,
                    )
                }

                item {
                    AudioOutputRouteBanner(
                        route = uiState.activeOutputRoute,
                        isStreaming = anyStreaming,
                    )
                }

                item {
                    LiveStatusBar(
                        isRxActive = isRxActive,
                        isTxActive = isTxActive,
                        rxPeer = uiState.receiverState.connectedPeerAddress,
                        txTarget = uiState.senderState.targetDeviceName ?: uiState.senderState.targetHost,
                        latencyMs = activeLatencyMs,
                    )
                }

                // Two large launch buttons as requested
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HeroModeLaunchCard(
                            title = stringResource(R.string.action_act_as_bridge),
                            subtitle = stringResource(R.string.action_act_as_bridge_desc),
                            badge =
                                when (uiState.receiverState.status) {
                                    StreamStatus.STREAMING -> "BRIDGING AUDIO LIVE"
                                    StreamStatus.LISTENING -> "LISTENING ON :${uiState.receiverState.listenPort}"
                                    else -> "PHONE RECEIVER • LOCK-SCREEN READY"
                                },
                            icon = Icons.Filled.SpeakerGroup,
                            accentColor = ElectricCyan,
                            isActive = isRxActive,
                            onClick = onOpenReceiver,
                            modifier = Modifier.testTag("launch_bridge_button"),
                        )

                        HeroModeLaunchCard(
                            title = stringResource(R.string.action_send_audio),
                            subtitle = stringResource(R.string.action_send_audio_desc),
                            badge =
                                if (isTxActive) {
                                    "STREAMING TO ${uiState.senderState.targetHost}"
                                } else {
                                    "HOST SENDER • NO BLUETOOTH REQUIRED"
                                },
                            icon = Icons.Filled.Cast,
                            accentColor = WarmAmber,
                            isActive = isTxActive,
                            onClick = onOpenSender,
                            modifier = Modifier.testTag("launch_sender_button"),
                        )
                    }
                }

                item {
                    val primaryIp = uiState.localEndpoints.firstOrNull()?.ipAddress
                    val webUrl =
                        if (primaryIp != null) {
                            "http://$primaryIp:${uiState.webSyncState.port}"
                        } else {
                            "http://127.0.0.1:${uiState.webSyncState.port}"
                        }
                    WebSyncLaunchCard(
                        webUrl = webUrl,
                        isRunning = uiState.webSyncState.isRunning,
                        onClick = onOpenWebSync,
                    )
                }

                item {
                    val liveTarget =
                        if (isRxActive) {
                            uiState.receiverState.jitterStats.targetDelayMs
                        } else {
                            uiState.latencyMode.baseTargetMs
                        }
                    LatencyModeSelector(
                        selectedMode = uiState.latencyMode,
                        currentTargetMs = liveTarget,
                        onModeSelected = onSelectLatencyMode,
                    )
                }

                item {
                    DetectedDevicesSection(
                        devices = uiState.detectedDevices,
                        isScanning = uiState.isScanning,
                        selectedHost = uiState.senderState.targetHost.takeIf { isTxActive },
                        onRefresh = onRefreshDevices,
                        onDeviceClick = onDeviceQuickConnect,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeTopHeader(
    primaryIp: String?,
    primaryLabel: String?,
    onOpenDesktopGuide: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Image(
                painter = painterResource(id = R.drawable.ic_audiobridge_fg),
                contentDescription = "AudioBridge logo",
                modifier =
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ConsoleSurfaceElevated),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = InkPrimary,
                )
                Text(
                    text =
                        if (primaryIp != null) {
                            "$primaryLabel • $primaryIp"
                        } else {
                            stringResource(R.string.tagline_subtitle)
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ConsoleSurfaceElevated,
            border = BorderStroke(1.dp, ConsoleOutline),
            modifier =
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenDesktopGuide)
                    .testTag("desktop_guide_button"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Computer,
                    contentDescription = stringResource(R.string.cd_desktop_guide),
                    tint = WarmAmber,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "PC Guide",
                    style = MaterialTheme.typography.labelLarge,
                    color = InkPrimary,
                )
            }
        }
    }
}

@Composable
private fun LiveStatusBar(
    isRxActive: Boolean,
    isTxActive: Boolean,
    rxPeer: String?,
    txTarget: String,
    latencyMs: Int,
) {
    val statusColor =
        when {
            rxPeer != null || isTxActive -> SignalEmerald
            isRxActive -> ElectricCyan
            else -> InkSecondary
        }
    val statusText =
        when {
            rxPeer != null -> "Connected • Receiving from $rxPeer"
            isTxActive -> "Connected • Sending to $txTarget"
            isRxActive -> "Standby • Bridge listening for desktop stream"
            else -> "Ready • Select a mode or pick a detected device"
        }

    Surface(
        modifier = Modifier.fillMaxWidth().testTag("live_connection_status"),
        shape = RoundedCornerShape(14.dp),
        color = ConsoleSurface,
        border = BorderStroke(1.dp, ConsoleOutline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${latencyMs} ms",
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
            )
        }
    }
}

@Composable
private fun HeroModeLaunchCard(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    accentColor: Color,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(22.dp))
                .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = ConsoleSurface,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, accentColor.copy(alpha = if (isActive) 0.9f else 0.42f)),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.16f), ConsoleSurface),
                        ),
                    )
                    .padding(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(accentColor.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Box(
                    modifier =
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WebSyncLaunchCard(
    webUrl: String,
    isRunning: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onClick)
                .testTag("open_websync_button"),
        shape = RoundedCornerShape(18.dp),
        color = ConsoleSurface,
        border = BorderStroke(1.dp, if (isRunning) SignalEmerald.copy(alpha = 0.55f) else ConsoleOutline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SignalEmerald.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Language,
                    contentDescription = null,
                    tint = SignalEmerald,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Universal Web Sync (PC Browser ↔ Phone Browser)",
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                )
                Text(
                    text = if (isRunning) "$webUrl • Room Code & PIN" else "Start WebRTC / PeerJS browser portal",
                    style = MaterialTheme.typography.labelMedium,
                    color = SignalEmerald,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = SignalEmerald,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
