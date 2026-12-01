package com.hypermusic.feature.ringtone

import androidx.compose.runtime.*
import com.hypermusic.core.model.Track
import com.hypermusic.core.ringtone.RingtoneSourceResolver
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject

@Composable
fun rememberCanEditRingtone(track: Track?): Boolean {
    val resolver: RingtoneSourceResolver = koinInject()
    var available by remember(track) { mutableStateOf(false) }
    LaunchedEffect(track) {
        available = try { track != null && resolver.canOffer(track) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
    }
    return available
}
