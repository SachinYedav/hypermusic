package com.hypermusic.feature.stats.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.components.AppChip
import com.hypermusic.core.designsystem.components.AppDropdownMenu
import com.hypermusic.core.designsystem.components.AppDropdownMenuItem
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.Calendar
import com.hypermusic.core.designsystem.icon.ChevronDown
import com.hypermusic.core.designsystem.theme.AccentBlue
import com.hypermusic.core.designsystem.theme.DarkGreen
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.model.DailyListenStat
import com.hypermusic.core.model.HourlyListenStat
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.feature.stats.StatsFormatters
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun rememberCurrentLocalDate(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = LocalDate.now()
                if (now != today) {
                    today = now
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return today
}

@Composable
internal fun StatsPeriodFilterRow(
    selectedPeriod: StatsPeriod,
    availablePastYears: List<Int>,
    availableActiveMonths: List<YearMonth>,
    onSelectPeriod: (StatsPeriod) -> Unit,
    modifier: Modifier = Modifier
) {
    var isDropdownOpen by remember { mutableStateOf(false) }
    var showDateRangePicker by remember { mutableStateOf(false) }

    val today = rememberCurrentLocalDate()
    val currentMonth = remember(today) { YearMonth.from(today) }
    val lastWeekendRange = remember(today) {
        val lastSunday = today.with(TemporalAdjusters.previous(DayOfWeek.SUNDAY))
        StatsPeriod.CustomRange(lastSunday.minusDays(2), lastSunday)
    }
    val lastMonthPeriod = remember(currentMonth) {
        val prev = currentMonth.minusMonths(1)
        StatsPeriod.Month(prev.year, prev.monthValue)
    }
    val earlierActiveMonths = remember(availableActiveMonths, currentMonth, lastMonthPeriod) {
        availableActiveMonths
            .filter { it < currentMonth && !(it.year == lastMonthPeriod.year && it.monthValue == lastMonthPeriod.month) }
            .take(6)
    }
    val isArchiveOrCustomSelected = selectedPeriod !is StatsPeriod.Preset

    if (showDateRangePicker) {
        StatsDateRangePickerDialog(
            initialRange = selectedPeriod as? StatsPeriod.CustomRange,
            onDismiss = { showDateRangePicker = false },
            onConfirmRange = { range ->
                showDateRangePicker = false
                onSelectPeriod(range)
            }
        )
    }

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "archive_or_custom_chip") {
            Box {
                AppChip(
                    label = if (isArchiveOrCustomSelected) {
                        StatsFormatters.formatPeriodLabel(selectedPeriod)
                    } else {
                        "Date range"
                    },
                    selected = isArchiveOrCustomSelected,
                    onClick = { isDropdownOpen = true },
                    leadingIcon = AppIcons.Calendar,
                    trailingIcon = AppIcons.ChevronDown,
                    trailingContentDescription = "Select custom date or archive period",
                    role = Role.Button
                )

                AppDropdownMenu(
                    expanded = isDropdownOpen,
                    onDismissRequest = { isDropdownOpen = false },
                    minWidth = 220.dp
                ) {
                    AppDropdownMenuItem(
                        label = "Last weekend (${StatsFormatters.formatPeriodLabel(lastWeekendRange)})",
                        isSelected = selectedPeriod == lastWeekendRange,
                        onClick = {
                            isDropdownOpen = false
                            onSelectPeriod(lastWeekendRange)
                        }
                    )
                    AppDropdownMenuItem(
                        label = "Last month (${StatsFormatters.formatMonthLabel(lastMonthPeriod.year, lastMonthPeriod.month)})",
                        isSelected = selectedPeriod == lastMonthPeriod,
                        onClick = {
                            isDropdownOpen = false
                            onSelectPeriod(lastMonthPeriod)
                        }
                    )

                    if (earlierActiveMonths.isNotEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                        )
                        earlierActiveMonths.forEach { ym ->
                            val monthPeriod = StatsPeriod.Month(ym.year, ym.monthValue)
                            AppDropdownMenuItem(
                                label = StatsFormatters.formatMonthLabel(ym.year, ym.monthValue, fullMonth = true),
                                isSelected = selectedPeriod == monthPeriod,
                                onClick = {
                                    isDropdownOpen = false
                                    onSelectPeriod(monthPeriod)
                                }
                            )
                        }
                    }

                    if (availablePastYears.isNotEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                        )
                        availablePastYears.forEach { year ->
                            val yearPeriod = StatsPeriod.Year(year)
                            AppDropdownMenuItem(
                                label = "$year",
                                isSelected = selectedPeriod == yearPeriod,
                                onClick = {
                                    isDropdownOpen = false
                                    onSelectPeriod(yearPeriod)
                                }
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                    )
                    val isCustomSelected = selectedPeriod is StatsPeriod.CustomRange && selectedPeriod != lastWeekendRange
                    AppDropdownMenuItem(
                        label = "Custom date range…",
                        isSelected = isCustomSelected,
                        leadingIcon = AppIcons.Calendar,
                        showCheckmark = false,
                        onClick = {
                            isDropdownOpen = false
                            showDateRangePicker = true
                        }
                    )
                }
            }
        }

        items(StatsTimeframe.entries, key = { it.name }) { timeframe ->
            val targetPeriod = StatsPeriod.Preset(timeframe)
            val isSelected = selectedPeriod == targetPeriod
            AppChip(
                label = timeframe.label,
                selected = isSelected,
                onClick = { onSelectPeriod(targetPeriod) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsDateRangePickerDialog(
    initialRange: StatsPeriod.CustomRange?,
    onDismiss: () -> Unit,
    onConfirmRange: (StatsPeriod.CustomRange) -> Unit
) {
    val today = remember { LocalDate.now() }
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialRange?.startDate
            ?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        initialSelectedEndDateMillis = initialRange?.endDate
            ?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val date = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                return !date.isAfter(today)
            }

            override fun isSelectableYear(year: Int): Boolean = year <= today.year
        }
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val startMs = state.selectedStartDateMillis
            TextButton(
                enabled = startMs != null,
                onClick = {
                    if (startMs != null) {
                        val endMs = state.selectedEndDateMillis ?: startMs
                        val startDate = Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC).toLocalDate()
                        val endDate = Instant.ofEpochMilli(endMs).atZone(ZoneOffset.UTC).toLocalDate()
                        onConfirmRange(StatsPeriod.CustomRange(startDate, endDate))
                    }
                }
            ) {
                Text("Apply", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        DateRangePicker(
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .height(440.dp)
                .padding(top = 8.dp),
            title = null,
            headline = {
                val startMs = state.selectedStartDateMillis
                val endMs = state.selectedEndDateMillis
                val headlineText = when {
                    startMs == null -> "Select dates"
                    endMs == null || startMs == endMs -> {
                        StatsFormatters.formatShortDate(
                            Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC).toLocalDate()
                        )
                    }
                    else -> {
                        val s = Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC).toLocalDate()
                        val e = Instant.ofEpochMilli(endMs).atZone(ZoneOffset.UTC).toLocalDate()
                        "${StatsFormatters.formatShortDate(s)} – ${StatsFormatters.formatShortDate(e)}"
                    }
                }
                Text(
                    text = headlineText,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
            },
            showModeToggle = false,
            colors = DatePickerDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surface,
                selectedDayContainerColor = MaterialTheme.colorScheme.primary,
                selectedDayContentColor = MaterialTheme.colorScheme.onPrimary,
                dayInSelectionRangeContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                dayInSelectionRangeContentColor = MaterialTheme.colorScheme.onSurface,
                todayDateBorderColor = MaterialTheme.colorScheme.primary,
                todayContentColor = MaterialTheme.colorScheme.primary
            )
        )
    }
}

