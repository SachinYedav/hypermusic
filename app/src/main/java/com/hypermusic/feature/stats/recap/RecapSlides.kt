package com.hypermusic.feature.stats.recap

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.feature.shared.components.rememberResolvedArtistAvatarUrl
import com.hypermusic.feature.stats.StatsFormatters

@Composable
private fun RecapSlideLayout(
    content: @Composable ColumnScope.(compact: Boolean, contentWidth: Dp) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        val compact = viewportHeight < 520.dp || maxWidth > viewportHeight * 1.15f
        val horizontalPadding = if (maxWidth > 600.dp) 32.dp else 24.dp
        val contentWidth = (maxWidth - horizontalPadding * 2).coerceAtLeast(0.dp).coerceAtMost(680.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 744.dp)
                .fillMaxWidth()
                .heightIn(min = viewportHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding, vertical = if (compact) 14.dp else 20.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 22.dp)
        ) {
            content(compact, contentWidth)
        }
    }
}

@Composable
internal fun RecapAtmosphere(
    accentColor: Color,
    drift: Float,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "RecapArtworkWash")
    val motion by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(20_000, easing = FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "RecapArtworkMotion"
    )
    Canvas(modifier) {
        val center = androidx.compose.ui.geometry.Offset(
            x = size.width * (0.50f + motion * 0.08f + drift * 0.02f),
            y = size.height * (0.30f - motion * 0.035f)
        )
        val radius = size.minDimension * 0.80f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentColor.copy(alpha = 0.18f), accentColor.copy(alpha = 0.04f), Color.Transparent),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )
    }
}

