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
}
