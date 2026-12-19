package com.hypermusic.core.utils

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class DatedSection<T>(
    val title: String,
    val items: List<T>
)

/** Groups chronological items into relative ("Today", "Yesterday", ...) and calendar date sections. */
fun <T> groupByDateBucket(
    items: List<T>,
    timestampSelector: (T) -> Long,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<DatedSection<T>> {
    if (items.isEmpty()) return emptyList()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
    val grouped = LinkedHashMap<String, MutableList<T>>()

    for (item in items) {
        val date = Instant.ofEpochMilli(timestampSelector(item)).atZone(zoneId).toLocalDate()
        val label = formatDateBucket(date, today)
        grouped.getOrPut(label) { mutableListOf() }.add(item)
    }
    return grouped.entries.map { (title, bucketItems) -> DatedSection(title = title, items = bucketItems) }
}

private fun formatDateBucket(date: LocalDate, today: LocalDate): String = when {
    !date.isBefore(today) -> "Today"
    date == today.minusDays(1) -> "Yesterday"
    date.isAfter(today.minusDays(7)) -> "Earlier this week"
    date.year == today.year && date.month == today.month -> "Earlier this month"
    date.year == today.year -> date.format(DateTimeFormatter.ofPattern("MMMM", Locale.getDefault()))
    else -> date.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
}
