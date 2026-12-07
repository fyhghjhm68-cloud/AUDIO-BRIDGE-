package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.AudioOutputRoute
import com.example.audio.DeviceRole
import com.example.audio.DiscoveredDevice
import com.example.audio.JitterBufferStats
import com.example.audio.LatencyMode
import com.example.audio.PinAuthStatus
import com.example.audio.RouteType
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ConsoleOutline
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceElevated
import com.example.ui.theme.ConsoleSurfaceHigh
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.OnElectricCyan
import com.example.ui.theme.OnWarmAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.WarmAmber
import com.example.ui.theme.WarmAmberContainer
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AudioOutputRouteBanner(
    route: AudioOutputRoute,
    isStreaming: Boolean,
    modifier: Modifier = Modifier,
) {
    val accentColor =
        when (route.routeType) {
            RouteType.BLUETOOTH_A2DP -> SignalEmerald
            RouteType.WIRED_OR_USB -> ElectricCyan
            RouteType.PHONE_SPEAKER -> WarmAmber
        }
    val containerColor =
        when (route.routeType) {
            RouteType.BLUETOOTH_A2DP -> SignalEmeraldContainer.copy(alpha = 0.65f)
            RouteType.WIRED_OR_USB -> ElectricCyanContainer.copy(alpha = 0.65f)
            RouteType.PHONE_SPEAKER -> ConsoleSurfaceElevated
        }
    val icon =
        when (route.routeType) {
            RouteType.BLUETOOTH_A2DP -> Icons.Filled.BluetoothAudio
            RouteType.WIRED_OR_USB -> Icons.Filled.Headphones
            RouteType.PHONE_SPEAKER -> Icons.Filled.Speaker
        }

    val pulseTransition = rememberInfiniteTransition(label = "route_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse_alpha",
    )

    Surface(
        modifier = modifier.fillMaxWidth().testTag("output_route_banner"),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(R.string.cd_output_device),
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ACTIVE AUDIO OUTPUT",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                )
                Text(
                    text = route.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (isStreaming) {
                                accentColor.copy(alpha = pulseAlpha)
                            } else {
                                accentColor.copy(alpha = 0.7f)
                            },
                        ),
            )
        }
    }
}

@Composable
fun LatencyModeSelector(
    selectedMode: LatencyMode,
    currentTargetMs: Int,
    onModeSelected: (LatencyMode) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = ElectricCyan,
) {
    Card(
        modifier = modifier.fillMaxWidth().testTag("latency_mode_selector"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        border = BorderStroke(1.dp, ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.section_jitter_buffer),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accentColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = "Target ${currentTargetMs} ms",
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LatencyModeOptionCard(
                    mode = LatencyMode.GAMING_VIDEO_LOW_LATENCY,
                    selected = selectedMode == LatencyMode.GAMING_VIDEO_LOW_LATENCY,
                    accentColor = ElectricCyan,
                    icon = Icons.Filled.Speed,
                    onClick = { onModeSelected(LatencyMode.GAMING_VIDEO_LOW_LATENCY) },
                    modifier = Modifier.weight(1f).testTag("mode_gaming_button"),
                )
                LatencyModeOptionCard(
                    mode = LatencyMode.MUSIC_STABILITY_FOCUS,
                    selected = selectedMode == LatencyMode.MUSIC_STABILITY_FOCUS,
                    accentColor = WarmAmber,
                    icon = Icons.Filled.MusicNote,
                    onClick = { onModeSelected(LatencyMode.MUSIC_STABILITY_FOCUS) },
                    modifier = Modifier.weight(1f).testTag("mode_music_button"),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = selectedMode.description,
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary,
            )
        }
    }
}

