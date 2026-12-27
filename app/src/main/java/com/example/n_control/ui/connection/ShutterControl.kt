package com.example.n_control.ui.connection

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.n_control.R
import com.example.n_control.ui.theme.NControlTheme
import com.example.n_control.viewmodel.CaptureErrorReason
import com.example.n_control.viewmodel.CaptureStatus

/**
 * Cụm nút chụp chuẩn máy ảnh (Shutter Button) kèm công tắc AF/No AF và phản hồi trạng thái.
 * Tách thành component độc lập để tái sử dụng cho màn hình Live View ở M3/M4.
 */
@Composable
fun ShutterControl(
    captureStatus: CaptureStatus,
    autofocusEnabled: Boolean,
    onCapture: () -> Unit,
    onAutofocusChange: (Boolean) -> Unit,
    controlsEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val isCapturing = captureStatus is CaptureStatus.Capturing
    val interactive = controlsEnabled && !isCapturing

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CaptureFeedbackBanner(captureStatus = captureStatus)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AutofocusTogglePill(
                autofocusEnabled = autofocusEnabled,
                enabled = interactive,
                onToggle = { onAutofocusChange(!autofocusEnabled) }
            )

            ShutterButton(
                isCapturing = isCapturing,
                enabled = interactive,
                onClick = onCapture
            )
        }
    }
}

@Composable
private fun ShutterButton(
    isCapturing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val innerScale by animateFloatAsState(
        targetValue = when {
            isCapturing -> 0.86f
            isPressed -> 0.90f
            else -> 1f
        },
        label = "shutterInnerScale"
    )

    val label = stringResource(
        if (isCapturing) R.string.connection_action_capturing else R.string.connection_action_capture
    )
    val ringColor = if (!enabled) {
        MaterialTheme.colorScheme.outline
    } else {
        MaterialTheme.colorScheme.onBackground
    }
    val coreColor = if (isCapturing) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.primary
    }

    Box(
        modifier = Modifier
            .size(76.dp)
            .alpha(if (enabled || isCapturing) 1f else 0.5f)
            .clip(CircleShape)
            .border(width = 3.dp, color = ringColor, shape = CircleShape)
            .semantics { contentDescription = label }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                }
            )
            .padding(7.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(62.dp)
                .scale(innerScale)
                .background(color = coreColor, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (isCapturing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
private fun AutofocusTogglePill(
    autofocusEnabled: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    val containerColor = if (autofocusEnabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (autofocusEnabled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (autofocusEnabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }

    val label = stringResource(
        if (autofocusEnabled) R.string.connection_af_on else R.string.connection_af_off
    )

    Surface(
        onClick = onToggle,
        enabled = enabled,
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .defaultMinSize(minWidth = 76.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { stateDescription = label }
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CaptureFeedbackBanner(captureStatus: CaptureStatus) {
    when (captureStatus) {
        CaptureStatus.Idle -> {
            Text(
                text = stringResource(R.string.connection_capture_ready),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        is CaptureStatus.Capturing -> {
            val labelRes = if (captureStatus.autofocus) {
                R.string.connection_action_focusing_and_capturing
            } else {
                R.string.connection_action_capturing
            }
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
        }
        is CaptureStatus.Succeeded -> {
            Text(
                text = stringResource(R.string.connection_capture_succeeded, captureStatus.shotCount),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
        }
        is CaptureStatus.Failed -> {
            val headlineRes = when (captureStatus.reason) {
                CaptureErrorReason.DEVICE_BUSY -> R.string.connection_capture_error_busy
                CaptureErrorReason.PROTOCOL_ERROR -> R.string.connection_capture_error_protocol
                CaptureErrorReason.UNEXPECTED_ERROR -> R.string.connection_capture_failed
            }
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(headlineRes),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    val detail = captureStatus.detail?.trim().orEmpty()
                    if (detail.isNotEmpty()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Shutter Idle - Dark", showBackground = true)
@Composable
private fun ShutterIdlePreview() {
    NControlTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ShutterControl(
                captureStatus = CaptureStatus.Succeeded(shotCount = 3),
                autofocusEnabled = true,
                onCapture = {},
                onAutofocusChange = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Shutter Capturing - Dark", showBackground = true)
@Composable
private fun ShutterCapturingPreview() {
    NControlTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ShutterControl(
                captureStatus = CaptureStatus.Capturing(autofocus = true),
                autofocusEnabled = true,
                onCapture = {},
                onAutofocusChange = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Shutter Failed - Dark", showBackground = true)
@Composable
private fun ShutterFailedPreview() {
    NControlTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ShutterControl(
                captureStatus = CaptureStatus.Failed(
                    reason = CaptureErrorReason.PROTOCOL_ERROR,
                    detail = "Máy ảnh báo lỗi PTP 0xA004"
                ),
                autofocusEnabled = false,
                onCapture = {},
                onAutofocusChange = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
