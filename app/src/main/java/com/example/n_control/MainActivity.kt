package com.example.n_control

import android.content.Intent
import android.graphics.Color
import android.hardware.usb.UsbManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import com.example.n_control.ui.connection.ConnectionScreen
import com.example.n_control.ui.liveview.LiveViewScreen
import com.example.n_control.ui.theme.NControlTheme
import com.example.n_control.viewmodel.ConnectionState
import com.example.n_control.viewmodel.ConnectionViewModel

class MainActivity : ComponentActivity() {

    private lateinit var connectionViewModel: ConnectionViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        connectionViewModel = ViewModelProvider(
            this,
            ConnectionViewModel.factory(application)
        )[ConnectionViewModel::class.java]

        setContent {
            NControlTheme(darkTheme = true) {
                val connectionState by connectionViewModel.state.collectAsState()
                val liveViewDisplay by connectionViewModel.liveViewDisplay.collectAsState()
                val connected = connectionState as? ConnectionState.Connected

                if (connected != null && liveViewDisplay.isOpen) {
                    LiveViewScreen(
                        cameraTitle = connected.cameraTitle,
                        displayState = liveViewDisplay,
                        captureStatus = connected.captureStatus,
                        autofocusEnabled = connected.autofocusEnabled,
                        isCameraBusy = connected.isCameraBusy,
                        onClose = connectionViewModel::stopLiveViewStream,
                        onRetry = connectionViewModel::startLiveViewStream,
                        onCapture = { connectionViewModel.capturePhoto() },
                        onAutofocusChange = connectionViewModel::setAutofocus
                    )
                } else {
                    ConnectionScreen(
                        state = connectionState,
                        onRefresh = { connectionViewModel.refreshConnection(forceReconnect = true) },
                        onDisconnect = connectionViewModel::disconnect,
                        onCapture = { connectionViewModel.capturePhoto() },
                        onAutofocusChange = connectionViewModel::setAutofocus,
                        onToggleLiveView = connectionViewModel::toggleLiveView,
                        onGrabLiveViewFrame = connectionViewModel::grabLiveViewFrame,
                        onOpenLiveView = connectionViewModel::startLiveViewStream
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Chỉ xử lý khi Activity nhận ACTION_USB_DEVICE_ATTACHED (xem docs/LESSONS.md)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            connectionViewModel.refreshConnection(forceReconnect = false)
        }
    }
}
