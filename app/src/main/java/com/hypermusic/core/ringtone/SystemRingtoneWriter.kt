package com.hypermusic.core.ringtone

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

sealed class RingtoneApplyResult {
    data class AppliedAsDefault(val uri: Uri, val displayName: String) : RingtoneApplyResult()
    data class SavedOnly(val uri: Uri, val displayName: String, val reason: String, val needsManualSelection: Boolean = false) : RingtoneApplyResult()
    data object WriteSettingsPermissionRequired : RingtoneApplyResult()
    data object LegacyStoragePermissionRequired : RingtoneApplyResult()
    data class Failed(val message: String) : RingtoneApplyResult()
}

/** Publishes clips to Ringtones/HyperMusic and verifies the selected system ringtone. */
class SystemRingtoneWriter(private val context: Context) {
    private val writeMutex = Mutex()

    fun canWriteSystemSettings(): Boolean = Settings.System.canWrite(context)

    fun hasLegacyStorageWritePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun reuseSavedRingtone(
        track: Track,
        startMs: Long,
        endMs: Long,
        applyAsDefault: Boolean
    ): RingtoneApplyResult? = writeMutex.withLock { withContext(Dispatchers.IO) {
        permissionRequired(applyAsDefault)?.let { return@withContext it }
        // Device files can change at the same URI, so previously exported audio cannot be trusted.
        if (track.isDeviceOrigin()) return@withContext null
        val name = displayName(track, startMs, endMs)
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            findExisting(name, "${Environment.DIRECTORY_RINGTONES}/$SUBFOLDER_NAME")
        } else {
            findLegacyExisting(legacyFile(name))
        } ?: return@withContext null
        finishSave(uri, name, applyAsDefault)
    } }

    suspend fun saveAndApplyRingtone(
        exportedM4aFile: File,
        track: Track,
        startMs: Long,
        endMs: Long,
        applyAsDefault: Boolean = true
    ): RingtoneApplyResult = writeMutex.withLock { withContext(Dispatchers.IO) {
        permissionRequired(applyAsDefault)?.let { return@withContext it }
        val displayName = displayName(track, startMs, endMs, unique = track.isDeviceOrigin())
        val durationMs = (endMs - startMs).coerceAtLeast(1_000L)

        val savedUri = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                insertScopedRingtone(exportedM4aFile, track, displayName, durationMs)
            } else {
                insertLegacyRingtone(exportedM4aFile, track, displayName, durationMs)
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            return@withContext RingtoneApplyResult.Failed(e.message ?: "Failed to save ringtone to storage.")
        }

        finishSave(savedUri, displayName, applyAsDefault)
    } }

    private fun permissionRequired(applyAsDefault: Boolean): RingtoneApplyResult? = when {
        !hasLegacyStorageWritePermission() -> RingtoneApplyResult.LegacyStoragePermissionRequired
        applyAsDefault && !canWriteSystemSettings() -> RingtoneApplyResult.WriteSettingsPermissionRequired
        else -> null
    }

    private fun displayName(track: Track, startMs: Long, endMs: Long, unique: Boolean = false): String {
        val clipId = RingtonePolicy.clipId(track.id, startMs, endMs)
        val title = track.title.replace(Regex("[^\\p{L}\\p{N}_ -]"), "").trim().take(32).ifBlank { "Ringtone" }
        val suffix = if (unique) "_${java.util.UUID.randomUUID()}" else ""
        return "HM_${title}_$clipId$suffix.m4a"
    }

    private suspend fun finishSave(savedUri: Uri, displayName: String, applyAsDefault: Boolean): RingtoneApplyResult {
        if (!applyAsDefault) {
            return RingtoneApplyResult.SavedOnly(
                uri = savedUri,
                displayName = displayName,
                reason = "Saved to Ringtones/HyperMusic."
            )
        }

        return try {
            currentCoroutineContext().ensureActive()
            RingtoneManager.setActualDefaultRingtoneUri(
                context,
                RingtoneManager.TYPE_RINGTONE,
                savedUri
            )
            val actualUri = RingtoneManager.getActualDefaultRingtoneUri(
                context,
                RingtoneManager.TYPE_RINGTONE
            )
            if (isUriVerified(savedUri, actualUri)) {
                RingtoneApplyResult.AppliedAsDefault(savedUri, displayName)
            } else {
                RingtoneApplyResult.SavedOnly(
                    uri = savedUri,
                    displayName = displayName,
                    reason = "Your phone could not select the ringtone automatically. Choose it in Sound settings.", needsManualSelection = true
                )
            }
        } catch (e: CancellationException) { throw e
        } catch (se: SecurityException) {
            RingtoneApplyResult.SavedOnly(
                uri = savedUri,
                displayName = displayName,
                reason = "Your phone requires you to choose this ringtone in Sound settings.", needsManualSelection = true
            )
        } catch (e: Exception) {
            RingtoneApplyResult.SavedOnly(
                uri = savedUri,
                displayName = displayName,
                reason = "The audio was saved. Choose it in Sound settings to use it as your ringtone.", needsManualSelection = true
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyFile(displayName: String): File = File(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES), SUBFOLDER_NAME), displayName
    )

    @Suppress("DEPRECATION")
    private fun findLegacyExisting(file: File): Uri? {
        if (!file.isFile || !file.canRead() || file.length() <= 0L) return null
        return runCatching {
            context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.DATA} = ?", arrayOf(file.absolutePath), null)?.use { cursor ->
                if (cursor.moveToFirst()) ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)) else null
            }
        }.getOrNull()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun insertScopedRingtone(
        sourceFile: File,
        track: Track,
        displayName: String,
        durationMs: Long
    ): Uri {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_RINGTONES}/$SUBFOLDER_NAME"

        findExisting(displayName, relativePath)?.let { return it }

        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.TITLE, "${track.title} (Ringtone)")
            put(MediaStore.Audio.Media.ARTIST, track.artist)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.DURATION, durationMs)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Audio.Media.IS_RINGTONE, 1)
            put(MediaStore.Audio.Media.IS_MUSIC, 0)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, 0)
            put(MediaStore.Audio.Media.IS_ALARM, 0)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create MediaStore ringtone entry.")

        try {
            resolver.openOutputStream(uri, "w")?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    copyCancellable(input, output)
                }
                output.flush()
            } ?: throw IOException("Unable to open MediaStore output stream.")

            val publishValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            currentCoroutineContext().ensureActive()
            check(resolver.update(uri, publishValues, null, null) == 1) { "Unable to publish the ringtone." }
            return uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun findExisting(displayName: String, relativePath: String): Uri? {
        val resolver = context.contentResolver
        val projection = arrayOf(MediaStore.Audio.Media._ID)
        val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.IS_PENDING} = 0"
        val args = arrayOf(displayName, "$relativePath/")
        return runCatching {
            resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                while (cursor.moveToNext()) {
                    val existingUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        cursor.getLong(idCol)
                    )
                    if (resolver.openAssetFileDescriptor(existingUri, "r")?.use { it.length > 0L } == true) return existingUri
                }
            }
            null
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private suspend fun insertLegacyRingtone(
        sourceFile: File,
        track: Track,
        displayName: String,
        durationMs: Long
    ): Uri {
        val ringtonesDir = checkNotNull(legacyFile(displayName).parentFile)
        if (!ringtonesDir.exists() && !ringtonesDir.mkdirs()) {
            throw IOException("Unable to create Ringtones directory.")
        }

        var targetFile = File(ringtonesDir, displayName)
        val resolver = context.contentResolver

        findLegacyExisting(targetFile)?.let { return it }
        if (targetFile.exists()) {
            // A file can already exist here without a MediaStore entry.
            targetFile = File(ringtonesDir, "${displayName.removeSuffix(".m4a")}_${java.util.UUID.randomUUID().toString().take(8)}.m4a")
        }

        var insertedUri: Uri? = null
        try {
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(targetFile).use { output ->
                    copyCancellable(input, output)
                    output.flush()
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DATA, targetFile.absolutePath)
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.TITLE, "${track.title} (Ringtone)")
                put(MediaStore.Audio.Media.ARTIST, track.artist)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.SIZE, targetFile.length())
                put(MediaStore.Audio.Media.DURATION, durationMs)
                put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                put(MediaStore.Audio.Media.IS_MUSIC, 0)
            }

            currentCoroutineContext().ensureActive()
            insertedUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Unable to register ringtone in MediaStore.")
            return insertedUri
        } catch (t: Throwable) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            runCatching { if (targetFile.exists()) targetFile.delete() }
            throw t
        }
    }

    private fun isUriVerified(expectedUri: Uri, actualUri: Uri?): Boolean {
        if (actualUri == null) return false
        if (actualUri == expectedUri) return true
        val resolver = context.contentResolver
        return runCatching { resolver.canonicalize(expectedUri) ?: expectedUri }.getOrDefault(expectedUri) ==
            runCatching { resolver.canonicalize(actualUri) ?: actualUri }.getOrDefault(actualUri)
    }

    private suspend fun copyCancellable(input: java.io.InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(32 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
        }
    }

    companion object {
        private const val SUBFOLDER_NAME = "HyperMusic"
    }
}
