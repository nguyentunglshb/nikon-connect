package com.example.n_control.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = TerracottaPrimary,
    onPrimary = OnTerracottaPrimary,
    primaryContainer = DarkSurface,
    onPrimaryContainer = TerracottaPrimary,
    secondary = DarkOnSurfaceVariant,
    onSecondary = OnTerracottaPrimary,
    secondaryContainer = DarkSurface,
    onSecondaryContainer = DarkOnBackground,
    tertiary = TerracottaPrimary,
    onTertiary = OnTerracottaPrimary,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = LiveViewCanvas,
    surfaceContainerLow = DarkBackground,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurface,
    surfaceContainerHighest = DarkSurface,
    outline = DarkOutline,
    outlineVariant = DarkOutline,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer
)

private val LightColorScheme = lightColorScheme(
    primary = TerracottaPrimary,
    onPrimary = OnTerracottaPrimary,
    primaryContainer = LightSurface,
    onPrimaryContainer = LightOnBackground,
    secondary = LightOnSurfaceVariant,
    onSecondary = LightBackground,
    secondaryContainer = LightSurface,
    onSecondaryContainer = LightOnBackground,
    tertiary = TerracottaPrimary,
    onTertiary = OnTerracottaPrimary,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurface,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightBackground,
    surfaceContainerLow = LightBackground,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurface,
    surfaceContainerHighest = LightSurface,
    outline = LightOutline,
    outlineVariant = LightOutline,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer
)

@Immutable
data class NControlExtendedColors(
    val liveViewBackground: Color = LiveViewCanvas,
    val recording: Color = RecordingRed,
    val onRecording: Color = OnRecordingRed
)

private val LocalNControlColors = staticCompositionLocalOf { NControlExtendedColors() }

object NControlTheme {
    val colors: NControlExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalNControlColors.current
}

/**
 * Material 3 theme for N-Control (see DESIGN.md).
 * Defaults to dark mode for the camera control surface; dynamic color is disabled
 * to preserve the warm terracotta palette.
 */
@Composable
fun NControlTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalNControlColors provides NControlExtendedColors()) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

@Composable
private fun ThemePreviewContent(title: String) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Nikon Zf — USB Connected",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "ISO 400 · f/2.0 · 1/125s",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {}) {
                            Text(text = "Capture")
                        }
                        Box(
                            modifier = Modifier
                                .background(
                                    color = NControlTheme.colors.recording,
                                    shape = RoundedCornerShape(20.dp)
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "REC 00:12",
                                style = MaterialTheme.typography.labelLarge,
                                color = NControlTheme.colors.onRecording
                            )
                        }
                    }
                    Text(
                        text = "USB error example",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Preview(name = "Dark - Control", showBackground = true)
@Composable
private fun NControlThemeDarkPreview() {
    NControlTheme(darkTheme = true) {
        ThemePreviewContent(title = "N-Control Dark (Default)")
    }
}

@Preview(name = "Light - Settings", showBackground = true)
@Composable
private fun NControlThemeLightPreview() {
    NControlTheme(darkTheme = false) {
        ThemePreviewContent(title = "N-Control Light (Settings)")
    }
}
