package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.extractor.models.ExtractedEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionDetailsParserTest {
    @Test
    fun playlistHeaderFacepileExtractsCreatorAvatarAndUserProfileEndpoint() {
        val response = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicResponsiveHeaderRenderer": {
                              "title": {"runs": [{"text": "Community Classics"}]},
                              "subtitle": {"runs": [{"text": "Playlist"}, {"text": " • "}, {"text": "2024"}]},
                              "facepile": {
                                "avatarStackViewModel": {
                                  "avatars": [{
                                    "avatarViewModel": {
                                      "image": {"sources": [{"url": "https://example.com/facepile-avatar.jpg"}]}
                                    }
                                  }],
                                  "text": {"content": "Little Wonder Toons"},
                                  "rendererContext": {
                                    "commandContext": {
                                      "onTap": {
                                        "innertubeCommand": {
                                          "browseEndpoint": {
                                            "browseId": "UCHBOUv0Hjp4ghEO_W-XRmNw",
                                            "browseEndpointContextSupportedConfigs": {
                                              "browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_USER_CHANNEL"}
                                            }
                                          }
                                        }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val details = PlaylistParser.parsePlaylistDetails(response)
        assertEquals("Little Wonder Toons", details.creator)
        assertEquals("UCHBOUv0Hjp4ghEO_W-XRmNw", details.creatorId)
        assertEquals("https://example.com/facepile-avatar.jpg", details.creatorAvatarUrl)
        assertTrue(details.creatorIsUserProfile)
    }

    @Test
    fun podcastShowExtractsUserChannelCreatorAndEpisodeContinuation() {
        val showJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicResponsiveHeaderRenderer": {
                              "title": {"runs": [{"text": "Tech Show"}]},
                              "subtitle": {"runs": [{"text": "Podcast"}]},
                              "straplineTextOne": {
                                "runs": [{
                                  "text": "Host Name",
                                  "navigationEndpoint": {
                                    "browseEndpoint": {
                                      "browseId": "UChost123",
                                      "browseEndpointContextSupportedConfigs": {
                                        "browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_USER_CHANNEL"}
                                      }
                                    }
                                  }
                                }]
                              }
                            }
                          }]
                        }
                      }
                    }
                  }],
                  "secondaryContents": {
                    "sectionListRenderer": {
                      "contents": [{
                        "musicShelfRenderer": {
                          "contents": [{
                            "musicMultiRowListItemRenderer": {
                              "onTap": {"watchEndpoint": {"videoId": "ep1"}},
                              "title": {"runs": [{"text": "Episode One"}]},
                              "subtitle": {"runs": [{"text": "Nov 10"}]}
                            }
                          }],
                          "continuations": [{"nextContinuationData": {"continuation": "pod_tok_2"}}]
                        }
                      }]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val show = PodcastParser.parsePodcastDetails(showJson)
        assertEquals("Host Name", show.creator)
        assertEquals("UChost123", show.creatorId)
        assertTrue(show.creatorIsUserProfile)
        assertEquals("pod_tok_2", show.continuationToken)
        assertEquals(1, show.episodes.size)
        assertEquals(
            listOf(ExtractedEntity("UChost123", "Host Name", isUserProfile = true)),
            show.episodes[0].artists?.toList()
        )

        val contJson = """
            {
              "continuationContents": {
                "musicShelfContinuation": {
                  "contents": [{
                    "musicMultiRowListItemRenderer": {
                      "onTap": {"watchEndpoint": {"videoId": "ep2"}},
                      "title": {"runs": [{"text": "Episode Two"}]},
                      "subtitle": {"runs": [{"text": "Nov 17"}]}
                    }
                  }],
                  "continuations": [{"nextContinuationData": {"continuation": "pod_tok_3"}}]
                }
              }
            }
        """.trimIndent()

        val page = PodcastParser.parsePodcastContinuation(
            contJson,
            show.creator,
            show.creatorId,
            show.artworkUrl,
            show.creatorIsUserProfile
        )
        assertEquals(1, page.tracks.size)
        assertEquals("ep2", page.tracks[0].id)
        assertEquals("pod_tok_3", page.continuationToken)
        assertEquals(
            listOf(ExtractedEntity("UChost123", "Host Name", isUserProfile = true)),
            page.tracks[0].artists?.toList()
        )
    }

    @Test
    fun playlistInitialTracksExposeCursorAndContinuationCanReturnRelatedShelves() {
        val initialJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicResponsiveHeaderRenderer": {
                              "title": {"runs": [{"text": "Mega Mix"}]}
                            }
                          }]
                        }
                      }
                    }
                  }],
                  "secondaryContents": {
                    "sectionListRenderer": {
                      "contents": [{
                        "musicPlaylistShelfRenderer": {
                          "contents": [{
                            "musicResponsiveListItemRenderer": {
                              "playlistItemData": {"videoId": "p1"},
                              "flexColumns": [
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Track 1"}]}}},
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Artist 1"}]}}}
                              ]
                            }
                          }]
                        }
                      }],
                      "continuations": [{"nextContinuationData": {"continuation": "pl_cont_2"}}]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val details = PlaylistParser.parsePlaylistDetails(initialJson)
        assertEquals(1, details.tracks.size)
        assertNull(details.shelves)
        assertEquals("pl_cont_2", details.continuationToken)

        val sectionContJson = """
            {
              "continuationContents": {
                "sectionListContinuation": {
                  "contents": [{
                    "musicCarouselShelfRenderer": {
                      "header": {"musicCarouselShelfBasicHeaderRenderer": {"title": {"runs": [{"text": "Related playlists"}]}}},
                      "contents": [{
                        "musicTwoRowItemRenderer": {
                          "title": {"runs": [{"text": "Another List"}]},
                          "navigationEndpoint": {"browseEndpoint": {"browseId": "VLPLother"}}
                        }
                      }]
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val contPage = PlaylistParser.parsePlaylistContinuation(sectionContJson, details.creator, details.creatorId, details.artworkUrl)
        assertTrue(contPage.tracks.isEmpty())
        assertEquals(1, contPage.shelves.size)
        assertEquals("Related playlists", contPage.shelves[0].title)
        assertEquals("VLPLother", contPage.shelves[0].items[0].id)
        assertNull(contPage.continuationToken)
    }

    @Test
    fun unrecognizedCollectionContinuationThrowsForPlaylistAndPodcast() {
        val unknown = """{"continuationContents":{"unexpectedContinuation":{"contents":[]}}}"""
        assertThrows(ParsingException::class.java) { PlaylistParser.parsePlaylistContinuation(unknown) }
        assertThrows(ParsingException::class.java) {
            PodcastParser.parsePodcastContinuation(unknown, null, null, null)
        }
    }

    @Test
    fun recognizedEmptyFinalPageIsValidWithoutAnotherCursor() {
        val terminal = """{"continuationContents":{"musicShelfContinuation":{"contents":[]}}}"""
        val playlist = PlaylistParser.parsePlaylistContinuation(terminal)
        val podcast = PodcastParser.parsePodcastContinuation(terminal, null, null, null)
        assertTrue(playlist.tracks.isEmpty())
        assertTrue(podcast.tracks.isEmpty())
        assertNull(playlist.continuationToken)
        assertNull(podcast.continuationToken)
    }
}
