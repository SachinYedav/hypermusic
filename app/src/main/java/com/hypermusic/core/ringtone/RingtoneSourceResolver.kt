package com.hypermusic.core.ringtone

import android.net.Uri
import androidx.core.net.toUri
import com.hypermusic.core.data.repository.DeviceMediaRepository
import com.hypermusic.core.data.repository.DownloadAvailability
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class RingtoneSourceResolver(
    private val deviceMediaRepository: DeviceMediaRepository,
    private val downloadAvailability: DownloadAvailability
) {
    private fun validKind(track: Track): Boolean = RingtonePolicy.isMedia(track.trackType) &&
        !track.id.startsWith("MPSP") && !track.id.startsWith("MPP")

    suspend fun canOffer(track: Track): Boolean = withContext(Dispatchers.IO) {
        if (!validKind(track)) return@withContext false
        if (track.isDeviceOrigin()) deviceMediaRepository.isDeviceUriReadable(track.id)
        else downloadAvailability.find(track.id).file != null
    }

    suspend fun resolve(track: Track): Uri = withContext(Dispatchers.IO) {
        require(validKind(track)) { "This item cannot be used as a ringtone." }
        if (track.isDeviceOrigin()) {
            check(deviceMediaRepository.isDeviceUriReadable(track.id)) { "This audio file is no longer available." }
            track.id.toUri()
        } else {
            val file = downloadAvailability.find(track.id).file
                ?: throw IOException("Download this track before editing it as a ringtone.")
            Uri.fromFile(file)
        }
    }
}
