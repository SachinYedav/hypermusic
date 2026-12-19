package com.hypermusic.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.X
import com.hypermusic.core.designsystem.theme.ShapeSm

/** Standard selectable chip with monochrome active state and optional loading outline. */
@Composable
fun AppChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    trailingContentDescription: String? = null,
    isLoading: Boolean = false,
    role: Role = Role.Tab
) {
    val backgroundColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceVariant,
        label = "ChipBgColor"
    )
    val contentColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
        label = "ChipTextColor"
    )

    Row(
        modifier = modifier
            .clip(ShapeSm)
            .background(backgroundColor)
            .selectable(
                selected = selected,
                role = role,
                onClick = onClick
            )
            .then(
                if (isLoading) {
                    Modifier
                        .chipLoadingBorder(contentColor)
                        .semantics { stateDescription = "Loading" }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = label,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.sp
            )
        )
        if (trailingIcon != null) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = trailingContentDescription,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/** Shows filter chips with the active chip first and a clear action. */
@Composable
fun <T> AppFilterChipsRow(
    chips: List<T>,
    activeChip: T?,
    onChipSelect: (T?) -> Unit,
    titleProvider: (T) -> String,
    modifier: Modifier = Modifier,
    isEqual: (T, T) -> Boolean = { a, b -> a == b },
    isLoading: Boolean = false,
    loadingChip: T? = null
) {
    if (chips.isEmpty()) return

    val scrollState = rememberScrollState()
    LaunchedEffect(activeChip) { scrollState.animateScrollTo(0) }

    val orderedChips = remember(chips, activeChip) {
        if (activeChip != null) {
            val otherChips = chips.filter { !isEqual(it, activeChip) }
            listOf(activeChip) + otherChips
        } else {
            chips
        }
    }

    val inactiveBg = MaterialTheme.colorScheme.surfaceVariant
    val loadingColor = MaterialTheme.colorScheme.onSurface

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (activeChip != null) {
            Box(
                modifier = Modifier
                    .clip(ShapeSm)
                    .background(inactiveBg)
                    .clickable { onChipSelect(null) }
                    .then(
                        if (isLoading && loadingChip == null) {
                            Modifier
                                .chipLoadingBorder(loadingColor)
                                .semantics { stateDescription = "Loading" }
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.X,
                    contentDescription = "Clear filter",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        orderedChips.forEach { chip ->
            val isSelected = activeChip != null && isEqual(activeChip, chip)
            AppChip(
                label = titleProvider(chip),
                selected = isSelected,
                onClick = { onChipSelect(if (isSelected) null else chip) },
                isLoading = isLoading && loadingChip != null && isEqual(loadingChip, chip)
            )
        }
    }
}