@Composable
private fun LatencyModeOptionCard(
    mode: LatencyMode,
    selected: Boolean,
    accentColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.16f) else ConsoleSurfaceElevated,
        animationSpec = spring(),
        label = "mode_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accentColor else ConsoleOutline,
        animationSpec = spring(),
        label = "mode_border",
    )

    Surface(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) accentColor else InkSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${mode.minBufferMs}–${mode.maxBufferMs} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) accentColor else InkMuted,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = mode.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) InkPrimary else InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun WaveformTelemetryCard(
    waveformBars: List<Float>,
    latencyMs: Int,
    bitrateKbps: Int,
    jitterMs: Float,
    isActive: Boolean,
    accentColor: Color,
    latencyLabel: String = "BRIDGE LATENCY",
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        border = BorderStroke(1.dp, if (isActive) accentColor.copy(alpha = 0.45f) else ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        text = latencyLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = if (isActive) "$latencyMs" else "--",
                            style = MaterialTheme.typography.displayLarge,
                            color = if (isActive) accentColor else InkMuted,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "ms",
                            style = MaterialTheme.typography.titleMedium,
                            color = InkSecondary,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TelemetryStat(
                        label = "JITTER",
                        value = String.format(Locale.US, "%.1f ms", jitterMs),
                    )
                    TelemetryStat(
                        label = "BITRATE",
                        value = if (bitrateKbps > 0) "$bitrateKbps kbps" else "48 kHz PCM",
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Canvas(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ConsoleSurfaceElevated)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                val count = waveformBars.size.coerceAtLeast(1)
                val gap = 4.dp.toPx()
                val totalGap = gap * (count - 1)
                val barWidth = ((size.width - totalGap) / count).coerceAtLeast(2f)
                val centerY = size.height / 2f

                waveformBars.forEachIndexed { index, amp ->
                    val clamped = if (isActive) amp.coerceIn(0.06f, 1f) else 0.06f
                    val barHeight = (size.height * clamped).coerceAtLeast(3.dp.toPx())
                    val x = index * (barWidth + gap)
                    val top = centerY - barHeight / 2f
                    drawRoundRect(
                        brush =
                            Brush.verticalGradient(
                                colors =
                                    if (isActive) {
                                        listOf(accentColor, accentColor.copy(alpha = 0.45f))
                                    } else {
                                        listOf(InkMuted.copy(alpha = 0.4f), InkMuted.copy(alpha = 0.2f))
                                    },
                            ),
                        topLeft = Offset(x, top),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = InkMuted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = InkPrimary,
        )
    }
}

@Composable
fun AdaptiveJitterBufferMeter(
    stats: JitterBufferStats,
    accentColor: Color,
    isSenderView: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val maxCeiling = stats.mode.maxBufferMs.toFloat().coerceAtLeast(1f)
    val fillFraction =
        if (isSenderView) {
            (stats.mode.frameDurationMs / 25f).coerceIn(0.15f, 1f)
        } else {
            (stats.currentFillMs / maxCeiling).coerceIn(0f, 1f)
        }

    Surface(
        modifier = modifier.fillMaxWidth().testTag("jitter_buffer_meter"),
        shape = RoundedCornerShape(16.dp),
        color = ConsoleSurface,
        border = BorderStroke(1.dp, ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isSenderView) "ADAPTIVE PACKET PACING" else "ADAPTIVE BUFFER FILL",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                )
                Text(
                    text =
                        if (isSenderView) {
                            "${stats.mode.frameDurationMs} ms/frame • ${stats.packetsSent} pkts"
                        } else {
                            "${stats.currentFillMs} ms / ${stats.targetDelayMs} ms target"
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { fillFraction },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = accentColor,
                trackColor = ConsoleSurfaceHigh,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (isSenderView) "Tx: ${stats.packetsSent}" else "Rx: ${stats.packetsReceived}",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                )
                Text(
                    text =
                        String.format(
                            Locale.US,
                            "Loss: %.2f%%",
                            stats.packetLossPercent,
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (stats.packetLossPercent > 2f) AlertCoral else InkSecondary,
                )
                if (!isSenderView) {
                    Text(
                        text = "Underruns: ${stats.underruns}",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                } else {
                    Text(
                        text = "Window: ${stats.mode.minBufferMs}–${stats.mode.maxBufferMs} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                }
            }
        }
    }
}

@Composable
fun DetectedDevicesSection(
    devices: List<DiscoveredDevice>,
    isScanning: Boolean,
    selectedHost: String?,
    onRefresh: () -> Unit,
    onDeviceClick: (DiscoveredDevice) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().testTag("detected_devices_section"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        border = BorderStroke(1.dp, ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.WifiTethering,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.section_detected_devices),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary,
                        )
                    }
                    Text(
                        text = "mDNS / Bonjour (_audiobridge._udp) • Real-time",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = ElectricCyan,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("rescan_devices_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.cd_rescan_devices),
                            tint = ElectricCyan,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (devices.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ConsoleSurfaceElevated,
                    border = BorderStroke(1.dp, ConsoleOutline.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lan,
                            contentDescription = null,
                            tint = InkMuted,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Scanning Wi-Fi, Hotspot & USB Tethering...",
                            style = MaterialTheme.typography.labelLarge,
                            color = InkPrimary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Start AudioBridge on your PC on the same network, or connect directly below using an IP address.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    devices.forEach { device ->
                        val isSelected = selectedHost == device.hostAddress
                        val roleColor =
                            if (device.role == DeviceRole.DESKTOP_HOST) WarmAmber else ElectricCyan
                        Surface(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onDeviceClick(device) }
                                    .testTag("detected_device_${device.hostAddress}"),
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) roleColor.copy(alpha = 0.14f) else ConsoleSurfaceElevated,
                            border = BorderStroke(1.dp, if (isSelected) roleColor else ConsoleOutline),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(roleColor.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector =
                                            if (device.role == DeviceRole.DESKTOP_HOST) {
                                                Icons.Filled.Computer
                                            } else {
                                                Icons.Filled.PhoneAndroid
                                            },
                                        contentDescription = device.role.label,
                                        tint = roleColor,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = InkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${device.hostAddress}:${device.port}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = InkSecondary,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ConsoleSurfaceHigh,
                                ) {
                                    Text(
                                        text = device.discoverySource.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = roleColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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

@Composable
fun ManualIpConnectCard(
    ipInput: String,
    portInput: String,
    isStreaming: Boolean,
    onIpChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        border = BorderStroke(1.dp, ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.manual_connect_title),
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "For USB Tethering or restricted enterprise Wi-Fi without mDNS",
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = ipInput,
                    onValueChange = onIpChange,
                    label = { Text("Target IPv4") },
                    placeholder = { Text("192.168.1.42") },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                        ),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = WarmAmber,
                            unfocusedBorderColor = ConsoleOutline,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary,
                        ),
                    modifier = Modifier.weight(2.2f).testTag("manual_ip_input"),
                )
                OutlinedTextField(
                    value = portInput,
                    onValueChange = onPortChange,
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions = KeyboardActions(onDone = { onConnectClick() }),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = WarmAmber,
                            unfocusedBorderColor = ConsoleOutline,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary,
                        ),
                    modifier = Modifier.weight(1f).testTag("manual_port_input"),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = if (isStreaming) onDisconnectClick else onConnectClick,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = if (isStreaming) AlertCoral else WarmAmber,
                        contentColor = if (isStreaming) InkPrimary else Color(0xFF2D1700),
                    ),
                shape = RoundedCornerShape(14.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("manual_connect_button"),
            ) {
                Text(
                    text = if (isStreaming) "Stop Streaming" else "Stream to IP Address",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@Composable
fun VolumeControlCard(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = ElectricCyan,
) {
    Surface(
        modifier = modifier.fillMaxWidth().testTag("volume_control_card"),
        shape = RoundedCornerShape(18.dp),
        color = ConsoleSurface,
        border = BorderStroke(1.dp, ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Output volume",
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "BRIDGE OUTPUT VOLUME",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                }
                Text(
                    text = "${(volume * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                )
            }
            Slider(
                value = volume,
                onValueChange = onVolumeChange,
                valueRange = 0f..1f,
                colors =
                    SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = ConsoleSurfaceHigh,
                    ),
                modifier = Modifier.fillMaxWidth().testTag("volume_slider"),
            )
        }
    }
}

@Composable
fun SenderRoomPinCard(
    roomCode: String,
    securityPin: String,
    authorizedCount: Int,
    lastAuthAlert: String?,
    onRegenerateRoom: () -> Unit,
    onRegeneratePin: () -> Unit,
    onPinChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().testTag("sender_room_pin_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = WarmAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Room Code & Security PIN",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (authorizedCount > 0) SignalEmeraldContainer else ConsoleSurfaceElevated,
                ) {
                    Text(
                        text = if (authorizedCount > 0) "$authorizedCount Verified" else "PIN Required",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (authorizedCount > 0) SignalEmerald else WarmAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ConsoleSurfaceElevated,
                    border = BorderStroke(1.dp, ConsoleOutline),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "ROOM CODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                            )
                            IconButton(
                                onClick = onRegenerateRoom,
                                modifier = Modifier.size(28.dp).testTag("regen_room_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "New Room Code",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = roomCode,
                            style = MaterialTheme.typography.headlineMedium,
                            color = ElectricCyan,
                            modifier = Modifier.testTag("sender_room_code_text"),
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ConsoleSurfaceElevated,
                    border = BorderStroke(1.dp, ConsoleOutline),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "SECURITY PIN",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                            )
                            IconButton(
                                onClick = onRegeneratePin,
                                modifier = Modifier.size(28.dp).testTag("regen_pin_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Randomize PIN",
                                    tint = WarmAmber,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        OutlinedTextField(
                            value = securityPin,
                            onValueChange = onPinChange,
                            singleLine = true,
                            placeholder = { Text("4 digits") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle =
                                MaterialTheme.typography.titleLarge.copy(
                                    color = WarmAmber,
                                    textAlign = TextAlign.Center,
                                ),
                            colors =
                                OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = WarmAmber,
                                    unfocusedBorderColor = ConsoleOutline,
                                ),
                            modifier = Modifier.fillMaxWidth().testTag("sender_pin_input"),
                        )
                    }
                }
            }

            if (lastAuthAlert != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AlertCoralContainer,
                    border = BorderStroke(1.dp, AlertCoral),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = lastAuthAlert,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AlertCoral,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else {
                Text(
                    text = "Share this 4-digit Room Code and editable Security PIN with the Phone Receiver to unlock audio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary,
                )
            }
        }
    }
}

@Composable
fun ReceiverRoomPinCard(
    roomCode: String,
    securityPin: String,
    pinAuthStatus: PinAuthStatus,
    pinErrorAlert: String?,
    onCredentialsChange: (roomCode: String, pin: String) -> Unit,
    onVerifyPinClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor =
        when (pinAuthStatus) {
            PinAuthStatus.VERIFIED -> SignalEmerald
            PinAuthStatus.REJECTED_INCORRECT_PIN -> AlertCoral
            PinAuthStatus.VERIFYING -> ElectricCyan
            PinAuthStatus.UNVERIFIED -> InkSecondary
        }

    Card(
        modifier = modifier.fillMaxWidth().testTag("receiver_room_pin_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        border = BorderStroke(1.dp, if (pinAuthStatus == PinAuthStatus.VERIFIED) SignalEmerald else ConsoleOutline),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector =
                            if (pinAuthStatus == PinAuthStatus.VERIFIED) {
                                Icons.Filled.VerifiedUser
                            } else {
                                Icons.Filled.Lock
                            },
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Room Code & Security PIN",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        text =
                            when (pinAuthStatus) {
                                PinAuthStatus.VERIFIED -> "Verified"
                                PinAuthStatus.REJECTED_INCORRECT_PIN -> "Blocked"
                                PinAuthStatus.VERIFYING -> "Checking"
                                PinAuthStatus.UNVERIFIED -> "Locked"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (pinErrorAlert != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AlertCoralContainer,
                    border = BorderStroke(1.dp, AlertCoral),
                    modifier = Modifier.fillMaxWidth().testTag("incorrect_pin_alert"),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = AlertCoral,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = pinErrorAlert,
                            style = MaterialTheme.typography.labelLarge,
                            color = AlertCoral,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = roomCode,
                    onValueChange = { onCredentialsChange(it, securityPin) },
                    label = { Text("4-Digit Room") },
                    placeholder = { Text("1234") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = ConsoleOutline,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary,
                        ),
                    modifier = Modifier.weight(1f).testTag("receiver_room_input"),
                )
                OutlinedTextField(
                    value = securityPin,
                    onValueChange = { onCredentialsChange(roomCode, it) },
                    label = { Text("4-Digit PIN") },
                    placeholder = { Text("0000") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = ConsoleOutline,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary,
                        ),
                    modifier = Modifier.weight(1f).testTag("receiver_pin_input"),
                )
            }

            Button(
                onClick = onVerifyPinClick,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = if (pinAuthStatus == PinAuthStatus.VERIFIED) SignalEmerald else ElectricCyan,
                        contentColor = OnElectricCyan,
                    ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("verify_pin_button"),
            ) {
                Text(
                    text =
                        if (pinAuthStatus == PinAuthStatus.VERIFIED) {
                            "PIN Verified • Stream Unlocked"
                        } else {
                            "Verify PIN & Unlock Stream"
                        },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

