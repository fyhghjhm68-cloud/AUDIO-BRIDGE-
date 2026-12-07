package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.AudioProtocol
import com.example.audio.LocalNetworkEndpoint
import com.example.ui.theme.ConsoleOutline
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceElevated
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.OnElectricCyan
import com.example.ui.theme.WarmAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopCompanionSheet(
    endpoints: List<LocalNetworkEndpoint>,
    listenPort: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val primaryIp = endpoints.firstOrNull()?.ipAddress ?: "<PHONE_IP>"

    val desktopSnippet =
        """
        # Stream Desktop Audio -> AudioBridge Phone ($primaryIp:$listenPort)
        # Requires: pip install soundcard numpy zeroconf
        import socket, struct, time, numpy as np, soundcard as sc

        TARGET = ("$primaryIp", $listenPort)
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        mic = sc.get_microphone(id=str(sc.default_speaker().name), include_loopback=True)
        seq = 1
        with mic.recorder(samplerate=48000, channels=2, blocksize=240) as rec:
            while True:
                pcm = (np.clip(rec.record(240), -1.0, 1.0) * 32767).astype("<i2").tobytes()
                hdr = struct.pack(">2sBBiqIBB", b"\xabQ", 1, 1, seq, int(time.monotonic()*1e6), 48000, 2, 5)
                sock.sendto(hdr + pcm, TARGET)
                seq += 1
        """.trimIndent()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ConsoleSurface,
        contentColor = InkPrimary,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.desktop_companion_title),
                style = MaterialTheme.typography.headlineMedium,
                color = InkPrimary,
            )
            Text(
                text = "Your PC does not need Bluetooth hardware. Connect your phone & PC over Wi-Fi, Hotspot, or USB Tethering and stream 48 kHz 16-bit PCM to this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ConsoleSurfaceElevated,
                border = BorderStroke(1.dp, ConsoleOutline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "RECEIVER ENDPOINTS",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan,
                    )
                    if (endpoints.isEmpty()) {
                        Text(
                            text = "Connect to Wi-Fi, Hotspot, or USB Tethering to assign a local IP.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary,
                        )
                    } else {
                        endpoints.forEach { ep ->
                            Text(
                                text = "${ep.interfaceLabel}: ${ep.ipAddress}:$listenPort",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkPrimary,
                            )
                        }
                    }
                    Text(
                        text = "mDNS Service: ${AudioProtocol.MDNS_SERVICE_TYPE} • Format: 48kHz 16-bit Stereo PCM",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ConsoleSurfaceElevated,
                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Terminal,
                            contentDescription = null,
                            tint = WarmAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Desktop Loopback Streamer (Windows / macOS)",
                            style = MaterialTheme.typography.labelLarge,
                            color = WarmAmber,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = desktopSnippet,
                        style = MaterialTheme.typography.labelSmall,
                        color = InkPrimary,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    )
                }
            }

            Button(
                onClick = {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("AudioBridge Desktop Script", desktopSnippet))
                    Toast.makeText(context, "Desktop script copied", Toast.LENGTH_SHORT).show()
                },
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = OnElectricCyan,
                    ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Copy Desktop Sender Script")
            }
        }
    }
}