@Composable
internal fun StatsOverviewGrid(
    summary: ListeningStatsSummary,
    modifier: Modifier = Modifier
) {
    val targetDurationSec = (summary.totalListenTimeMs / 1000L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    val animatedDurationSec by animateIntAsState(
        targetValue = targetDurationSec,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "StatsDurationAnim"
    )
    val animatedPlays by animateIntAsState(
        targetValue = summary.totalPlays,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "StatsPlaysAnim"
    )
    val animatedTracks by animateIntAsState(
        targetValue = summary.uniqueTracksCount,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "StatsTracksAnim"
    )
    val animatedArtists by animateIntAsState(
        targetValue = summary.uniqueArtistsCount,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "StatsArtistsAnim"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OverviewMetricTile(
                label = "Time listened",
                value = StatsFormatters.formatDuration(animatedDurationSec * 1000L),
                caption = if (summary.longestSessionMs > 0L) {
                    "Peak session ${StatsFormatters.formatDuration(summary.longestSessionMs)}"
                } else {
                    StatsFormatters.formatPeriodLabel(summary.period)
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            OverviewMetricTile(
                label = "Total plays",
                value = "$animatedPlays",
                caption = "$animatedTracks songs • $animatedArtists artists",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OverviewMetricTile(
                label = "Streak",
                value = if (summary.longestStreakDays > 0) "${summary.longestStreakDays}d best" else "—",
                caption = when {
                    summary.currentStreakDays > 0 -> "${summary.currentStreakDays}d active now"
                    summary.eventBackedPlays > 0 -> "Play today to start"
                    else -> "Recorded on new plays"
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            OverviewMetricTile(
                label = "Peak hour",
                value = summary.peakHour?.let { StatsFormatters.formatHourLabel(it.hour) } ?: "—",
                caption = summary.biggestDay?.let {
                    "${StatsFormatters.formatShortDate(it.date)} • ${StatsFormatters.formatPlayCount(it.playCount)}"
                } ?: "${summary.uniqueAlbumsCount} albums",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun OverviewMetricTile(
    label: String,
    value: String,
    caption: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(ShapeMd)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun ActivityHeatmapCard(
    dailyActivity: Map<LocalDate, DailyListenStat>,
    biggestDay: DailyListenStat?,
    modifier: Modifier = Modifier,
    today: LocalDate = rememberCurrentLocalDate()
) {
    val maxListenMs = remember(dailyActivity) {
        dailyActivity.values.maxOfOrNull { it.listenTimeMs }?.coerceAtLeast(1L) ?: 1L
    }
    val onBg = MaterialTheme.colorScheme.onBackground
    val emptyCell = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val level1 = DarkGreen.copy(alpha = 0.24f)
    val level2 = DarkGreen.copy(alpha = 0.46f)
    val level3 = DarkGreen.copy(alpha = 0.72f)
    val level4 = DarkGreen

    val endWeekStart = remember(today) {
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }

    var selectedDate by remember(dailyActivity) { mutableStateOf<LocalDate?>(null) }
    val reveal = remember(dailyActivity) { Animatable(0f) }
    LaunchedEffect(dailyActivity) {
        reveal.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }

    val subtitleText = remember(selectedDate, dailyActivity, biggestDay) {
        val picked = selectedDate
        if (picked != null) {
            val dayStat = dailyActivity[picked]
            if (dayStat != null && dayStat.listenTimeMs > 0L) {
                "${StatsFormatters.formatFullDate(picked)} • ${StatsFormatters.formatPlayCount(dayStat.playCount)} (${StatsFormatters.formatDuration(dayStat.listenTimeMs)})"
            } else {
                "${StatsFormatters.formatFullDate(picked)} • No plays"
            }
        } else {
            biggestDay?.let { day ->
                "Biggest day: ${StatsFormatters.formatFullDate(day.date)} • ${StatsFormatters.formatPlayCount(day.playCount)}"
            } ?: "Tap a square to inspect daily plays"
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(ShapeMd)
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Activity",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                AnimatedContent(
                    targetState = subtitleText,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "HeatmapSubtitle"
                ) { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(ShapeFull)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${dailyActivity.size}d active",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        val density = LocalDensity.current
        val gapPx = with(density) { 3.dp.toPx() }
        val gridHeightDp = 94.dp

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(
                modifier = Modifier
                    .width(16.dp)
                    .height(gridHeightDp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("M", "", "W", "", "F", "", "").forEach { label ->
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (label.isNotEmpty()) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val widthPx = with(density) { maxWidth.toPx() }
                val heightPx = with(density) { gridHeightDp.toPx() }
                val rows = 7
                val cellSize = ((heightPx - gapPx * (rows - 1)) / rows).coerceAtLeast(4f)
                val columns = ((widthPx + gapPx) / (cellSize + gapPx)).toInt().coerceIn(10, 52)
                val gridWidth = columns * cellSize + (columns - 1) * gapPx
                val startX = ((widthPx - gridWidth) / 2f).coerceAtLeast(0f)
                val firstWeekStart = remember(endWeekStart, columns) {
                    endWeekStart.minusWeeks((columns - 1).toLong())
                }
                val monthMarkers = remember(firstWeekStart, columns) {
                    buildList {
                        var lastMonth = -1
                        var lastCol = -4
                        for (col in 0 until columns) {
                            val monthVal = firstWeekStart.plusWeeks(col.toLong()).monthValue
                            if (monthVal != lastMonth) {
                                if (col - lastCol >= 3) {
                                    add(
                                        col to firstWeekStart.plusWeeks(col.toLong())
                                            .month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                                    )
                                    lastCol = col
                                }
                                lastMonth = monthVal
                            }
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp)
                    ) {
                        monthMarkers.forEach { (col, monthLabel) ->
                            val xOffset = (startX + col * (cellSize + gapPx)).roundToInt()
                            Text(
                                text = monthLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.offset { IntOffset(xOffset, 0) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(gridHeightDp)
                            .pointerInput(firstWeekStart, columns, cellSize, startX, today) {
                                detectTapGestures { offset ->
                                    val relX = offset.x - startX
                                    val step = cellSize + gapPx
                                    if (relX < 0f || offset.y < 0f) return@detectTapGestures
                                    val col = (relX / step).toInt()
                                    val row = (offset.y / step).toInt()
                                    if (col in 0 until columns && row in 0 until rows) {
                                        val tapped = firstWeekStart.plusWeeks(col.toLong()).plusDays(row.toLong())
                                        if (!tapped.isAfter(today)) {
                                            selectedDate = if (selectedDate == tapped) null else tapped
                                        }
                                    }
                                }
                            }
                    ) {
                        val corner = CornerRadius(cellSize * 0.24f, cellSize * 0.24f)
                        val selectionStroke = 1.75.dp.toPx()

                        for (col in 0 until columns) {
                            val colThreshold = col.toFloat() / columns.coerceAtLeast(1).toFloat()
                            val colAlpha = ((reveal.value - colThreshold * 0.45f) / 0.55f).coerceIn(0f, 1f)
                            val weekStart = firstWeekStart.plusWeeks(col.toLong())

                            for (row in 0 until rows) {
                                val date = weekStart.plusDays(row.toLong())
                                if (date.isAfter(today)) continue
                                val stat = dailyActivity[date]
                                val ratio = if (stat != null && stat.listenTimeMs > 0L) {
                                    stat.listenTimeMs.toFloat() / maxListenMs.toFloat()
                                } else 0f
                                val baseColor = when {
                                    stat == null || stat.listenTimeMs <= 0L -> emptyCell
                                    ratio < 0.25f -> level1
                                    ratio < 0.50f -> level2
                                    ratio < 0.75f -> level3
                                    else -> level4
                                }
                                val x = startX + col * (cellSize + gapPx)
                                val y = row * (cellSize + gapPx)
                                drawRoundRect(
                                    color = baseColor.copy(alpha = baseColor.alpha * colAlpha),
                                    topLeft = Offset(x, y),
                                    size = Size(cellSize, cellSize),
                                    cornerRadius = corner
                                )
                                if (date == selectedDate) {
                                    drawRoundRect(
                                        color = onBg,
                                        topLeft = Offset(x, y),
                                        size = Size(cellSize, cellSize),
                                        cornerRadius = corner,
                                        style = Stroke(width = selectionStroke)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selectedDate != null) "Tap again to clear" else "Tap a day to inspect",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Less",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val legendShape = RoundedCornerShape(2.dp)
                listOf(emptyCell, level1, level2, level3, level4).forEach { color ->
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(legendShape)
                            .background(color)
                    )
                }
                Text(
                    text = "More",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private data class ClockPeriodBand(
    val label: String,
    val rangeLabel: String,
    val hours: IntRange,
    val totalPlays: Int,
    val totalListenMs: Long
)

@Composable
internal fun ListeningClockCard(
    hourlyDistribution: List<HourlyListenStat>,
    peakHour: HourlyListenStat?,
    modifier: Modifier = Modifier
) {
    val hours = remember(hourlyDistribution) {
        if (hourlyDistribution.size == 24) hourlyDistribution
        else (0..23).map { h -> hourlyDistribution.firstOrNull { it.hour == h } ?: HourlyListenStat(h, 0, 0L) }
    }
    val maxMs = remember(hours) { hours.maxOfOrNull { it.listenTimeMs }?.coerceAtLeast(1L) ?: 1L }
    val periods = remember(hours) {
        listOf(
            Triple("Night", "12a–5a", 0..5),
            Triple("Morning", "6a–11a", 6..11),
            Triple("Afternoon", "12p–5p", 12..17),
            Triple("Evening", "6p–11p", 18..23)
        ).map { (label, rangeLabel, hourRange) ->
            val slice = hourRange.map { hours[it] }
            ClockPeriodBand(
                label = label,
                rangeLabel = rangeLabel,
                hours = hourRange,
                totalPlays = slice.sumOf { it.playCount },
                totalListenMs = slice.sumOf { it.listenTimeMs }
            )
        }
    }
    val dominantPeriodIndex = remember(periods) {
        val best = periods.indices.maxByOrNull { periods[it].totalListenMs }
        best?.takeIf { periods[it].totalListenMs > 0L }
    }

    var selectedHour by remember(hours) { mutableStateOf<Int?>(null) }
    var selectedBandIndex by remember(hours) { mutableStateOf<Int?>(null) }
    val reveal = remember(hours) { Animatable(0f) }
    LaunchedEffect(hours) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, animationSpec = tween(durationMillis = 440, easing = FastOutSlowInEasing))
    }

    val activePeriodIndex = remember(selectedHour, selectedBandIndex, dominantPeriodIndex) {
        selectedBandIndex ?: selectedHour?.let { h ->
            periods.indexOfFirst { h in it.hours }.takeIf { it >= 0 }
        } ?: dominantPeriodIndex
    }
    val activePeriodLabel = activePeriodIndex?.let { periods[it].label }

    val subtitleText = remember(selectedHour, selectedBandIndex, hours, periods, peakHour) {
        val pickedHour = selectedHour?.let { h -> hours.getOrNull(h) }
        val pickedBand = selectedBandIndex?.let { idx -> periods.getOrNull(idx) }
        when {
            pickedHour != null -> "${StatsFormatters.formatHourLabel(pickedHour.hour)} • ${StatsFormatters.formatPlayCount(pickedHour.playCount)} (${StatsFormatters.formatDuration(pickedHour.listenTimeMs)})"
            pickedBand != null -> "${pickedBand.label} (${pickedBand.rangeLabel}) • ${StatsFormatters.formatPlayCount(pickedBand.totalPlays)} (${StatsFormatters.formatDuration(pickedBand.totalListenMs)})"
            peakHour != null -> "Peak at ${StatsFormatters.formatHourLabel(peakHour.hour)} • ${StatsFormatters.formatPlayCount(peakHour.playCount)} (${StatsFormatters.formatDuration(peakHour.listenTimeMs)})"
            else -> "Tap any bar or period below"
        }
    }

    val highlightedHour = selectedHour ?: peakHour?.hour
    val highlightedBandHours = selectedBandIndex?.let { periods.getOrNull(it)?.hours }
    val peakColor = AccentBlue
    val activeColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.30f)
    val dimmedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.16f)
    val idleColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val baselineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(ShapeMd)
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Listening clock",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                AnimatedContent(
                    targetState = subtitleText,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "ClockSubtitle"
                ) { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (activePeriodLabel != null) {
                Box(
                    modifier = Modifier
                        .clip(ShapeFull)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = activePeriodLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        val density = LocalDensity.current
        val gapPx = with(density) { 4.dp.toPx() }
        val minBarPx = with(density) { 5.dp.toPx() }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .pointerInput(hours) {
                    detectTapGestures { offset ->
                        val barCount = 24
                        val barWidth = ((size.width - gapPx * (barCount - 1)) / barCount).coerceAtLeast(2f)
                        val tapped = (offset.x / (barWidth + gapPx)).toInt().coerceIn(0, barCount - 1)
                        selectedBandIndex = null
                        selectedHour = if (selectedHour == tapped) null else tapped
                    }
                }
        ) {
            val barCount = 24
            val barWidth = ((size.width - gapPx * (barCount - 1)) / barCount).coerceAtLeast(2f)
            val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
            val strokePx = 1.dp.toPx()

            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height - strokePx / 2f),
                end = Offset(size.width, size.height - strokePx / 2f),
                strokeWidth = strokePx
            )

            hours.forEachIndexed { index, stat ->
                val targetFraction = if (stat.listenTimeMs > 0L) {
                    (stat.listenTimeMs.toFloat() / maxMs.toFloat()).coerceIn(0.08f, 1f)
                } else 0f
                val animatedFraction = targetFraction * reveal.value
                val barHeight = if (stat.listenTimeMs > 0L) {
                    maxOf(minBarPx, size.height * animatedFraction)
                } else {
                    minBarPx
                }
                val left = index * (barWidth + gapPx)
                val top = size.height - barHeight
                val isSingleHighlighted = highlightedBandHours == null &&
                    highlightedHour == stat.hour &&
                    (selectedHour == stat.hour || stat.listenTimeMs > 0L)
                val isInSelectedBand = highlightedBandHours != null &&
                    stat.hour in highlightedBandHours &&
                    stat.listenTimeMs > 0L
                val color = when {
                    isSingleHighlighted || isInSelectedBand -> peakColor
                    highlightedBandHours != null && stat.listenTimeMs > 0L -> dimmedColor
                    stat.listenTimeMs > 0L -> activeColor
                    else -> idleColor
                }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("12a", "6a", "12p", "6p", "11p").forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            periods.forEachIndexed { index, band ->
                val isHighlighted = index == activePeriodIndex
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(ShapeSm)
                        .background(
                            if (isHighlighted) {
                                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            }
                        )
                        .clickable {
                            selectedHour = null
                            selectedBandIndex = if (selectedBandIndex == index) null else index
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = band.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isHighlighted) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = StatsFormatters.formatDuration(band.totalListenMs),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
