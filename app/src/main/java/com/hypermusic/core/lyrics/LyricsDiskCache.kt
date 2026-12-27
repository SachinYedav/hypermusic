package com.hypermusic.core.lyrics

import android.content.Context
import androidx.core.util.AtomicFile
import com.hypermusic.core.model.LyricLine
import com.hypermusic.core.model.LyricWord
import com.hypermusic.core.model.Lyrics
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

private fun JSONObject.optNonNullString(key: String): String =
    if (has(key) && !isNull(key)) optString(key, "") else ""

private fun JSONObject.optNullableString(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).ifEmpty { null } else null

private fun JSONObject.optNullableLong(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    val raw = opt(key)
    return when (raw) {
        is Number -> raw.toLong()
        is String -> raw.toLongOrNull()
        else -> null
    }
}

internal fun encodeLyricsJson(trackId: String, lyrics: Lyrics): JSONObject {
    val root = JSONObject()
    val effectiveSynced = lyrics.isSynced && lyrics.lines.isNotEmpty()
    val effectiveWordSync = effectiveSynced && lyrics.hasWordSync && lyrics.lines.any { it.words.isNotEmpty() }

    root.put("schemaVersion", 2)
    root.put("trackId", trackId)
    root.put("text", lyrics.text)
    lyrics.source?.let { root.put("source", it) }
    root.put("isSynced", effectiveSynced)
    if (effectiveWordSync) root.put("hasWordSync", true)
    lyrics.offsetMs?.let { root.put("offsetMs", it) }
    lyrics.wordSyncCheckedAt?.let { root.put("wordSyncCheckedAt", it) }
    lyrics.translatedPlainText?.let { root.put("translatedPlainText", it) }
    lyrics.translatedLang?.let { root.put("translatedLang", it) }

    if (lyrics.lines.isNotEmpty()) {
        val linesArray = JSONArray()
        for (line in lyrics.lines) {
            val lineObj = JSONObject()
            lineObj.put("timeMs", line.timeMs)
            lineObj.put("text", line.text)
            line.endTimeMs?.let { lineObj.put("endTimeMs", it) }
            line.translatedText?.let { lineObj.put("translatedText", it) }
            if (line.words.isNotEmpty()) {
                val wordsArray = JSONArray()
                for (word in line.words) {
                    val wordObj = JSONObject()
                    wordObj.put("text", word.text)
                    wordObj.put("startMs", word.startMs)
                    word.endMs?.let { wordObj.put("endMs", it) }
                    wordsArray.put(wordObj)
                }
                lineObj.put("words", wordsArray)
            }
            linesArray.put(lineObj)
        }
        root.put("lines", linesArray)
    }

    return root
}

internal fun decodeLyricsJson(root: JSONObject): Lyrics? {
    val text = root.optNonNullString("text")
    if (text.isBlank()) return null

    val source = if (root.has("source") && !root.isNull("source")) root.optString("source") else null
    val rawIsSynced = !root.isNull("isSynced") && root.optBoolean("isSynced", false)
    val rawHasWordSync = !root.isNull("hasWordSync") && root.optBoolean("hasWordSync", false)
    val offsetMs = root.optNullableLong("offsetMs")
    val wordSyncCheckedAt = root.optNullableLong("wordSyncCheckedAt")
    val translatedPlainText = root.optNullableString("translatedPlainText")
    val translatedLang = root.optNullableString("translatedLang")

    val lines = mutableListOf<LyricLine>()
    if (root.has("lines") && !root.isNull("lines")) {
        val linesArray = root.optJSONArray("lines")
        if (linesArray != null) {
            for (i in 0 until linesArray.length()) {
                val lineObj = linesArray.optJSONObject(i) ?: continue
                val timeMs = lineObj.optNullableLong("timeMs") ?: 0L
                val lineText = lineObj.optNonNullString("text")
                val endTimeMs = lineObj.optNullableLong("endTimeMs")?.takeIf { it >= timeMs }
                val translatedText = lineObj.optNullableString("translatedText")
                val words = decodeWordList(lineObj)
                lines.add(
                    LyricLine(
                        timeMs = timeMs,
                        text = lineText,
                        translatedText = translatedText,
                        endTimeMs = endTimeMs,
                        words = words
                    )
                )
            }
        }
    }

    val effectiveSynced = rawIsSynced && lines.isNotEmpty()
    val effectiveWordSync = effectiveSynced && rawHasWordSync && lines.any { it.words.isNotEmpty() }

    return Lyrics(
        text = text,
        source = source,
        lines = lines,
        isSynced = effectiveSynced,
        translatedPlainText = translatedPlainText,
        translatedLang = translatedLang,
        hasWordSync = effectiveWordSync,
        offsetMs = offsetMs,
        wordSyncCheckedAt = wordSyncCheckedAt
    )
}

