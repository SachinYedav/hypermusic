package com.hypermusic.core.lyrics

import com.hypermusic.core.model.LyricLine
import com.hypermusic.core.model.LyricWord
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import java.math.BigInteger

internal data class ParsedLyricsfile(
    val lines: List<LyricLine>,
    val plainText: String? = null,
    val offsetMs: Long? = null
)

/**
 * Strict, safe parser for LRCLIB's YAML-based `lyricsfile` v1.0 format.
 * Returns null on malformed, unsupported, oversized, or non-word-synced input
 * so callers can degrade cleanly to line-synced LRC or plain lyrics.
 */
internal object LyricsfileParser {

    private const val MAX_YAML_BYTES = 512 * 1024
    private const val MAX_ALIASES = 10
    private val MIN_LONG = BigInteger.valueOf(Long.MIN_VALUE)
    private val MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE)

    private val loadSettings: LoadSettings by lazy {
        LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(MAX_ALIASES)
            .setCodePointLimit(MAX_YAML_BYTES)
            .build()
    }

    fun parse(yamlContent: String): ParsedLyricsfile? {
        if (yamlContent.isBlank()) return null
        if (yamlContent.length > MAX_YAML_BYTES || yamlContent.toByteArray(Charsets.UTF_8).size > MAX_YAML_BYTES) {
            return null
        }

        return runCatching {
            val loaded = Load(loadSettings).loadFromString(yamlContent)
            val root = loaded as? Map<*, *> ?: return null
            parseRoot(root)
        }.getOrNull()
    }

    private fun parseRoot(root: Map<*, *>): ParsedLyricsfile? {
        val version = when (val rawVersion = root["version"]) {
            is String -> rawVersion.trim()
            is Number -> rawVersion.toString().trim()
            else -> return null
        }
        if (version != "1.0") return null

        val metadata = root["metadata"] as? Map<*, *>
        if (metadata?.get("instrumental") == true) return null

        // Stored as metadata only; sign convention is unsettled in lyricsfile v1.0 draft.
        val offsetMs = toLongOrNull(metadata?.get("offset_ms"))
        val plainText = (root["plain"] as? String)?.trim()?.ifEmpty { null }
        val rawLines = root["lines"] as? List<*> ?: return null
        if (rawLines.isEmpty()) return null

        val parsedLines = mutableListOf<LyricLine>()
        for (rawLine in rawLines) {
            val lineMap = rawLine as? Map<*, *> ?: continue
            val rawLineText = lineMap["text"] as? String ?: continue
            val normalizedText = rawLineText.trim()
            if (normalizedText.isEmpty()) continue

            val startMs = toLongOrNull(lineMap["start_ms"]) ?: continue
            if (startMs < 0L) continue
            val endMs = toLongOrNull(lineMap["end_ms"])?.takeIf { it >= startMs }

            val words = parseWords(lineMap["words"], normalizedText)
            parsedLines.add(
                LyricLine(
                    timeMs = startMs,
                    text = normalizedText,
                    endTimeMs = endMs,
                    words = words
                )
            )
        }

        val sortedLines = parsedLines.sortedBy { it.timeMs }
        if (sortedLines.none { it.words.isNotEmpty() }) return null

        return ParsedLyricsfile(
            lines = sortedLines,
            plainText = plainText,
            offsetMs = offsetMs
        )
    }

    private fun parseWords(rawWords: Any?, normalizedLineText: String): List<LyricWord> {
        val wordList = rawWords as? List<*> ?: return emptyList()
        if (wordList.isEmpty()) return emptyList()

        val words = mutableListOf<LyricWord>()
        val joinedBuilder = StringBuilder()
        var previousStartMs = -1L

        for (rawWord in wordList) {
            val wordMap = rawWord as? Map<*, *> ?: return emptyList()
            val wordText = wordMap["text"] as? String ?: return emptyList()
            if (wordText.isEmpty() || wordText.indexOf('\n') >= 0 || wordText.indexOf('\r') >= 0) {
                return emptyList()
            }

            val startMs = toLongOrNull(wordMap["start_ms"]) ?: return emptyList()
            if (startMs < 0L || startMs < previousStartMs) {
                return emptyList()
            }
            val endMs = toLongOrNull(wordMap["end_ms"])?.takeIf { it >= startMs }

            previousStartMs = startMs
            joinedBuilder.append(wordText)
            words.add(LyricWord(text = wordText, startMs = startMs, endMs = endMs))
        }

        // Reject words if their concatenation disagrees with line.text (ignoring outer whitespace).
        if (joinedBuilder.toString().trim() != normalizedLineText) {
            return emptyList()
        }

        return words
    }

    private fun toLongOrNull(raw: Any?): Long? = when (raw) {
        is Long -> raw
        is Int -> raw.toLong()
        is Short -> raw.toLong()
        is Byte -> raw.toLong()
        is BigInteger -> if (raw in MIN_LONG..MAX_LONG) raw.toLong() else null
        is String -> raw.trim().toLongOrNull()
        else -> null
    }
}
