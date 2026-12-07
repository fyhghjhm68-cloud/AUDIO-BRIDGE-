package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.audio.AudioBridgeViewModel
import com.example.ui.screens.DesktopCompanionSheet
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ReceiverBridgeScreen
import com.example.ui.screens.SenderScreen
import com.example.ui.theme.AudioBridgeTheme

object AudioBridgeRoutes {
    const val ROUTE_HOME = "home"
    const val ROUTE_RECEIVER = "receiver_bridge"
    const val ROUTE_SENDER = "sender"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AudioBridgeTheme {
                val viewModel: AudioBridgeViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val navController = rememberNavController()
                var showDesktopGuide by remember { mutableStateOf(false) }

                NavHost(
                    navController = navController,
                    startDestination = AudioBridgeRoutes.ROUTE_HOME,
                ) {
                    composable(AudioBridgeRoutes.ROUTE_HOME) {
                        HomeScreen(
                            uiState = uiState,
                            onOpenSender = {
                                navController.navigate(AudioBridgeRoutes.ROUTE_SENDER)
                            },
                            onOpenReceiver = {
                                navController.navigate(AudioBridgeRoutes.ROUTE_RECEIVER)
                            },
                            onOpenDesktopGuide = { showDesktopGuide = true },
                            onSelectLatencyMode = viewModel::setLatencyMode,
                            onRefreshDevices = viewModel::refreshDiscovery,
                            onDeviceQuickConnect = { device ->
                                viewModel.connectAndStreamTo(
                                    host = device.hostAddress,
                                    port = device.port,
                                    deviceName = device.name,
                                )
                                navController.navigate(AudioBridgeRoutes.ROUTE_SENDER)
                            },
                        )
                    }

                    composable(AudioBridgeRoutes.ROUTE_RECEIVER) {
                        ReceiverBridgeScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onStartBridge = viewModel::startReceiverBridge,
                            onStopBridge = viewModel::stopReceiverBridge,
                            onToggleLoopbackDemo = viewModel::toggleLoopbackDemo,
                            onSelectLatencyMode = viewModel::setLatencyMode,
                            onOpenDesktopGuide = { showDesktopGuide = true },
                        )
                    }

                    composable(AudioBridgeRoutes.ROUTE_SENDER) {
                        SenderScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onSelectLatencyMode = viewModel::setLatencyMode,
                            onSelectSourceMode = viewModel::setSenderSourceMode,
                            onManualIpChange = viewModel::updateManualIp,
                            onManualPortChange = viewModel::updateManualPort,
                            onConnectToHost = viewModel::connectAndStreamTo,
                            onStopStream = viewModel::stopSenderStream,
                            onRefreshDevices = viewModel::refreshDiscovery,
                            onOpenDesktopGuide = { showDesktopGuide = true },
                        )
                    }
                }

                if (showDesktopGuide) {
                    DesktopCompanionSheet(
                        endpoints = uiState.localEndpoints,
                        listenPort = uiState.receiverState.listenPort,
                        onDismiss = { showDesktopGuide = false },
                    )
                }
            }
        }
    }
}
