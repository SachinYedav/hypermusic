package com.hypermusic.core.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkUrlResolverTest {

    @Test
    fun backdropQualityPreservesWidescreenDimensionsWithoutSquareCrop() {
        val small = "https://lh3.googleusercontent.com/sample-key=w544-h306-l90-rj"
        val resolved = ArtworkUrlResolver.resolveUrl(small, ArtworkQuality.BACKDROP)

        assertEquals(
            "https://lh3.googleusercontent.com/sample-key=w1500-h844-l90-rj",
            resolved
        )
    }

    @Test
    fun heroQualityStillResolvesSquareArtwork() {
        val raw = "https://lh3.googleusercontent.com/sample-key=w120-h120-l90-rj"
        assertEquals(
            "https://lh3.googleusercontent.com/sample-key=w1200-h1200-c-l90-rj",
            ArtworkUrlResolver.resolveUrl(raw, ArtworkQuality.HERO)
        )
    }

    @Test
    fun videoThumbnailPreservesSixteenToNineForCompactQueueArt() {
        val cdn = "https://lh3.googleusercontent.com/sample-key=w544-h306-l90-rj"
        assertEquals(
            "https://lh3.googleusercontent.com/sample-key=w320-h180-c-l90-rj",
            ArtworkUrlResolver.resolveUrl(cdn, ArtworkQuality.VIDEO_THUMBNAIL)
        )
        val ytimg = "https://i.ytimg.com/vi/abc123/hqdefault.jpg"
        assertEquals(
            "https://i.ytimg.com/vi/abc123/mqdefault.jpg",
            ArtworkUrlResolver.resolveUrl(ytimg, ArtworkQuality.VIDEO_THUMBNAIL)
        )
    }

    @Test
    fun cardQualityAndFallbacksPreferLetterboxFreeSixteenToNineVariants() {
        val raw = "https://i.ytimg.com/vi/abc123/sddefault.jpg?sqp=-oaymwEWCKoDEPABIAQqCghqEJQEGHgg6AJIWg"
        val resolved = ArtworkUrlResolver.resolveUrl(raw, ArtworkQuality.CARD)
        assertEquals("https://i.ytimg.com/vi/abc123/maxresdefault.jpg", resolved)
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/abc123/mqdefault.jpg",
                "https://i.ytimg.com/vi/abc123/sddefault.jpg",
                "https://i.ytimg.com/vi/abc123/hqdefault.jpg"
            ),
            ArtworkUrlResolver.fallbackUrls(resolved!!)
        )
    }
}
