package com.example.n_control.ui.connection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.n_control.R
import com.example.n_control.ptp.DeviceInfo
import com.example.n_control.ui.theme.NControlTheme
import com.example.n_control.viewmodel.CaptureStatus
import com.example.n_control.viewmodel.ConnectionErrorReason
import com.example.n_control.viewmodel.ConnectionState
import com.example.n_control.viewmodel.LiveViewStatus

@Composable
fun ConnectionScreen(
    state: ConnectionState,
    onRefresh: () -> Unit,
    onDisconnect: () -> Unit,
    onCapture: () -> Unit = {},
    onAutofocusChange: (Boolean) -> Unit = {},
    onToggleLiveView: () -> Unit = {},
    onGrabLiveViewFrame: () -> Unit = {},
    onOpenLiveView: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            val isLandscape = maxWidth >= 480.dp && maxWidth > maxHeight
            if (isLandscape) {
                LandscapeConnectionLayout(
                    state = state,
                    onRefresh = onRefresh,
                    onDisconnect = onDisconnect,
                    onCapture = onCapture,
                    onAutofocusChange = onAutofocusChange,
                    onToggleLiveView = onToggleLiveView,
                    onGrabLiveViewFrame = onGrabLiveViewFrame,
                    onOpenLiveView = onOpenLiveView
                )
            } else {
                PortraitConnectionLayout(
                    state = state,
                    onRefresh = onRefresh,
                    onDisconnect = onDisconnect,
                    onCapture = onCapture,
                    onAutofocusChange = onAutofocusChange,
                    onToggleLiveView = onToggleLiveView,
                    onGrabLiveViewFrame = onGrabLiveViewFrame,
                    onOpenLiveView = onOpenLiveView
                )
            }
        }
    }
}

@Composable
private fun PortraitConnectionLayout(
    state: ConnectionState,
    onRefresh: () -> Unit,
    onDisconnect: () -> Unit,
    onCapture: () -> Unit,
    onAutofocusChange: (Boolean) -> Unit,
    onToggleLiveView: () -> Unit,
    onGrabLiveViewFrame: () -> Unit,
    onOpenLiveView: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            ConnectionHeader(state = state)
            ConnectionStateBody(state = state)
        }

        Spacer(modifier = Modifier.height(16.dp))

        ConnectionActions(
            state = state,
            onRefresh = onRefresh,
            onDisconnect = onDisconnect,
            onCapture = onCapture,
            onAutofocusChange = onAutofocusChange,
            onToggleLiveView = onToggleLiveView,
            onGrabLiveViewFrame = onGrabLiveViewFrame,
            onOpenLiveView = onOpenLiveView
        )
    }
}

@Composable
private fun LandscapeConnectionLayout(
    state: ConnectionState,
    onRefresh: () -> Unit,
    onDisconnect: () -> Unit,
    onCapture: () -> Unit,
    onAutofocusChange: (Boolean) -> Unit,
    onToggleLiveView: () -> Unit,
    onGrabLiveViewFrame: () -> Unit,
    onOpenLiveView: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1.25f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
        ) {
            ConnectionHeader(state = state)
            ConnectionStateBody(state = state)
        }

        Column(
            modifier = Modifier
                .weight(0.75f)
                .widthIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
        ) {
            ConnectionActions(
                state = state,
                onRefresh = onRefresh,
                onDisconnect = onDisconnect,
                onCapture = onCapture,
                onAutofocusChange = onAutofocusChange,
                onToggleLiveView = onToggleLiveView,
                onGrabLiveViewFrame = onGrabLiveViewFrame,
                onOpenLiveView = onOpenLiveView
            )
        }
    }
}

@Composable
private fun ConnectionHeader(state: ConnectionState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        StatusBadge(state = state)
    }
}

