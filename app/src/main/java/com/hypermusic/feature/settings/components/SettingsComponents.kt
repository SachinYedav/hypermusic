package com.hypermusic.feature.settings.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.ChevronDown
import com.hypermusic.core.designsystem.icon.ChevronRight
import com.hypermusic.core.designsystem.icon.ExternalLink
import com.hypermusic.core.utils.Logger
import java.util.Locale
import kotlin.math.abs

private const val SETTINGS_DISABLED_ALPHA = 0.42f

enum class SettingsRowAction {
    None,
    Navigate,
    Picker,
    External
}

private data class SettingsRowColors(
    val content: Color,
    val muted: Color
)

@Composable
private fun settingsRowColors(enabled: Boolean): SettingsRowColors = if (enabled) {
    SettingsRowColors(
        content = MaterialTheme.colorScheme.onBackground,
        muted = MaterialTheme.colorScheme.onSurfaceVariant
    )
} else {
    SettingsRowColors(
        content = MaterialTheme.colorScheme.onBackground.copy(alpha = SETTINGS_DISABLED_ALPHA),
        muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = SETTINGS_DISABLED_ALPHA)
    )
}

private fun SettingsRowAction.trailingIcon(): ImageVector? = when (this) {
    SettingsRowAction.None -> null
    SettingsRowAction.Navigate -> AppIcons.ChevronRight
    SettingsRowAction.Picker -> AppIcons.ChevronDown
    SettingsRowAction.External -> AppIcons.ExternalLink
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScaffold(
    title: String,
    onNavigateBack: () -> Unit,
    isScrolled: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "settingsSubScreenDividerAlpha"
    )

    ScreenWrapper(disableSafeAreaTop = true) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 800.dp)
                    .fillMaxSize()
            ) {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = AppIcons.ArrowLeft,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (isScrolled) MaterialTheme.colorScheme.background else Color.Transparent,
                        scrolledContainerColor = MaterialTheme.colorScheme.background
                    )
                )

                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = dividerAlpha },
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                )

                content()
            }
        }
    }
}

@Composable
fun SettingsGroupHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title.uppercase(Locale.ROOT),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp)
    )
}

