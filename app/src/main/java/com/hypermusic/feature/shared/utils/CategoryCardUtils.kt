package com.hypermusic.feature.shared.utils

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.hypermusic.core.designsystem.theme.DarkBlue
import com.hypermusic.core.designsystem.theme.DarkGreen
import java.text.BreakIterator
import java.util.Locale

internal val ShortcutNewColor = Color(0xFFBE185D)
internal val ShortcutChartsColor = Color(0xFF7C3AED)
internal val ShortcutMoodsColor = Color(0xFFC2410C)
internal val ShortcutPodcastsColor = DarkGreen

private val CategoryFallbackColors = listOf(
    ShortcutChartsColor,
    ShortcutNewColor,
    ShortcutMoodsColor,
    ShortcutPodcastsColor,
    Color(0xFF0E7490),
    DarkBlue
)

private val MONOGRAM_CONNECTOR_REGEX = Regex("""[&/+\-]""")
private val MONOGRAM_TOKEN_REGEX = Regex("""[&/+\-\s]+""")
private val WHITESPACE_REGEX = Regex("""\s+""")

internal fun fallbackCategoryColor(index: Int): Color =
    CategoryFallbackColors[index % CategoryFallbackColors.size]

internal fun resolveCategoryColor(rawArgb: Long?, fallbackIndex: Int): Color =
    rawArgb?.let { Color(it) } ?: fallbackCategoryColor(fallbackIndex)

// Darken bright category colors so white card labels maintain readable contrast.
internal fun categoryGradientColors(base: Color): List<Color> {
    val isBright = base.luminance() > 0.42f
    val start = if (isBright) lerp(base, Color.Black, 0.22f) else lerp(base, Color.White, 0.14f)
    val end = if (isBright) lerp(base, Color.Black, 0.48f) else lerp(base, Color.Black, 0.36f)
    return listOf(start, end)
}

internal fun extractCategoryMonogram(rawTitle: String): String {
    val trimmed = rawTitle.trim()
    if (trimmed.isEmpty()) return ""

    val firstWord = trimmed.split(WHITESPACE_REGEX).firstOrNull().orEmpty()
    if (firstWord.length >= 2 && firstWord[0].isDigit() && firstWord[1].isDigit()) {
        return firstWord.take(2)
    }

    val hasConnector = MONOGRAM_CONNECTOR_REGEX.containsMatchIn(trimmed)
    val parts = trimmed.split(MONOGRAM_TOKEN_REGEX)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals("and", ignoreCase = true) }

    if (parts.isEmpty()) return firstGrapheme(trimmed).uppercase(Locale.ROOT)
    val first = firstGrapheme(parts[0]).uppercase(Locale.ROOT)
    if (hasConnector && parts.size >= 2 && first.all { it.code < 128 }) {
        val second = firstGrapheme(parts[1]).uppercase(Locale.ROOT)
        if (second.isNotEmpty() && second.all { it.code < 128 }) {
            return first + second
        }
    }
    return first
}

internal fun isCompactCategoryMonogram(monogram: String): Boolean =
    monogram.length > 1 && monogram.all { it.code < 128 }

// BreakIterator keeps Indic and combining-mark grapheme clusters intact across locales.
private fun firstGrapheme(text: String): String {
    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(text)
    val end = iterator.next()
    return if (end == BreakIterator.DONE) text.take(1) else text.substring(0, end)
}
