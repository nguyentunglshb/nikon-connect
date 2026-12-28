package com.example.n_control.ui.liveview

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.n_control.R
import com.example.n_control.ui.connection.ShutterControl
import com.example.n_control.ui.theme.NControlTheme
import com.example.n_control.viewmodel.CaptureStatus
import com.example.n_control.viewmodel.LiveViewDisplayState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Màn hình Live View toàn màn hình (T16):
 * - Nền đen trung tính `#000000` (`NControlTheme.colors.liveViewBackground`).
 * - Decode JPEG ngoài main thread bằng [DoubleBufferedLiveViewDecoder] (tái sử dụng 2 Bitmap).
 * - Hiển thị FPS (`tnum`), giữ sáng màn hình (`keepScreenOn`), chạm để ẩn/hiện điều khiển.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun LiveViewScreen(
    cameraTitle: String,
    displayState: LiveViewDisplayState,
    captureStatus: CaptureStatus,
    autofocusEnabled: Boolean,
    isCameraBusy: Boolean,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onCapture: () -> Unit,
    onAutofocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    val view = LocalView.current
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = previous
        }
    }

    val decoder = remember { DoubleBufferedLiveViewDecoder() }
    val decodeDispatcher = remember { Dispatchers.Default.limitedParallelism(1) }
    val latestDisplayState by rememberUpdatedState(displayState)
    var renderedFrame by remember { mutableStateOf<RenderedLiveViewFrame?>(null) }
    var overlayVisible by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        onDispose {
            renderedFrame = null
            decoder.reset()
        }
    }

    // Một coroutine duy nhất + conflate(): chỉ decode khung mới nhất tuần tự, không bao giờ race trên inBitmap.
    LaunchedEffect(Unit) {
        snapshotFlow { latestDisplayState.latestFrame to latestDisplayState.isStreaming }
            .conflate()
            .collect { (frame, streaming) ->
                if (frame == null) {
                    if (!streaming) {
                        renderedFrame = null
                    }
                    return@collect
                }
                val decoded = withContext(decodeDispatcher) {
                    decoder.decode(frame)
                }
                if (decoded != null) {
                    renderedFrame = decoded
                }
            }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(NControlTheme.colors.liveViewBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { overlayVisible = !overlayVisible }
            )
    ) {
        val isLandscape = maxWidth >= 480.dp && maxWidth > maxHeight

        // Lớp ảnh Live View chiếm toàn màn hình, giữ đúng tỷ lệ gốc
        val frameToDraw = renderedFrame
        if (frameToDraw != null) {
            Image(
                bitmap = frameToDraw.image,
                contentDescription = stringResource(R.string.live_view_feed_description, cameraTitle),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else if (displayState.errorDetail == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface
                )
                Text(
                    text = stringResource(R.string.live_view_waiting_frame),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Thông báo lỗi stream (luôn hiện kể cả khi overlay đang ẩn)
        val errorDetail = displayState.errorDetail
        if (errorDetail != null) {
            LiveViewErrorOverlay(
                detail = errorDetail,
                onRetry = onRetry,
                onClose = onClose,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            )
        }

        // Thanh thông tin trên (Close + tên máy + FPS + kích thước khung)
        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            LiveViewTopBar(
                cameraTitle = cameraTitle,
                fps = displayState.fps,
                resolution = frameToDraw?.let { "${it.width}×${it.height}" },
                onClose = onClose
            )
        }

        // Cụm nút chụp nhanh (cạnh phải khi xoay ngang, đáy dưới khi dọc)
        AnimatedVisibility(
            visible = overlayVisible && errorDetail == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (isLandscape) Alignment.CenterEnd else Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.76f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.widthIn(max = if (isLandscape) 248.dp else 360.dp)
            ) {
                ShutterControl(
                    captureStatus = captureStatus,
                    autofocusEnabled = autofocusEnabled,
                    onCapture = onCapture,
                    onAutofocusChange = onAutofocusChange,
                    controlsEnabled = displayState.isStreaming && !isCameraBusy,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun LiveViewTopBar(
    cameraTitle: String,
    fps: Double,
    resolution: String?,
    onClose: () -> Unit
) {
    val fpsText = remember(fps) { String.format(Locale.US, "%.1f", fps) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onClose,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.76f),
                contentColor = MaterialTheme.colorScheme.onBackground
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        ) {
            Text(
                text = stringResource(R.string.live_view_action_close),
                style = MaterialTheme.typography.labelLarge
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.background.copy(alpha = 0.76f),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.weight(1f, fill = false)
        ) {
            Text(
                text = cameraTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.background.copy(alpha = 0.76f),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.live_view_fps_badge, fpsText),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (resolution != null) {
                    Text(
                        text = resolution,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveViewErrorOverlay(
    detail: String,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.widthIn(max = 360.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.connection_live_view_failed),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onClose,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(text = stringResource(R.string.live_view_action_close))
                }
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(text = stringResource(R.string.connection_action_retry))
                }
            }
        }
    }
}

@Preview(name = "LiveView Waiting - Landscape", showBackground = true, widthDp = 800, heightDp = 390)
@Composable
private fun LiveViewWaitingPreview() {
    NControlTheme(darkTheme = true) {
        LiveViewScreen(
            cameraTitle = "Nikon Zf",
            displayState = LiveViewDisplayState(isOpen = true, isStreaming = true, fps = 29.4),
            captureStatus = CaptureStatus.Idle,
            autofocusEnabled = true,
            isCameraBusy = false,
            onClose = {},
            onRetry = {},
            onCapture = {},
            onAutofocusChange = {}
        )
    }
}