@Composable
fun SettingsDivider(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp
) {
    HorizontalDivider(
        modifier = modifier.padding(horizontal = horizontalPadding),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outline
    )
}

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    valueLabel: String? = null,
    action: SettingsRowAction = SettingsRowAction.Navigate,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true
) {
    val colors = settingsRowColors(enabled)
    val clickableModifier = if (onClick != null && enabled) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }
    val trailingIcon = if (onClick != null) action.trailingIcon() else null

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickableModifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = if (subtitle != null) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.content
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted
                )
            }
        }
        if (valueLabel != null || trailingIcon != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 12.dp)
            ) {
                if (valueLabel != null) {
                    Text(
                        text = valueLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                    if (trailingIcon != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
                if (trailingIcon != null) {
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = if (action == SettingsRowAction.External) "Opens external page" else null,
                        tint = colors.muted.copy(alpha = if (enabled) 0.7f else SETTINGS_DISABLED_ALPHA),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true
) {
    val colors = settingsRowColors(enabled)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = if (subtitle != null) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.content
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            modifier = Modifier.scale(0.85f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

@Composable
fun SettingsInlineActionRow(
    title: String,
    subtitle: String,
    buttonText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = settingsRowColors(enabled)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.content
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                modifier = Modifier.padding(top = 4.dp, end = 8.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onClick,
            enabled = enabled
        ) {
            Text(buttonText)
        }
    }
}

object SettingsOptions {
    val themeModes = listOf(
        SelectionOption("system", "System Default"),
        SelectionOption("light", "Light"),
        SelectionOption("dark", "Dark")
    )

    val streamQualities = listOf(
        SelectionOption("data_saver", "Data Saver (Low)"),
        SelectionOption("normal", "Standard (~128kbps)"),
        SelectionOption("high", "High (Best Available)")
    )

    val cellularStreamQualities = listOf(
        SelectionOption("same", "Same as Wi-Fi"),
        SelectionOption("data_saver", "Data Saver (Low)"),
        SelectionOption("normal", "Standard (~128kbps)"),
        SelectionOption("high", "High (Best Available)")
    )

    val downloadQualities = listOf(
        SelectionOption("data_saver", "Data Saver (Low)"),
        SelectionOption("normal", "Standard (~128kbps)"),
        SelectionOption("high", "High (Best Available)")
    )

    val podcastSpeeds = listOf(
        SelectionOption("0.75", "0.75x"),
        SelectionOption("1.0", "1.0x (Normal)"),
        SelectionOption("1.25", "1.25x"),
        SelectionOption("1.5", "1.5x"),
        SelectionOption("1.75", "1.75x"),
        SelectionOption("2.0", "2.0x")
    )

    val loudnessLevels = listOf(
        SelectionOption("150", "Subtle (+1.5 dB)"),
        SelectionOption("250", "Balanced (+2.5 dB)"),
        SelectionOption("500", "Strong (+5.0 dB)"),
        SelectionOption("800", "Maximum (+8.0 dB)")
    )

    val cacheLimits = listOf(
        SelectionOption("100", "100 MB"),
        SelectionOption("200", "200 MB"),
        SelectionOption("500", "500 MB"),
        SelectionOption("1024", "1 GB")
    )

    val languages = listOf(
        SelectionOption("auto", "System Default"),
        SelectionOption("en", "English"),
        SelectionOption("hi", "Hindi"),
        SelectionOption("es", "Spanish"),
        SelectionOption("ja", "Japanese"),
        SelectionOption("fr", "French"),
        SelectionOption("de", "German"),
        SelectionOption("ko", "Korean")
    )

    val regions = listOf(
        SelectionOption("auto", "System Default"),
        SelectionOption("US", "United States"),
        SelectionOption("IN", "India"),
        SelectionOption("GB", "United Kingdom"),
        SelectionOption("JP", "Japan"),
        SelectionOption("BR", "Brazil"),
        SelectionOption("CA", "Canada"),
        SelectionOption("FR", "France")
    )

    fun qualityLabel(id: String): String = when (id) {
        "same" -> "Same as Wi-Fi"
        "data_saver" -> "Low"
        "normal" -> "Standard"
        "high" -> "High"
        else -> "Standard"
    }

    fun themeLabel(mode: String): String = when (mode) {
        "light" -> "Light"
        "dark" -> "Dark"
        else -> "System Default"
    }

    fun podcastSpeedLabel(speed: Float): String = when {
        abs(speed - 0.75f) < 0.01f -> "0.75x"
        abs(speed - 1.25f) < 0.01f -> "1.25x"
        abs(speed - 1.75f) < 0.01f -> "1.75x"
        else -> String.format(Locale.ROOT, "%.1fx", speed)
    }

    fun loudnessOptionId(gainMb: Int): String = when {
        gainMb <= 200 -> "150"
        gainMb <= 375 -> "250"
        gainMb <= 650 -> "500"
        else -> "800"
    }

    fun loudnessLevelLabel(gainMb: Int): String = when (loudnessOptionId(gainMb)) {
        "150" -> "Subtle"
        "250" -> "Balanced"
        "500" -> "Strong"
        "800" -> "Maximum"
        else -> "Balanced"
    }

    fun languageLabel(id: String): String =
        languages.find { it.id == id }?.label ?: "System Default"

    fun regionLabel(id: String): String =
        regions.find { it.id == id }?.label ?: "System Default"
}

fun openAppSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Logger.e("SettingsComponents", "Failed to open app settings", e)
    }
}

fun openExternalUrl(context: Context, url: String) {
    if (url.isBlank()) return
    try {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Logger.e("SettingsComponents", "Failed to open external URL: $url", e)
    }
}