@Composable
private fun StatusBadge(state: ConnectionState) {
    val (labelRes, dotColor, containerColor, textColor) = when (state) {
        ConnectionState.Disconnected -> StatusBadgeStyle(
            labelRes = R.string.connection_status_disconnected,
            dotColor = MaterialTheme.colorScheme.onSurfaceVariant,
            containerColor = MaterialTheme.colorScheme.surface,
            textColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
        is ConnectionState.WaitingPermission -> StatusBadgeStyle(
            labelRes = R.string.connection_status_waiting_permission,
            dotColor = MaterialTheme.colorScheme.primary,
            containerColor = MaterialTheme.colorScheme.surface,
            textColor = MaterialTheme.colorScheme.onSurface
        )
        is ConnectionState.Connecting -> StatusBadgeStyle(
            labelRes = R.string.connection_status_connecting,
            dotColor = MaterialTheme.colorScheme.primary,
            containerColor = MaterialTheme.colorScheme.surface,
            textColor = MaterialTheme.colorScheme.onSurface
        )
        is ConnectionState.Connected -> StatusBadgeStyle(
            labelRes = R.string.connection_status_connected,
            dotColor = MaterialTheme.colorScheme.primary,
            containerColor = MaterialTheme.colorScheme.surface,
            textColor = MaterialTheme.colorScheme.onSurface
        )
        is ConnectionState.Error -> StatusBadgeStyle(
            labelRes = R.string.connection_status_error,
            dotColor = MaterialTheme.colorScheme.error,
            containerColor = MaterialTheme.colorScheme.errorContainer,
            textColor = MaterialTheme.colorScheme.onErrorContainer
        )
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color = dotColor, shape = CircleShape)
            )
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelMedium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class StatusBadgeStyle(
    val labelRes: Int,
    val dotColor: Color,
    val containerColor: Color,
    val textColor: Color
)

@Composable
private fun ConnectionStateBody(state: ConnectionState) {
    when (state) {
        ConnectionState.Disconnected -> DisconnectedContent()
        is ConnectionState.WaitingPermission -> WaitingPermissionContent(state)
        is ConnectionState.Connecting -> ConnectingContent(state)
        is ConnectionState.Connected -> ConnectedContent(state)
        is ConnectionState.Error -> ErrorContent(state)
    }
}

@Composable
private fun DisconnectedContent() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StatusHeroRow(
            title = stringResource(R.string.connection_disconnected_title),
            subtitle = stringResource(R.string.connection_disconnected_body),
            icon = {
                UsbCableGlyph(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        )

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ChecklistItem(text = stringResource(R.string.connection_checklist_cable))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                ChecklistItem(text = stringResource(R.string.connection_checklist_power))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                ChecklistItem(text = stringResource(R.string.connection_checklist_usb_mode))
            }
        }
    }
}

@Composable
private fun ChecklistItem(text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 8.dp)
                .size(6.dp)
                .background(
                    color = MaterialTheme.colorScheme.primary,
                    shape = CircleShape
                )
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun WaitingPermissionContent(state: ConnectionState.WaitingPermission) {
    StatusHeroRow(
        title = stringResource(R.string.connection_permission_title),
        subtitle = stringResource(R.string.connection_permission_body, state.deviceName),
        icon = {
            UsbCableGlyph(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        }
    )
}

@Composable
private fun ConnectingContent(state: ConnectionState.Connecting) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StatusHeroRow(
            title = stringResource(R.string.connection_connecting_title, state.deviceName),
            subtitle = stringResource(R.string.connection_connecting_body),
            icon = {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface
                )
            }
        )
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surface
        )
    }
}

