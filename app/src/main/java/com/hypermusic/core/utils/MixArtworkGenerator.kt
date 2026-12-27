package com.hypermusic.core.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.min

/**
 * Stores versioned WebP covers in filesDir for reuse across mix surfaces.
 */
class MixArtworkGenerator(private val context: Context) {

    private val outputDir: File
        get() = File(context.filesDir, ARTWORK_DIR_NAME)

    suspend fun generateMixCover(
        mixId: String,
        candidateUrls: List<String>,
        versionMs: Long
    ): String? = withContext(Dispatchers.IO) {
        val safeMixId = mixId.replace(SAFE_ID_REGEX, "_")
        try {
            val bitmaps = loadSeedBitmaps(candidateUrls)
            val baseColor = extractBaseColor(bitmaps.firstOrNull())
            val output = renderCoverBitmap(bitmaps, baseColor)
            val coverName = "${safeMixId}_${versionMs}_${UUID.randomUUID()}"
            val targetFile = writeCoverFile(outputDir, coverName, output)
            output.recycle()
            targetFile?.toURI()?.toString()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w("MixArtworkGenerator", "Failed to generate cover for mix $mixId", e)
            null
        }
    }

    private suspend fun loadSeedBitmaps(candidateUrls: List<String>): List<Bitmap> {
        val resolvedUrls = candidateUrls.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .mapNotNull { ArtworkUrlResolver.resolveUrl(it, ArtworkQuality.CARD) }
            .distinct()
            .take(MAX_COLLAGE_IMAGES)
            .toList()

        val bitmaps = mutableListOf<Bitmap>()
        val imageLoader = Coil.imageLoader(context)
        for (url in resolvedUrls) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(SOURCE_BITMAP_SIZE)
                    .allowHardware(false)
                    .build()
                val result = imageLoader.execute(request)
                if (result is SuccessResult) {
                    val bmp = result.drawable.toBitmap(
                        width = result.drawable.intrinsicWidth.takeIf { it > 0 } ?: SOURCE_BITMAP_SIZE,
                        height = result.drawable.intrinsicHeight.takeIf { it > 0 } ?: SOURCE_BITMAP_SIZE,
                        config = Bitmap.Config.ARGB_8888
                    )
                    bitmaps.add(bmp)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("MixArtworkGenerator", "Failed to load seed artwork: $url", e)
            }
        }
        return bitmaps
    }

    private fun writeCoverFile(dir: File, coverName: String, output: Bitmap): File? {
        if (!dir.exists() && !dir.mkdirs()) {
            return null
        }
        val targetFile = File(dir, "$coverName.webp")
        val tempFile = File(dir, "${coverName}_${UUID.randomUUID()}.tmp")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(tempFile).use { stream ->
            check(output.compress(format, WEBP_QUALITY, stream))
        }
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        return targetFile
    }

    fun removeStaleMixArtwork(mixId: String, keepUri: String) {
        val safeMixId = mixId.replace(SAFE_ID_REGEX, "_")
        try {
            outputDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("${safeMixId}_") && file.toURI().toString() != keepUri) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            Logger.w("MixArtworkGenerator", "Failed to clean up old cover for mix $mixId", e)
        }
    }

    fun deleteMixArtwork(mixId: String) {
        val safeMixId = mixId.replace(SAFE_ID_REGEX, "_")
        val dir = outputDir
        if (!dir.exists()) return
        try {
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith("${safeMixId}_")) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            Logger.w("MixArtworkGenerator", "Failed to delete cover for mix $mixId", e)
        }
    }

    private fun extractBaseColor(firstBitmap: Bitmap?): Int {
        if (firstBitmap == null) return DEFAULT_BASE_COLOR
        val palette = Palette.from(firstBitmap).generate()
        val picked = palette.vibrantSwatch?.rgb
            ?: palette.darkVibrantSwatch?.rgb
            ?: palette.dominantSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: DEFAULT_BASE_COLOR

        val hsv = FloatArray(3)
        Color.colorToHSV(picked, hsv)
        hsv[1] = hsv[1].coerceIn(0.28f, 0.78f)
        hsv[2] = hsv[2].coerceIn(0.28f, 0.52f)
        return Color.HSVToColor(hsv)
    }

    private fun renderCoverBitmap(bitmaps: List<Bitmap>, baseColor: Int): Bitmap {
        val size = COVER_SIZE_PX
        val sizeF = size.toFloat()
        val center = sizeF / 2f
        val bitmap = createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val deepColor = ColorUtils.blendARGB(baseColor, Color.BLACK, 0.58f)
        val midColor = ColorUtils.blendARGB(baseColor, Color.BLACK, 0.22f)
        val glowTint = ColorUtils.blendARGB(baseColor, Color.WHITE, 0.28f)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, sizeF,
                intArrayOf(midColor, baseColor, deepColor),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizeF, sizeF, bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                center, center, sizeF * 0.62f,
                intArrayOf(ColorUtils.setAlphaComponent(glowTint, 76), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizeF, sizeF, glowPaint)

        drawSoundwaves(canvas, sizeF, center, baseColor)
        drawCircleCollage(canvas, sizeF, center, bitmaps)

        return bitmap
    }

    private fun drawSoundwaves(canvas: Canvas, sizeF: Float, centerY: Float, baseColor: Int) {
        val barHsv = FloatArray(3)
        Color.colorToHSV(baseColor, barHsv)
        barHsv[1] = (barHsv[1] * 1.25f).coerceIn(0.38f, 0.88f)
        barHsv[2] = (barHsv[2] * 1.48f).coerceIn(0.56f, 0.88f)
        val barTopColor = Color.HSVToColor(barHsv)
        val barBottomColor = ColorUtils.blendARGB(baseColor, barTopColor, 0.35f)

        val barCount = WAVE_BAR_PROFILES.size
        val marginX = sizeF * 0.015f
        val usableWidth = sizeF - marginX * 2f
        val slotWidth = usableWidth / barCount
        val barWidth = slotWidth * 0.44f
        val xOffset = (slotWidth - barWidth) / 2f
        val maxHalfHeight = sizeF * 0.45f
        val radius = barWidth / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF()

        for (i in 0 until barCount) {
            val (heightFactor, centerOffsetFactor, alphaFactor) = WAVE_BAR_PROFILES[i]
            val halfHeight = (maxHalfHeight * heightFactor).coerceAtLeast(radius * 1.2f)
            val barCenterY = centerY + maxHalfHeight * centerOffsetFactor
            val topY = (barCenterY - halfHeight).coerceAtLeast(sizeF * 0.02f)
            val bottomY = (barCenterY + halfHeight).coerceAtMost(sizeF * 0.98f)
            val x = marginX + i * slotWidth + xOffset

            val topAlpha = (210f * alphaFactor).toInt().coerceIn(85, 225)
            val bottomAlpha = (145f * alphaFactor).toInt().coerceIn(55, 165)

            paint.shader = LinearGradient(
                x, topY, x, bottomY,
                intArrayOf(
                    ColorUtils.setAlphaComponent(barTopColor, topAlpha),
                    ColorUtils.setAlphaComponent(barTopColor, (topAlpha * 0.92f).toInt()),
                    ColorUtils.setAlphaComponent(barBottomColor, bottomAlpha)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            rect.set(x, topY, x + barWidth, bottomY)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    private fun drawCircleCollage(
        canvas: Canvas,
        sizeF: Float,
        center: Float,
        bitmaps: List<Bitmap>
    ) {
        when (bitmaps.size) {
            0 -> {
                val badgeRadius = sizeF * 0.16f
                val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ColorUtils.setAlphaComponent(Color.WHITE, 46)
                }
                canvas.drawCircle(center, center, badgeRadius, badgePaint)
            }
            1 -> {
                drawCircularBitmap(canvas, bitmaps[0], center, center, sizeF * 0.52f)
            }
            2 -> {
                drawCircularBitmap(canvas, bitmaps[1], center + sizeF * 0.16f, center, sizeF * 0.40f)
                drawCircularBitmap(canvas, bitmaps[0], center - sizeF * 0.15f, center, sizeF * 0.44f)
            }
            else -> {
                drawCircularBitmap(canvas, bitmaps[1], center - sizeF * 0.24f, center, sizeF * 0.34f)
                drawCircularBitmap(canvas, bitmaps[2], center + sizeF * 0.24f, center, sizeF * 0.34f)
                drawCircularBitmap(canvas, bitmaps[0], center, center, sizeF * 0.43f)
            }
        }
    }

    private fun drawCircularBitmap(
        canvas: Canvas,
        source: Bitmap,
        centerX: Float,
        centerY: Float,
        diameter: Float
    ) {
        val diamInt = diameter.toInt().coerceAtLeast(1)
        val circleBitmap = createBitmap(diamInt, diamInt, Bitmap.Config.ARGB_8888)
        val circleCanvas = Canvas(circleBitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = diamInt / 2f

        circleCanvas.drawCircle(r, r, r, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)

        val srcSize = min(source.width, source.height)
        val srcLeft = (source.width - srcSize) / 2
        val srcTop = (source.height - srcSize) / 2
        val srcRect = Rect(srcLeft, srcTop, srcLeft + srcSize, srcTop + srcSize)
        val dstRect = RectF(0f, 0f, diamInt.toFloat(), diamInt.toFloat())
        circleCanvas.drawBitmap(source, srcRect, dstRect, paint)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(Color.BLACK, 64)
        }
        canvas.drawCircle(centerX, centerY + r * 0.03f, r * 0.99f, shadowPaint)
        canvas.drawBitmap(circleBitmap, centerX - r, centerY - r, null)
        circleBitmap.recycle()
    }

    private companion object {
        const val ARTWORK_DIR_NAME = "mix_artwork"
        const val COVER_SIZE_PX = 1024
        const val SOURCE_BITMAP_SIZE = 544
        const val WEBP_QUALITY = 90
        const val MAX_COLLAGE_IMAGES = 3
        const val DEFAULT_BASE_COLOR = 0xFF2D3240.toInt()
        val SAFE_ID_REGEX = Regex("[^a-zA-Z0-9_-]")
        val WAVE_BAR_PROFILES = listOf(
            Triple(0.28f, -0.02f, 0.62f),
            Triple(0.46f, 0.04f, 0.72f),
            Triple(0.60f, -0.06f, 0.82f),
            Triple(0.50f, 0.05f, 0.78f),
            Triple(0.76f, -0.03f, 0.90f),
            Triple(0.92f, -0.04f, 0.96f),
            Triple(0.70f, 0.02f, 0.88f),
            Triple(0.64f, -0.05f, 0.84f),
            Triple(0.84f, 0.03f, 0.92f),
            Triple(0.95f, -0.01f, 1.00f),
            Triple(0.78f, 0.04f, 0.90f),
            Triple(0.68f, -0.06f, 0.86f),
            Triple(0.54f, 0.05f, 0.78f),
            Triple(0.38f, -0.02f, 0.68f),
            Triple(0.24f, 0.06f, 0.58f)
        )
    }
}
