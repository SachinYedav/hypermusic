package com.hypermusic.feature.mix

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.components.AppChip
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.RotateCcw
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.model.MAX_MIX_FILTERS
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.RadioChip

internal fun toggleMixFilter(
    current: List<String>,
    label: String,
    max: Int = MAX_MIX_FILTERS
): List<String>? = when {
    label in current -> current - label
    current.size >= max -> null
    else -> current + label
}

@Composable
internal fun MixAdjustContent(
    variety: MixVariety,
    discovery: MixDiscovery,
    availableFilterChips: List<RadioChip>,
    isLoadingFilters: Boolean,
    selectedFilterLabels: List<String>,
    onVarietyChange: (MixVariety) -> Unit,
    onDiscoveryChange: (MixDiscovery) -> Unit,
    onFilterToggle: (String) -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    isSubmitting: Boolean = false,
    errorMessage: String? = null,
    doneLabel: String = "Done"
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
        ) {
            MixAdjustControls(
                variety = variety,
                discovery = discovery,
                availableFilterChips = availableFilterChips,
                isLoadingFilters = isLoadingFilters,
                selectedFilterLabels = selectedFilterLabels,
                onVarietyChange = onVarietyChange,
                onDiscoveryChange = onDiscoveryChange,
                onFilterToggle = onFilterToggle,
                errorMessage = errorMessage
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        MixAdjustActionBar(
            isSubmitting = isSubmitting,
            onReset = onReset,
            onDone = onDone,
            doneLabel = doneLabel,
            modifier = Modifier
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MixAdjustControls(
    variety: MixVariety,
    discovery: MixDiscovery,
    availableFilterChips: List<RadioChip>,
    isLoadingFilters: Boolean,
    selectedFilterLabels: List<String>,
    onVarietyChange: (MixVariety) -> Unit,
    onDiscoveryChange: (MixDiscovery) -> Unit,
    onFilterToggle: (String) -> Unit,
    errorMessage: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = "Artist variety",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(12.dp))
        VarietySegmentedControl(
            selectedVariety = variety,
            onVarietySelected = onVarietyChange
        )

        Spacer(modifier = Modifier.height(28.dp))

        Text(
            text = "Music discovery",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(16.dp))
        DiscoveryToggleRow(
            selectedDiscovery = discovery,
            onDiscoverySelected = onDiscoveryChange
        )

        if (isLoadingFilters || availableFilterChips.isNotEmpty()) {
            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "Filters",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(12.dp))

            if (isLoadingFilters && availableFilterChips.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Text(
                        text = "Loading filters...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    availableFilterChips.forEach { chip ->
                        AppChip(
                            label = chip.title,
                            selected = chip.title in selectedFilterLabels,
                            onClick = { onFilterToggle(chip.title) }
                        )
                    }
                }
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                shape = ShapeLg,
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun VarietySegmentedControl(
    selectedVariety: MixVariety,
    onVarietySelected: (MixVariety) -> Unit
) {
    Surface(
        shape = ShapeFull,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MixVariety.entries.forEach { option ->
                val isSelected = option == selectedVariety
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    label = "VarietySegmentBg"
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "VarietySegmentText"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(ShapeFull)
                        .background(bgColor)
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onVarietySelected(option) }
                        )
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.displayLabel(),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = textColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private val DiscoverySelectedGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFFD7F5E3),
        Color(0xFFE8F7FF),
        Color(0xFFDDD8FF)
    ),
    start = Offset(0f, 0f),
    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
)
private val DiscoverySelectedIconInk = Color(0xFF101214)

@Composable
private fun DiscoveryToggleRow(
    selectedDiscovery: MixDiscovery,
    onDiscoverySelected: (MixDiscovery) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        MixDiscovery.entries.forEach { option ->
            val isSelected = option == selectedDiscovery
            val interactionSource = remember { MutableInteractionSource() }
            val selectedAlpha by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                label = "DiscoverySelectedAlpha"
            )
            val drawProgress = remember { Animatable(1f) }
            var wasSelected by remember { mutableStateOf(isSelected) }
            LaunchedEffect(isSelected) {
                if (isSelected && !wasSelected) {
                    drawProgress.snapTo(0f)
                    drawProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
                    )
                }
                wasSelected = isSelected
            }

            val iconColor by animateColorAsState(
                targetValue = if (isSelected) {
                    DiscoverySelectedIconInk
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(durationMillis = 220),
                label = "DiscoveryIconColor"
            )
            val labelColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(durationMillis = 200),
                label = "DiscoveryLabelColor"
            )
            val inactiveSurface = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            val inactiveBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .selectable(
                        selected = isSelected,
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = { onDiscoverySelected(option) }
                    )
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(inactiveSurface)
                        .border(
                            width = if (isSelected) 0.dp else 1.dp,
                            color = if (isSelected) Color.Transparent else inactiveBorder,
                            shape = CircleShape
                        )
                        .indication(
                            interactionSource = interactionSource,
                            indication = ripple(bounded = true)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = selectedAlpha }
                            .background(DiscoverySelectedGradient)
                    )
                    DiscoveryWaveIcon(
                        discovery = option,
                        color = iconColor,
                        drawProgress = { drawProgress.value },
                        modifier = Modifier.size(46.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = option.displayLabel(),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = labelColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DiscoveryWaveIcon(
    discovery: MixDiscovery,
    color: Color,
    drawProgress: () -> Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val progress = drawProgress().coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, size.height / 2f)
        val dim = size.minDimension
        val strokeWidth = dim * 0.032f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

        drawCircle(
            color = color,
            radius = dim * 0.055f,
            center = center,
            style = stroke
        )

        when (discovery) {
            MixDiscovery.FAMILIAR -> {
                val ringCount = 5
                for (i in 0 until ringCount) {
                    val stagger = (i * 0.09f)
                    val localProgress = ((progress - stagger) / (1f - stagger)).coerceIn(0f, 1f)
                    val scale = 0.86f + 0.14f * localProgress
                    val r = dim * (0.135f + i * 0.072f) * scale
                    val sweep = (66f + i * 6f) * (0.35f + 0.65f * localProgress)
                    val topLeft = Offset(center.x - r, center.y - r)
                    val arcSize = Size(r * 2f, r * 2f)
                    val alpha = 0.35f + 0.65f * localProgress

                    drawArc(
                        color = color.copy(alpha = alpha),
                        startAngle = -sweep / 2f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                    drawArc(
                        color = color.copy(alpha = alpha),
                        startAngle = 180f - sweep / 2f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                }
            }

            MixDiscovery.BLEND -> {
                val ringCount = 5
                val twistOffset = (1f - progress) * -22f
                for (i in 0 until ringCount) {
                    val stagger = i * 0.07f
                    val localProgress = ((progress - stagger) / (1f - stagger)).coerceIn(0f, 1f)
                    val r = dim * (0.14f + i * 0.073f)
                    val sweep = (74f + i * 3f) * (0.4f + 0.6f * localProgress)
                    val swirl = -18f + i * 6f + twistOffset * (1f - i * 0.1f)
                    val topLeft = Offset(center.x - r, center.y - r)
                    val arcSize = Size(r * 2f, r * 2f)
                    val alpha = 0.4f + 0.6f * localProgress

                    rotate(degrees = swirl, pivot = center) {
                        drawArc(
                            color = color.copy(alpha = alpha),
                            startAngle = -sweep / 2f - 6f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke
                        )
                        drawArc(
                            color = color.copy(alpha = alpha),
                            startAngle = 180f - sweep / 2f - 6f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke
                        )
                    }
                }
            }

            MixDiscovery.DISCOVER -> {
                val rings = listOf(
                    Triple(0.135f, listOf(10f to 130f, 185f to 125f), 1f),
                    Triple(0.205f, listOf(45f to 110f, 195f to 105f, 330f to 55f), -1f),
                    Triple(0.275f, listOf(115f to 140f, 290f to 125f), 1f),
                    Triple(0.345f, listOf(20f to 100f, 155f to 95f, 285f to 90f), -1f),
                    Triple(0.415f, listOf(80f to 115f, 235f to 110f), 1f)
                )
                rings.forEachIndexed { index, (radiusFactor, segments, dir) ->
                    val stagger = index * 0.06f
                    val localProgress = ((progress - stagger) / (1f - stagger)).coerceIn(0f, 1f)
                    val r = dim * radiusFactor
                    val topLeft = Offset(center.x - r, center.y - r)
                    val arcSize = Size(r * 2f, r * 2f)
                    val spin = (1f - progress) * -28f * dir
                    val alpha = 0.35f + 0.65f * localProgress

                    rotate(degrees = spin, pivot = center) {
                        segments.forEach { (start, sweep) ->
                            drawArc(
                                color = color.copy(alpha = alpha),
                                startAngle = start,
                                sweepAngle = sweep * (0.4f + 0.6f * localProgress),
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = stroke
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MixAdjustActionBar(
    isSubmitting: Boolean,
    onReset: () -> Unit,
    onDone: () -> Unit,
    doneLabel: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconButton(
            onClick = onReset,
            enabled = !isSubmitting,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Icon(
                imageVector = AppIcons.RotateCcw,
                contentDescription = "Reset adjustments",
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        Button(
            onClick = onDone,
            enabled = !isSubmitting,
            shape = ShapeFull,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
        ) {
            if (isSubmitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                    trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f)
                )
            } else {
                Text(
                    text = doneLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

internal fun MixVariety.displayLabel(): String = when (this) {
    MixVariety.LOW -> "Low"
    MixVariety.MEDIUM -> "Medium"
    MixVariety.HIGH -> "High"
}

internal fun MixDiscovery.displayLabel(): String = when (this) {
    MixDiscovery.FAMILIAR -> "Familiar"
    MixDiscovery.BLEND -> "Blend"
    MixDiscovery.DISCOVER -> "Discover"
}
