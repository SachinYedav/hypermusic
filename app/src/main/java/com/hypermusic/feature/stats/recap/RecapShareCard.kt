package com.hypermusic.feature.stats.recap

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.designsystem.theme.ShapeXs
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.utils.DynamicColors
import com.hypermusic.feature.stats.StatsFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Immutable
internal data class RecapCardTheme(
    val name: String,
    val backgroundBrush: Brush,
    val borderColor: Color,
    val primaryTextColor: Color,
    val secondaryTextColor: Color,
    val accentColor: Color,
    val pillBackground: Color,
    val previewColor: Color
)

internal fun recapCardThemes(colors: DynamicColors?): List<RecapCardTheme> {
    val dynamicBrush = if (colors != null) {
        Brush.linearGradient(listOf(colors.gradientTop, colors.gradientMid, colors.gradientDark))
    } else {
        Brush.linearGradient(listOf(Color(0xFF281C22), Color(0xFF141115)))
    }
    return listOf(
        RecapCardTheme(
            name = "Dynamic Artwork",
            backgroundBrush = dynamicBrush,
            borderColor = colors?.dominant?.copy(alpha = 0.55f) ?: Color(0xFF4F3841),
            primaryTextColor = colors?.titleText ?: Color.White,
            secondaryTextColor = (colors?.titleText ?: Color.White).copy(alpha = 0.74f),
            accentColor = Color.White,
            pillBackground = Color.White.copy(alpha = 0.14f),
            previewColor = colors?.dominant ?: Color(0xFF422D36)
        ),
        RecapCardTheme(
            name = "Acid Lime",
            backgroundBrush = Brush.linearGradient(listOf(Color(0xFF0E291A), Color(0xFF06120B))),
            borderColor = Color(0xFF388E56),
            primaryTextColor = Color(0xFFF3FCEB),
            secondaryTextColor = Color(0xFFAAD8B8),
            accentColor = Color(0xFFC4FF61),
            pillBackground = Color(0xFFC4FF61).copy(alpha = 0.14f),
            previewColor = Color(0xFFC4FF61)
        ),
        RecapCardTheme(
            name = "Solar Flare",
            backgroundBrush = Brush.linearGradient(listOf(Color(0xFF3D0C1D), Color(0xFF1A060B))),
            borderColor = Color(0xFF9E2A48),
            primaryTextColor = Color(0xFFFFF4F0),
            secondaryTextColor = Color(0xFFE7B8BF),
            accentColor = Color(0xFFFF7A59),
            pillBackground = Color(0xFFFF7A59).copy(alpha = 0.16f),
            previewColor = Color(0xFFFF7A59)
        ),
        RecapCardTheme(
            name = "Deep Ocean",
            backgroundBrush = Brush.linearGradient(listOf(Color(0xFF0E2239), Color(0xFF06101B))),
            borderColor = Color(0xFF2B5A8C),
            primaryTextColor = Color(0xFFF2F7FF),
            secondaryTextColor = Color(0xFFB3CCE6),
            accentColor = Color(0xFF60A5FA),
            pillBackground = Color(0xFF60A5FA).copy(alpha = 0.16f),
            previewColor = Color(0xFF2563EB)
        ),
        RecapCardTheme(
            name = "Obsidian Chrome",
            backgroundBrush = Brush.verticalGradient(listOf(Color(0xFF141418), Color(0xFF060608))),
            borderColor = Color(0xFF303039),
            primaryTextColor = Color.White,
            secondaryTextColor = Color(0xFFA6A6B2),
            accentColor = Color.White,
            pillBackground = Color.White.copy(alpha = 0.10f),
            previewColor = Color(0xFF141418)
        ),
        RecapCardTheme(
            name = "Zine Paper",
            backgroundBrush = Brush.verticalGradient(listOf(Color(0xFFF8F6F0), Color(0xFFEAE6DB))),
            borderColor = Color(0xFFCFC9BA),
            primaryTextColor = Color(0xFF111114),
            secondaryTextColor = Color(0xFF5C5B63),
            accentColor = Color(0xFFDC143C),
            pillBackground = Color(0xFF111114).copy(alpha = 0.08f),
            previewColor = Color(0xFFF8F6F0)
        )
    )
}