@Composable
private fun ConnectedContent(state: ConnectionState.Connected) {
    val unknown = stringResource(R.string.connection_value_unknown)
    val firmware = state.firmwareVersion.ifEmpty { unknown }
    val serial = state.serialNumber.ifEmpty { unknown }
    val liveViewStatus = if (state.supportsLiveView) {
        stringResource(R.string.connection_live_view_supported)
    } else {
        stringResource(R.string.connection_live_view_unavailable)
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StatusHeroRow(
            title = state.cameraTitle,
            subtitle = state.deviceName,
            icon = {
                CheckCircleGlyph(
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
        )

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CameraSpecRow(
                    label = stringResource(R.string.connection_label_firmware),
                    value = firmware,
                    tabular = true
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                CameraSpecRow(
                    label = stringResource(R.string.connection_label_serial),
                    value = serial,
                    tabular = true
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                CameraSpecRow(
                    label = stringResource(R.string.connection_label_live_view),
                    value = liveViewStatus,
                    highlight = state.supportsLiveView
                )
            }
        }

        LiveViewDiagnosticCard(status = state.liveViewStatus)
    }
}

@Composable
private fun LiveViewDiagnosticCard(status: LiveViewStatus) {
    when (status) {
        LiveViewStatus.Idle -> Unit
        LiveViewStatus.Busy -> {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surface
            )
        }
        is LiveViewStatus.FrameSaved -> {
            val offsetText = status.summary.jpegStartOffset?.toString()
                ?: stringResource(R.string.connection_value_unknown)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.connection_live_view_frame_info,
                            status.summary.totalBytes,
                            offsetText
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (status.summary.headerPreviewHex.isNotEmpty()) {
                        Text(
                            text = status.summary.headerPreviewHex,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (status.filePath.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.connection_live_view_saved_path,
                                status.filePath
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        is LiveViewStatus.Failed -> {
            val message = status.detail?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.connection_live_view_failed)
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun CameraSpecRow(
    label: String,
    value: String,
    tabular: Boolean = false,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = if (tabular) {
                MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum")
            } else {
                MaterialTheme.typography.bodyLarge
            },
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            color = if (highlight) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

@Composable
private fun ErrorContent(state: ConnectionState.Error) {
    val (titleRes, recoveryRes) = when (state.reason) {
        ConnectionErrorReason.PERMISSION_DENIED -> {
            R.string.connection_error_permission_title to R.string.connection_error_permission_recovery
        }
        ConnectionErrorReason.USB_OPEN_FAILED -> {
            R.string.connection_error_usb_open_title to R.string.connection_error_usb_open_recovery
        }
        ConnectionErrorReason.PROTOCOL_ERROR -> {
            R.string.connection_error_protocol_title to R.string.connection_error_protocol_recovery
        }
        ConnectionErrorReason.UNEXPECTED_ERROR -> {
            R.string.connection_error_unexpected_title to R.string.connection_error_unexpected_recovery
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StatusHeroRow(
            title = stringResource(titleRes),
            subtitle = stringResource(recoveryRes),
            icon = {
                ErrorCircleGlyph(
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(28.dp)
                )
            }
        )

        val detail = state.detail?.trim().orEmpty()
        if (detail.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusHeroRow(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ConnectionActions(
    state: ConnectionState,
    onRefresh: () -> Unit,
    onDisconnect: () -> Unit,
    onCapture: () -> Unit,
    onAutofocusChange: (Boolean) -> Unit,
    onToggleLiveView: () -> Unit,
    onGrabLiveViewFrame: () -> Unit,
    onOpenLiveView: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (state) {
            ConnectionState.Disconnected -> {
                Button(
                    onClick = onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                ) {
                    Text(
                        text = stringResource(R.string.connection_action_scan),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            is ConnectionState.WaitingPermission -> {
                Button(
                    onClick = onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                ) {
                    Text(
                        text = stringResource(R.string.connection_action_request_permission),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            is ConnectionState.Connecting -> {
                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = stringResource(R.string.connection_action_disconnect),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
            is ConnectionState.Connected -> {
                val isBusy = state.isCameraBusy
                ShutterControl(
                    captureStatus = state.captureStatus,
                    autofocusEnabled = state.autofocusEnabled,
                    onCapture = onCapture,
                    onAutofocusChange = onAutofocusChange,
                    controlsEnabled = !isBusy
                )
                if (state.supportsLiveView) {
                    Button(
                        onClick = onOpenLiveView,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.live_view_action_open_fullscreen),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onToggleLiveView,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (state.liveViewActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                            border = BorderStroke(
                                1.dp,
                                if (state.liveViewActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                }
                            )
                        ) {
                            Text(
                                text = stringResource(
                                    if (state.liveViewActive) {
                                        R.string.connection_live_view_stop
                                    } else {
                                        R.string.connection_live_view_start
                                    }
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onGrabLiveViewFrame,
                            enabled = state.liveViewActive && !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.onBackground
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                text = stringResource(R.string.connection_live_view_grab_frame),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onRefresh,
                        enabled = !isBusy,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = stringResource(R.string.connection_action_refresh),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = stringResource(R.string.connection_action_disconnect),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            is ConnectionState.Error -> {
                Button(
                    onClick = onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                ) {
                    Text(
                        text = stringResource(R.string.connection_action_retry),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun UsbCableGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val plugWidth = size.width * 0.46f
        val plugHeight = size.height * 0.34f
        val plugLeft = (size.width - plugWidth) / 2f
        val plugTop = size.height * 0.28f

        // Đầu cắm USB-C
        drawRoundRect(
            color = color,
            topLeft = Offset(plugLeft, plugTop),
            size = Size(plugWidth, plugHeight),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = stroke
        )
        // Chân tiếp xúc phía trên
        val tipWidth = plugWidth * 0.62f
        val tipLeft = (size.width - tipWidth) / 2f
        drawRect(
            color = color,
            topLeft = Offset(tipLeft, size.height * 0.12f),
            size = Size(tipWidth, plugTop - size.height * 0.12f),
            style = stroke
        )
        // Dây cáp phía dưới
        val centerX = size.width / 2f
        drawLine(
            color = color,
            start = Offset(centerX, plugTop + plugHeight),
            end = Offset(centerX, size.height * 0.88f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun CheckCircleGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.dp.toPx()
        drawCircle(
            color = color,
            radius = size.minDimension * 0.42f,
            style = Stroke(width = strokeWidth)
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.30f, size.height * 0.52f),
            end = Offset(size.width * 0.45f, size.height * 0.66f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.45f, size.height * 0.66f),
            end = Offset(size.width * 0.72f, size.height * 0.36f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun ErrorCircleGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.dp.toPx()
        drawCircle(
            color = color,
            radius = size.minDimension * 0.42f,
            style = Stroke(width = strokeWidth)
        )
        val centerX = size.width / 2f
        drawLine(
            color = color,
            start = Offset(centerX, size.height * 0.28f),
            end = Offset(centerX, size.height * 0.56f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = color,
            radius = strokeWidth * 0.75f,
            center = Offset(centerX, size.height * 0.70f)
        )
    }
}

private val PreviewNikonZfInfo = DeviceInfo(
    standardVersion = 100,
    vendorExtensionId = 0x0000_000AL,
    vendorExtensionVersion = 100,
    vendorExtensionDesc = "microsoft.com: 1.0",
    functionalMode = 0,
    operationsSupported = setOf(0x1001, 0x1002, 0x9201),
    eventsSupported = emptySet(),
    devicePropertiesSupported = emptySet(),
    captureFormats = emptySet(),
    imageFormats = emptySet(),
    manufacturer = "Nikon Corporation",
    model = "Zf",
    deviceVersion = "V2.00",
    serialNumber = "3001234"
)

@Preview(name = "Disconnected - Dark", showBackground = true, widthDp = 390, heightDp = 800)
@Composable
private fun ConnectionDisconnectedPreview() {
    NControlTheme(darkTheme = true) {
        ConnectionScreen(
            state = ConnectionState.Disconnected,
            onRefresh = {},
            onDisconnect = {}
        )
    }
}

@Preview(name = "Connected - Dark Landscape", showBackground = true, widthDp = 800, heightDp = 390)
@Composable
private fun ConnectionConnectedLandscapePreview() {
    NControlTheme(darkTheme = true) {
        ConnectionScreen(
            state = ConnectionState.Connected(
                deviceName = "/dev/bus/usb/001/002",
                deviceInfo = PreviewNikonZfInfo
            ),
            onRefresh = {},
            onDisconnect = {}
        )
    }
}

@Preview(name = "Error - Dark", showBackground = true, widthDp = 390, heightDp = 800)
@Composable
private fun ConnectionErrorPreview() {
    NControlTheme(darkTheme = true) {
        ConnectionScreen(
            state = ConnectionState.Error(
                reason = ConnectionErrorReason.USB_OPEN_FAILED,
                detail = "Claim interface failed"
            ),
            onRefresh = {},
            onDisconnect = {}
        )
    }
}
