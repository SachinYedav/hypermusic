package com.hypermusic.core.designsystem.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Size
import coil.transform.Transformation
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.ArtworkUrlResolver

/** Blurred artwork layer using hardware GPU blur on Android 12+ and a downsampled fallback below. */
@Composable
fun BlurredArtworkImage(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    blurRadius: Dp = 56.dp,
    edgeScale: Float = 1.12f,
    crossfadeMs: Int = 300
) {
    val context = LocalContext.current
    val resolvedUrl = remember(artworkUrl) {
        ArtworkUrlResolver.resolveUrl(artworkUrl, ArtworkQuality.THUMBNAIL)
    }
    val useSoftwareBlurFallback = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    val request = remember(context, resolvedUrl, useSoftwareBlurFallback, crossfadeMs) {
        resolvedUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .size(if (useSoftwareBlurFallback) 48 else 120)
                .precision(Precision.INEXACT)
                .apply {
                    if (useSoftwareBlurFallback) {
                        allowHardware(false)
                        transformations(SmallBoxBlurTransformation(radius = 6))
                    }
                    if (crossfadeMs > 0) {
                        crossfade(crossfadeMs)
                    } else {
                        crossfade(false)
                    }
                }
                .build()
        }
    }

    if (request != null) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .fillMaxSize()
                .then(
                    if (!useSoftwareBlurFallback) {
                        Modifier.blur(
                            radius = blurRadius,
                            edgeTreatment = BlurredEdgeTreatment.Rectangle
                        )
                    } else {
                        Modifier
                    }
                )
                .graphicsLayer {
                    scaleX = edgeScale
                    scaleY = edgeScale
                }
        )
    }
}

private class SmallBoxBlurTransformation(private val radius: Int) : Transformation {
    override val cacheKey: String = "blurred_artwork_box_$radius"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width.coerceAtLeast(1)
        val h = input.height.coerceAtLeast(1)
        val r = radius.coerceIn(1, (minOf(w, h) - 1).coerceAtLeast(1))
        val working = input.copy(Bitmap.Config.ARGB_8888, true) ?: return input
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        repeat(2) {
            boxBlurPass(pixels, temp, w, h, r, horizontal = true)
            boxBlurPass(temp, pixels, w, h, r, horizontal = false)
        }
        working.setPixels(pixels, 0, w, 0, 0, w, h)
        return working
    }
}

private fun boxBlurPass(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean
) {
    val lineCount = if (horizontal) height else width
    val lineLen = if (horizontal) width else height
    val windowSize = radius * 2 + 1

    for (line in 0 until lineCount) {
        var aSum = 0
        var rSum = 0
        var gSum = 0
        var bSum = 0

        for (offset in -radius..radius) {
            val pos = offset.coerceIn(0, lineLen - 1)
            val px = if (horizontal) src[line * width + pos] else src[pos * width + line]
            aSum += (px ushr 24) and 0xFF
            rSum += (px ushr 16) and 0xFF
            gSum += (px ushr 8) and 0xFF
            bSum += px and 0xFF
        }

        for (i in 0 until lineLen) {
            val outPx = ((aSum / windowSize) shl 24) or
                ((rSum / windowSize) shl 16) or
                ((gSum / windowSize) shl 8) or
                (bSum / windowSize)
            if (horizontal) {
                dst[line * width + i] = outPx
            } else {
                dst[i * width + line] = outPx
            }

            val addPos = (i + radius + 1).coerceAtMost(lineLen - 1)
            val subPos = (i - radius).coerceAtLeast(0)
            val addPx = if (horizontal) src[line * width + addPos] else src[addPos * width + line]
            val subPx = if (horizontal) src[line * width + subPos] else src[subPos * width + line]

            aSum += ((addPx ushr 24) and 0xFF) - ((subPx ushr 24) and 0xFF)
            rSum += ((addPx ushr 16) and 0xFF) - ((subPx ushr 16) and 0xFF)
            gSum += ((addPx ushr 8) and 0xFF) - ((subPx ushr 8) and 0xFF)
            bSum += (addPx and 0xFF) - (subPx and 0xFF)
        }
    }
}
