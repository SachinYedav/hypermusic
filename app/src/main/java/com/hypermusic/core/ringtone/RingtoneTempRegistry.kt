package com.hypermusic.core.ringtone

import android.content.Context
import android.os.StatFs
import java.io.File
import java.util.UUID

/** Protects unfinished exports from cache clearing until their writer has stopped. */
class RingtoneTempRegistry {
    private val activePaths = mutableSetOf<String>()

    @Synchronized
    fun allocateExport(context: Context): File {
        val dir = File(context.cacheDir, TEMP_DIR_NAME)
        check(dir.isDirectory || dir.mkdirs()) { "Unable to create the ringtone export directory." }
        clearInactive(context)
        // Check space on the volume that holds the temporary export.
        check(StatFs(dir.path).availableBytes > 10L * 1024 * 1024) {
            "Not enough space to create a ringtone. Free some storage and try again."
        }
        return File(dir, "export_${UUID.randomUUID()}.m4a").also { activePaths += it.absolutePath }
    }

    @Synchronized
    fun releaseAndDelete(file: File?) {
        if (file == null) return
        activePaths -= file.absolutePath
        runCatching { file.delete() }
    }

    @Synchronized
    fun clearInactive(context: Context) {
        File(context.cacheDir, TEMP_DIR_NAME).listFiles()?.forEach { file ->
            if (file.absolutePath !in activePaths) runCatching { file.delete() }
        }
    }

    companion object {
        const val TEMP_DIR_NAME = "ringtone_temp"
    }
}
