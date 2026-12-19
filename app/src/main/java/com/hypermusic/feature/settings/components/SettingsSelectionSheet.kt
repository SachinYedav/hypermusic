package com.hypermusic.feature.settings.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import com.hypermusic.core.designsystem.components.AppOptionSelectionSheet

@Immutable
data class SelectionOption(
    val id: String,
    val label: String
)

@Composable
fun SettingsSelectionSheet(
    visible: Boolean,
    onClose: () -> Unit,
    title: String,
    options: List<SelectionOption>,
    selectedValue: String,
    onSelect: (String) -> Unit
) {
    if (!visible) return

    val pairs = remember(options) { options.map { it.id to it.label } }
    AppOptionSelectionSheet(
        title = title,
        options = pairs,
        selectedId = selectedValue,
        onSelect = { id ->
            onSelect(id)
            onClose()
        },
        onDismiss = onClose
    )
}