@Composable
internal fun RecapSharePosterCard(
    event: RecapEventSpec,
    summary: ListeningStatsSummary,
    theme: RecapCardTheme,
    modifier: Modifier = Modifier
) {
    val leadTrack = summary.topTracks.firstOrNull()
    val leadArtist = summary.topArtists.firstOrNull()
    val heroArtwork = leadTrack?.track?.artwork ?: leadArtist?.artworkUrl
    val dividerColor = theme.primaryTextColor.copy(alpha = 0.14f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(ShapeLg)
            .background(theme.backgroundBrush)
            .border(BorderStroke(1.dp, theme.borderColor.copy(alpha = 0.6f)), ShapeLg)
            .padding(20.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column {
                    Text(
                        text = "YEAR IN REVIEW",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        ),
                        color = theme.accentColor
                    )
                    Text(
                        text = "${event.shortBadge} RECAP",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 26.sp,
                            letterSpacing = (-0.5).sp
                        ),
                        color = theme.primaryTextColor
                    )
                }
            }

            if (leadTrack != null || leadArtist != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ShapeSm)
                        .background(theme.pillBackground)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(heroArtwork)
                            .allowHardware(false)
                            .crossfade(false)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(ShapeXs)
                            .background(theme.primaryTextColor.copy(alpha = 0.08f))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (leadTrack != null) "TOP TRACK" else "TOP ARTIST",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.9.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = theme.accentColor
                        )
                        Text(
                            text = leadTrack?.track?.title ?: leadArtist?.name.orEmpty(),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = theme.primaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = if (leadTrack != null) {
                            "${leadTrack.track.artist} • ${StatsFormatters.formatPlayCount(leadTrack.playCount)}"
                        } else {
                            StatsFormatters.formatPlayCount(leadArtist?.playCount ?: 0)
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = theme.secondaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PosterMetricBlock(
                    label = "LISTENED",
                    value = StatsFormatters.formatDuration(summary.totalListenTimeMs),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
                PosterMetricBlock(
                    label = "PLAYS",
                    value = "${summary.totalPlays}",
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
                PosterMetricBlock(
                    label = "SONGS",
                    value = "${summary.uniqueTracksCount}",
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
                PosterMetricBlock(
                    label = "STREAK",
                    value = if (summary.longestStreakDays > 0) "${summary.longestStreakDays}d" else "—",
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
            }

            val topArtists = summary.topArtists.take(3)
            val topSongs = summary.topTracks.take(3)
            if (topArtists.isNotEmpty() || topSongs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(dividerColor)
                )
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (topArtists.isNotEmpty()) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = "TOP ARTISTS",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    letterSpacing = 0.8.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = theme.accentColor
                            )
                            topArtists.forEachIndexed { idx, artist ->
                                Text(
                                    text = "${idx + 1}. ${artist.name}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = theme.primaryTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (topSongs.isNotEmpty()) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = "TOP SONGS",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    letterSpacing = 0.8.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = theme.accentColor
                            )
                            topSongs.forEachIndexed { idx, stat ->
                                Text(
                                    text = "${idx + 1}. ${stat.track.title}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = theme.primaryTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(dividerColor)
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HyperMusic",
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.secondaryTextColor
                )
                Text(
                    text = "${summary.uniqueArtistsCount} artists • ${summary.dailyActivity.size} active days",
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.secondaryTextColor
                )
            }
        }
    }
}

@Composable
private fun PosterMetricBlock(
    label: String,
    value: String,
    theme: RecapCardTheme,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            ),
            color = theme.primaryTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                letterSpacing = 0.6.sp
            ),
            color = theme.secondaryTextColor,
            maxLines = 1
        )
    }
}

internal suspend fun shareRecapCardBitmap(
    context: Context,
    graphicsLayer: GraphicsLayer,
    event: RecapEventSpec
): Boolean = runCatching {
    val bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
    val shareDir = File(context.cacheDir, "shared_stats").apply { mkdirs() }
    val staleCutoff = System.currentTimeMillis() - 3_600_000L
    val safeKey = event.key.replace(Regex("[^A-Za-z0-9_]"), "_")
    withContext(Dispatchers.IO) {
        shareDir.listFiles()?.forEach { existing ->
            if (existing.lastModified() < staleCutoff) {
                existing.delete()
            }
        }
        val outputFile = File(shareDir, "hypermusic_recap_${safeKey}_${System.currentTimeMillis()}.png")
        FileOutputStream(outputFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        outputFile
    }.let { outputFile ->
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outputFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "My ${event.title} (${event.periodLabel}) on HyperMusic")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share ${event.title}"))
    }
    true
}.getOrElse { false }
