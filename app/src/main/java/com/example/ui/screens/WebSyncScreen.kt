package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PowerSettingsNew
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.audio.AudioBridgeUiState
import com.example.ui.theme.AlertCoral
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
import com.example.ui.theme.WarmAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebSyncScreen(
    uiState: AudioBridgeUiState,
    onBack: () -> Unit,
    onToggleWebServer: () -> Unit,
) {
    val context = LocalContext.current
    val webState = uiState.webSyncState
    val primaryIp = uiState.localEndpoints.firstOrNull()?.ipAddress
    val lanUrl = if (primaryIp != null) "http://$primaryIp:${webState.port}" else "http://127.0.0.1:${webState.port}"
    val localLoopbackUrl = "http://127.0.0.1:${webState.port}"
    var showEmbeddedWebApp by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Universal Web Sync", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showEmbeddedWebApp) showEmbeddedWebApp = false else onBack()
                        },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("websync_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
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
        if (showEmbeddedWebApp) {
            EmbeddedWebSyncView(
                url = localLoopbackUrl,
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            )
        } else {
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
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (webState.isRunning) SignalEmeraldContainer.copy(alpha = 0.55f) else ConsoleSurface,
                            border =
                                BorderStroke(
                                    1.dp,
                                    if (webState.isRunning) SignalEmerald.copy(alpha = 0.55f) else ConsoleOutline,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.Language,
                                        contentDescription = null,
                                        tint = if (webState.isRunning) SignalEmerald else ElectricCyan,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (webState.isRunning) "Web Sync Server Live" else "Web Sync Server Stopped",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = InkPrimary,
                                        )
                                        Text(
                                            text = "Active rooms: ${webState.activeRoomsCount} • Port ${webState.port}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = InkSecondary,
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ConsoleSurfaceElevated,
                                    border = BorderStroke(1.dp, ConsoleOutline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "OPEN THIS URL ON DESKTOP & PHONE BROWSERS",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan,
                                        )
                                        Text(
                                            text = lanUrl,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = InkPrimary,
                                            modifier = Modifier.testTag("websync_url_text"),
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = {
                                            val clipboard =
                                                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(ClipData.newPlainText("AudioBridge Web URL", lanUrl))
                                            Toast.makeText(context, "Copied $lanUrl", Toast.LENGTH_SHORT).show()
                                        },
                                        colors =
                                            ButtonDefaults.buttonColors(
                                                containerColor = ElectricCyan,
                                                contentColor = OnElectricCyan,
                                            ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f).height(48.dp),
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Copy URL", fontWeight = FontWeight.Bold)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(lanUrl)),
                                                )
                                            }
                                        },
                                        border = BorderStroke(1.dp, ConsoleOutline),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f).height(48.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.OpenInBrowser,
                                            contentDescription = null,
                                            tint = ElectricCyan,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Open Browser", color = InkPrimary)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = { showEmbeddedWebApp = true },
                                        enabled = webState.isRunning,
                                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.5f)),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f).height(48.dp).testTag("open_embedded_web_button"),
                                    ) {
                                        Text("Launch In-App Web UI", color = WarmAmber)
                                    }

                                    OutlinedButton(
                                        onClick = onToggleWebServer,
                                        border = BorderStroke(1.dp, if (webState.isRunning) AlertCoral else SignalEmerald),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.height(48.dp).testTag("toggle_web_server_button"),
                                    ) {
                                        Icon(
                                            Icons.Filled.PowerSettingsNew,
                                            contentDescription = null,
                                            tint = if (webState.isRunning) AlertCoral else SignalEmerald,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (webState.isRunning) "Stop" else "Start",
                                            color = InkPrimary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = ConsoleSurface,
                            border = BorderStroke(1.dp, ConsoleOutline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "HOW BROWSER ↔ BROWSER SYNC WORKS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WarmAmber,
                                )
                                Text(
                                    text = "1. Open $lanUrl on your Windows PC browser (no Bluetooth needed) and select \"Send Desktop Audio\".\n" +
                                        "2. Share your screen with \"Share system audio\" checked — video is automatically stripped to send pure system audio over WebRTC/PeerJS.\n" +
                                        "3. Open the same URL on your Android phone connected to your boAt Bluetooth speaker, tap \"Act as Speaker / Bridge\", and enter the 4-digit Room Code & Security PIN.\n" +
                                        "4. Tip for Desktop Chrome on local HTTP: if getDisplayMedia prompts for secure origin, allow $lanUrl in chrome://flags/#unsafely-treat-insecure-origin-as-secure.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = InkSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbeddedWebSyncView(
    url: String,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                keepScreenOn = true
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = WebViewClient()
                webChromeClient =
                    object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            request?.grant(request.resources)
                        }
                    }
                loadUrl(url)
            }
        },
    )
}
