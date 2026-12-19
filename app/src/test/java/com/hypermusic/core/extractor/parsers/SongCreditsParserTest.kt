package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.SongCreditSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SongCreditsParserTest {

    @Test
    fun parsesDismissableTrackCreditsSectionsAndArtistLinks() {
        val json = """
            {
              "responseContext": {},
              "onResponseReceivedActions": [{
                "openPopupAction": {
                  "popup": {
                    "dismissableDialogRenderer": {
                      "title": "Song credits",
                      "sections": [
                        {
                          "dismissableDialogContentSectionRenderer": {
                            "title": {"runs": [{"text": "Performed by"}]},
                            "subtitle": {"runs": [{"text": "The Weeknd"}]}
                          }
                        },
                        {
                          "dismissableDialogContentSectionRenderer": {
                            "title": {"runs": [{"text": "Written by"}]},
                            "subtitle": {
                              "runs": [
                                {"text": "Max Martin"},
                                {"text": "\n"},
                                {"text": "Oscar Holter"}
                              ]
                            }
                          }
                        },
                        {
                          "dismissableDialogContentSectionRenderer": {
                            "title": {"runs": [{"text": "Music metadata provided by"}]},
                            "subtitle": {"runs": [{"text": "Republic Records"}]}
                          }
                        }
                      ],
                      "metadata": {
                        "musicMultiRowListItemRenderer": {
                          "thumbnail": {
                            "musicThumbnailRenderer": {
                              "thumbnail": {
                                "thumbnails": [{"url": "https://example.com/art.jpg", "width": 544, "height": 544}]
                              }
                            }
                          },
                          "title": {"runs": [{"text": "Blinding Lights"}]},
                          "subtitle": {
                            "runs": [{
                              "text": "The Weeknd",
                              "navigationEndpoint": {
                                "browseEndpoint": {
                                  "browseId": "UCweeknd123",
                                  "browseEndpointContextSupportedConfigs": {
                                    "browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}
                                  }
                                }
                              }
                            }]
                          },
                          "secondTitle": {"runs": [{"text": "Song"}, {"text": " • "}, {"text": "2019"}]}
                        }
                      }
                    }
                  }
                }
              }]
            }
        """.trimIndent()

        val parsed = requireNotNull(SongCreditsParser.parseSongCredits(json, "J7p4bzqLvCw"))
        assertEquals("J7p4bzqLvCw", parsed.videoId)
        assertEquals("Blinding Lights", parsed.title)
        assertEquals("The Weeknd", parsed.artist)
        assertEquals("https://example.com/art.jpg", parsed.artworkUrl)
        assertEquals("Song • 2019", parsed.metadataLine)
        assertEquals(listOf(ArtistInfo("UCweeknd123", "The Weeknd", isUserProfile = false)), parsed.artists)
        assertEquals(
            listOf(
                SongCreditSection("Performed by", listOf("The Weeknd")),
                SongCreditSection("Written by", listOf("Max Martin", "Oscar Holter")),
                SongCreditSection("Music metadata provided by", listOf("Republic Records"))
            ),
            parsed.sections
        )
    }

    @Test
    fun returnsEmptySectionsWhenTrackHasNoCreditsAndRejectsMalformedJson() {
        val emptyDialog = """
            {
              "responseContext": {},
              "onResponseReceivedActions": [{
                "openPopupAction": {
                  "popup": {
                    "dismissableDialogRenderer": {
                      "title": "Song credits",
                      "metadata": {
                        "musicMultiRowListItemRenderer": {
                          "title": {"runs": [{"text": "Uncredited Video"}]},
                          "subtitle": {"runs": [{"text": "Channel"}]},
                          "secondTitle": {"runs": [{"text": "Video"}]}
                        }
                      }
                    }
                  }
                }
              }]
            }
        """.trimIndent()

        val uncredited = requireNotNull(SongCreditsParser.parseSongCredits(emptyDialog, "vid_0"))
        assertEquals("Uncredited Video", uncredited.title)
        assertTrue(uncredited.sections.isEmpty())

        assertNull(SongCreditsParser.parseSongCredits("""{"responseContext":{}}""", "vid_1"))
        assertThrows(ParsingException::class.java) {
            SongCreditsParser.parseSongCredits("{}", "vid_2")
        }
    }
}