@Composable
internal fun RecapIntroSlide(
    slide: RecapSlide.Intro,
    accentColor: Color,
    isActive: Boolean
) {
    val entrance by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.97f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "RecapIntroArtwork"
    )

    RecapSlideLayout { compact, contentWidth ->
        Column {
            Text("Year in review", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(slide.event.periodLabel, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }

        Box(
            modifier = Modifier.fillMaxWidth().height(if (compact) 190.dp else 300.dp),
            contentAlignment = Alignment.Center
        ) {
            val artworkSize = contentWidth.coerceAtMost(if (compact) 180.dp else 300.dp)
            MediaArtwork(
                imageUrl = slide.heroArtworkUrl,
                contentDescription = slide.event.title,
                contentScale = ContentScale.Crop,
                quality = ArtworkQuality.HERO,
                modifier = Modifier
                    .size(artworkSize)
                    .offset(x = if (compact) 10.dp else 26.dp)
                    .graphicsLayer {
                        scaleX = entrance
                        scaleY = entrance
                    }
                    .clip(ShapeLg)
            )
        }

        Column {
            Text("Listening time", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            Text(
                StatsFormatters.formatDuration(slide.totalListenTimeMs),
                color = accentColor,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SummaryMetric("Plays", slide.totalPlays.toString(), Modifier.weight(1f))
                SummaryMetric("Tracks", slide.uniqueTracksCount.toString(), Modifier.weight(1f))
                SummaryMetric("Days", slide.activeDaysCount.toString(), Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun RecapPeakSlide(
    slide: RecapSlide.PeakEra,
    accentColor: Color,
    isActive: Boolean
) {
    val maxValue = slide.breakdown.maxOfOrNull { it.listenTimeMs }?.coerceAtLeast(1L) ?: 1L
    val peak = slide.peakBucket
    val peakLabel = peak?.fullLabel ?: slide.event.periodLabel

    RecapSlideLayout { compact, _ ->
        Column {
            Text("Listening time", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
            Text(
                peakLabel,
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            peak?.let {
                Text(
                    "${StatsFormatters.formatDuration(it.listenTimeMs)} · ${slide.peakBucketPercent}%",
                    color = accentColor,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Column {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeLg,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(if (compact) 150.dp else 190.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        slide.breakdown.forEach { bucket ->
                            val value = (bucket.listenTimeMs.toFloat() / maxValue).coerceIn(0.04f, 1f)
                            val highlighted = bucket == peak
                            val animatedValue by animateFloatAsState(
                                targetValue = if (isActive) value else 0.04f,
                                animationSpec = tween(550, easing = FastOutSlowInEasing),
                                label = "RecapPeakBar${bucket.label}"
                            )
                            Column(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                verticalArrangement = Arrangement.Bottom,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Spacer(
                                    Modifier.fillMaxWidth(if (highlighted) 0.82f else 0.62f)
                                        .weight(animatedValue.coerceAtLeast(0.04f))
                                        .background(
                                            if (highlighted) accentColor else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.28f),
                                            ShapeSm
                                        )
                                )
                                Spacer(Modifier.height(9.dp))
                                Text(
                                    bucket.label,
                                    color = if (highlighted) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }
                }
            }
            slide.peakHour?.let {
                Text(
                    "Peak hour  ·  ${StatsFormatters.formatHourLabel(it.hour)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 14.dp)
                )
            }
        }
    }
}

@Composable
internal fun RecapTopTrackSlide(
    slide: RecapSlide.TopObsession,
    accentColor: Color,
    isActive: Boolean
) {
    val track = slide.leadTrack
    val entrance by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.97f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "RecapTrackArtwork"
    )
    RecapSlideLayout { compact, contentWidth ->
        Text("Most played track", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Box(Modifier.fillMaxWidth().height(if (compact) 190.dp else 310.dp), contentAlignment = Alignment.Center) {
            val cover = contentWidth.coerceAtMost(if (compact) 180.dp else 310.dp)
            Box(Modifier.size(cover).graphicsLayer { scaleX = entrance; scaleY = entrance }) {
                MediaArtwork(
                    imageUrl = track.track.artwork,
                    contentDescription = track.track.title,
                    trackType = track.track.trackType,
                    isDeviceLocal = track.track.isDeviceLocal,
                    contentScale = ContentScale.Crop,
                    quality = ArtworkQuality.HERO,
                    modifier = Modifier.fillMaxSize().clip(ShapeLg)
                )
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.68f)
                ) {
                    Text(
                        "#1",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Column {
            Text(track.track.title, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(track.track.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${StatsFormatters.formatPlayCount(track.playCount)} · ${StatsFormatters.formatDuration(track.totalListenTimeMs)}",
                color = accentColor,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
internal fun RecapRotationSlide(
    slide: RecapSlide.TopRotation,
    accentColor: Color,
    isActive: Boolean,
    currentTrackId: String?,
    isPlaying: Boolean
) {
    val maxPlays = slide.tracks.maxOfOrNull { it.playCount }?.coerceAtLeast(1) ?: 1
    RecapSlideLayout { _, _ ->
        Text("Top tracks", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            slide.tracks.forEachIndexed { index, ranked ->
                val track = ranked.track
                val playing = currentTrackId == track.id && isPlaying
                val animatedBarFraction by animateFloatAsState(
                    targetValue = if (isActive) (ranked.playCount.toFloat() / maxPlays).coerceIn(0.04f, 1f) else 0.04f,
                    animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
                    label = "RecapTrackBar_$index"
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(if (index % 2 == 0) 1f else 0.96f)
                        .align(if (index % 2 == 0) Alignment.Start else Alignment.End),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    shape = ShapeMd
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                (index + 1).toString(),
                                color = if (index == 0) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(26.dp)
                            )
                            MediaArtwork(
                                imageUrl = track.artwork,
                                contentDescription = track.title,
                                trackType = track.trackType,
                                isDeviceLocal = track.isDeviceLocal,
                                contentScale = ContentScale.Crop,
                                quality = ArtworkQuality.THUMBNAIL,
                                modifier = Modifier.size(48.dp).clip(ShapeSm)
                            )
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(track.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    if (playing) {
                                        Spacer(Modifier.width(6.dp))
                                        Box(Modifier.size(6.dp).clip(CircleShape).background(accentColor))
                                    }
                                }
                                Text(track.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                StatsFormatters.formatPlayCount(ranked.playCount),
                                color = if (index == 0) accentColor else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Box(Modifier.fillMaxWidth().padding(start = 38.dp, top = 10.dp).height(3.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f), CircleShape)) {
                            Box(
                                Modifier.fillMaxWidth(animatedBarFraction)
                                    .fillMaxHeight()
                                    .background(accentColor.copy(alpha = if (index == 0) 0.90f else 0.48f), CircleShape)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecapArtistSlide(
    slide: RecapSlide.ArtistOrbit,
    accentColor: Color,
    orbFloat: Float
) {
    val artist = slide.leadArtist
    val image = rememberResolvedArtistAvatarUrl(artist.artistId, artist.artworkUrl, preferRemoteArtistAvatar = true)
    val floatY = (orbFloat * 4f).dp
    RecapSlideLayout { compact, contentWidth ->
        Text("Top artist", modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MediaArtwork(
                imageUrl = image,
                contentDescription = artist.name,
                trackType = if (artist.isUserProfile) "user_profile" else "artist",
                contentScale = ContentScale.Crop,
                quality = ArtworkQuality.HERO,
                modifier = Modifier.size(contentWidth.coerceAtMost(if (compact) 132.dp else 190.dp)).offset(y = floatY).clip(CircleShape)
            )
            Spacer(Modifier.height(if (compact) 16.dp else 22.dp))
            Text(artist.name, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${StatsFormatters.formatPlayCount(artist.playCount)} · ${StatsFormatters.formatDuration(artist.totalListenTimeMs)}",
                color = accentColor,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 5.dp)
            )
        }

        if (slide.orbitArtists.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                slide.orbitArtists.take(4).forEach { other ->
                    val avatar = rememberResolvedArtistAvatarUrl(other.artistId, other.artworkUrl, preferRemoteArtistAvatar = true)
                    MediaArtwork(
                        imageUrl = avatar,
                        contentDescription = other.name,
                        trackType = if (other.isUserProfile) "user_profile" else "artist",
                        contentScale = ContentScale.Crop,
                        quality = ArtworkQuality.THUMBNAIL,
                        modifier = Modifier.padding(horizontal = 5.dp).size(42.dp).clip(CircleShape)
                    )
                }
            }
        } else {
            Spacer(Modifier.height(42.dp))
        }
    }
}

@Composable
internal fun RecapMilestoneSlide(
    slide: RecapSlide.Milestones,
    accentColor: Color
) {
    val album = slide.leadAlbum
    RecapSlideLayout { compact, _ ->
        Text("Highlights", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp)) {
            album?.let {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                    shape = ShapeMd
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        MediaArtwork(
                            imageUrl = it.artworkUrl,
                            contentDescription = it.title,
                            trackType = "album",
                            contentScale = ContentScale.Crop,
                            quality = ArtworkQuality.CARD,
                            modifier = Modifier.size(66.dp).clip(ShapeSm)
                        )
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("Top album", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                            Text(it.title, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${it.artistName} · ${StatsFormatters.formatPlayCount(it.playCount)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HighlightMetric("Longest listen", slide.longestSessionMs.takeIf { it > 0L }?.let(StatsFormatters::formatDuration) ?: "—", accentColor, Modifier.weight(1f))
                HighlightMetric("Best streak", slide.longestStreakDays.takeIf { it > 0 }?.let { "$it days" } ?: "—", MaterialTheme.colorScheme.onBackground, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HighlightMetric("Tracks", slide.uniqueTracksCount.toString(), MaterialTheme.colorScheme.onBackground, Modifier.weight(1f))
                HighlightMetric("Artists", slide.uniqueArtistsCount.toString(), MaterialTheme.colorScheme.onBackground, Modifier.weight(1f))
            }
            slide.biggestDay?.let {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                    shape = ShapeMd
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("Biggest day", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                            Text(StatsFormatters.formatFullDate(it.date), color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(StatsFormatters.formatPlayCount(it.playCount), color = accentColor, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Text("${slide.activeDaysCount} active days", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = ShapeMd,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(value, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HighlightMetric(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = ShapeMd,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 16.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(value, color = valueColor, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
