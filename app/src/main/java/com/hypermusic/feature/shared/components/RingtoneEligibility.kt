package com.hypermusic.feature.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.hypermusic.core.model.Track
import com.hypermusic.core.ringtone.RingtoneSourceResolver
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject

@Composable
fun rememberCanEditRingtone(track: Track?): Boolean {
    val resolver: RingtoneSourceResolver = koinInject()
    var available by remember(track) { mutableStateOf(false) }
    LaunchedEffect(track) {
        available = try {
            track != null && resolver.canOffer(track)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
    return available
}