private fun decodeWordList(lineObj: JSONObject): List<LyricWord> {
    if (!lineObj.has("words") || lineObj.isNull("words")) return emptyList()
    val wordsArray = lineObj.optJSONArray("words") ?: return emptyList()
    if (wordsArray.length() == 0) return emptyList()

    val decoded = mutableListOf<LyricWord>()
    var previousStartMs = -1L
    for (j in 0 until wordsArray.length()) {
        val wordObj = wordsArray.optJSONObject(j) ?: return emptyList()
        val wordText = wordObj.optNonNullString("text")
        val startMs = wordObj.optNullableLong("startMs") ?: return emptyList()
        if (wordText.isEmpty() || startMs < 0L || startMs < previousStartMs) {
            return emptyList()
        }
        val endMs = wordObj.optNullableLong("endMs")?.takeIf { it >= startMs }
        previousStartMs = startMs
        decoded.add(LyricWord(text = wordText, startMs = startMs, endMs = endMs))
    }
    return decoded
}

class LyricsDiskCache(private val context: Context) {
    companion object {
        private val epoch = java.util.concurrent.atomic.AtomicLong()
        val generation: Long get() = epoch.get()
    }

    private val cacheDir = File(context.filesDir, "lyrics_cache")
    private val lock = Any()

    private fun getFileForTrack(trackId: String): File {
        val safeId = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(cacheDir, "$safeId.json")
    }

    fun save(trackId: String, lyrics: Lyrics) {
        if (trackId.isBlank() || lyrics.text.isBlank()) return
        synchronized(lock) {
            try {
                if (!cacheDir.exists()) cacheDir.mkdirs()
                val targetFile = getFileForTrack(trackId)
                val atomicFile = AtomicFile(targetFile)
                val content = encodeLyricsJson(trackId, lyrics).toString()
                var stream: FileOutputStream? = null
                try {
                    stream = atomicFile.startWrite()
                    stream.write(content.toByteArray(Charsets.UTF_8))
                    atomicFile.finishWrite(stream)
                } catch (e: Exception) {
                    if (stream != null) {
                        atomicFile.failWrite(stream)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun load(trackId: String): Lyrics? {
        if (trackId.isBlank()) return null
        synchronized(lock) {
            try {
                val targetFile = getFileForTrack(trackId)
                if (!targetFile.exists()) return null
                val atomicFile = AtomicFile(targetFile)

                val content = atomicFile.openRead().use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readText()
                }
                val root = JSONObject(content)
                return decodeLyricsJson(root)
            } catch (_: Exception) {
                return null
            }
        }
    }

    fun delete(trackId: String) {
        epoch.incrementAndGet()
        if (trackId.isBlank()) return
        synchronized(lock) {
            try {
                val targetFile = getFileForTrack(trackId)
                if (targetFile.exists()) {
                    AtomicFile(targetFile).delete()
                }
            } catch (_: Exception) {}
        }
    }

    fun clearNonDownloaded(downloadedTrackIds: Set<String>) {
        epoch.incrementAndGet()
        synchronized(lock) {
            try {
                val safeDownloadedIds = downloadedTrackIds.map {
                    it.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                }.toSet()

                cacheDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.endsWith(".json")) {
                        val fileId = file.name.removeSuffix(".json")
                        val isSafeIdMatch = fileId in safeDownloadedIds || fileId in downloadedTrackIds
                        if (!isSafeIdMatch) {
                            var isInternalIdMatch = false
                            try {
                                val content = file.readText()
                                val root = JSONObject(content)
                                val internalId = root.optString("trackId", "")
                                if (internalId.isNotEmpty() && internalId in downloadedTrackIds) {
                                    isInternalIdMatch = true
                                }
                            } catch (_: Exception) {}

                            if (!isInternalIdMatch) {
                                file.delete()
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun clearAll() {
        epoch.incrementAndGet()
        synchronized(lock) {
            try {
                cacheDir.listFiles()?.forEach { file ->
                    file.delete()
                }
            } catch (_: Exception) {}
        }
    }
}
