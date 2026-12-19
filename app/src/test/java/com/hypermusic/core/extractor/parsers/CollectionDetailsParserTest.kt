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

    @Test
    fun playlistExtractsSortOptionsMetadataAndTrackSemanticFields() {
        val playlistJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicResponsiveHeaderRenderer": {
                              "title": {"runs": [{"text": "Indie Essentials"}]},
                              "subtitle": {"runs": [{"text": "Chart"}, {"text": " • "}, {"text": "2026"}]},
                              "secondSubtitle": {"runs": [{"text": "20 songs"}, {"text": " • "}, {"text": "1 hour, 18 minutes"}]},
                              "description": {"musicDescriptionShelfRenderer": {"description": {"runs": [{"text": "Curated daily"}]}}}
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
                          "header": {
                            "musicSideAlignedItemRenderer": {
                              "startItems": [{
                                "sortFilterSubMenuRenderer": {
                                  "subMenuItems": [
                                    {
                                      "title": "Default ordering",
                                      "selected": true,
                                      "navigationEndpoint": {"executeEntityCommand": {"commandEntityKey": "key_default"}}
                                    },
                                    {
                                      "title": "Newest first",
                                      "selected": false,
                                      "navigationEndpoint": {"executeEntityCommand": {"commandEntityKey": "key_newest"}}
                                    }
                                  ]
                                }
                              }]
                            }
                          },
                          "contents": [{
                            "musicResponsiveListItemRenderer": {
                              "playlistItemData": {
                                "playlistSetVideoId": "SET_1",
                                "videoId": "vid_1",
                                "voteSortValue": 1760109918
                              },
                              "fixedColumns": [{"musicResponsiveListItemFixedColumnRenderer": {"text": {"runs": [{"text": "3:45"}]}}}],
                              "flexColumns": [
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Night Drive"}]}}},
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [
                                  {"text": "Arijit Singh", "navigationEndpoint": {"browseEndpoint": {"browseId": "UC123", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}}}}}
                                ]}}},
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "55M plays"}]}}},
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [
                                  {"text": "Midnight Album", "navigationEndpoint": {"browseEndpoint": {"browseId": "MPREb_mid", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ALBUM"}}}}}
                                ]}}}
                              ]
                            }
                          }]
                        }
                      }]
                    }
                  }
                }
              },
              "frameworkUpdates": {
                "entityBatchUpdate": {
                  "mutations": [
                    {
                      "entityKey": "key_default",
                      "payload": {"commandEntity": {"command": {"browseSectionListReloadEndpoint": {"continuation": {"reloadContinuationData": {"continuation": "tok_default"}}}}}}
                    },
                    {
                      "entityKey": "key_newest",
                      "payload": {"commandEntity": {"command": {"browseSectionListReloadEndpoint": {"continuation": {"reloadContinuationData": {"continuation": "tok_newest"}}}}}}
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val details = PlaylistParser.parsePlaylistDetails(playlistJson)
        assertEquals("Chart", details.collectionTypeLabel)
        assertEquals("2026", details.year)
        assertEquals("20 songs", details.itemCountText)
        assertEquals("1 hour, 18 minutes", details.totalDurationText)
        assertEquals("Curated daily", details.description)
        assertEquals(2, details.sortOptions.size)
        assertEquals("tok_default", details.sortOptions[0].reloadToken)
        assertEquals("NEWEST", details.sortOptions[1].id)
        assertEquals("tok_newest", details.sortOptions[1].reloadToken)

        val track = details.tracks.single()
        assertEquals("SET_1", track.occurrenceId)
        assertEquals(225.0, track.duration, 0.01)
        assertEquals("55M plays", track.playCountText)
        assertEquals(55_000_000L, track.playCountEstimate)
        assertEquals("Midnight Album", track.album)
        assertEquals("MPREb_mid", track.albumId)
        assertEquals(1760109918L, track.voteSortValue)
    }

    @Test
    fun podcastExtractsSortChipsAndSplitsViewsFromPublishedDate() {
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
                              "title": {"runs": [{"text": "Science Podcast"}]}
                            }
                          }]
                        }
                      }
                    }
                  }],
                  "secondaryContents": {
                    "sectionListRenderer": {
                      "header": {
                        "chipCloudRenderer": {
                          "chips": [{
                            "chipCloudChipRenderer": {
                              "text": {"runs": [{"text": "Latest"}]},
                              "navigationEndpoint": {
                                "openPopupAction": {
                                  "popup": {
                                    "menuPopupRenderer": {
                                      "items": [
                                        {
                                          "menuNavigationItemRenderer": {
                                            "text": {"simpleText": "Latest"},
                                            "icon": {"iconType": "CHECK"},
                                            "navigationEndpoint": {"browseSectionListReloadEndpoint": {"continuation": {"reloadContinuationData": {"continuation": "pod_latest"}}}}
                                          }
                                        },
                                        {
                                          "menuNavigationItemRenderer": {
                                            "text": {"simpleText": "Popular"},
                                            "navigationEndpoint": {"browseSectionListReloadEndpoint": {"continuation": {"reloadContinuationData": {"continuation": "pod_popular"}}}}
                                          }
                                        }
                                      ]
                                    }
                                  }
                                }
                              }
                            }
                          }]
                        }
                      },
                      "contents": [{
                        "musicShelfRenderer": {
                          "contents": [{
                            "musicMultiRowListItemRenderer": {
                              "onTap": {"watchEndpoint": {"videoId": "ep_a"}},
                              "title": {"runs": [{"text": "Sleep Protocol"}]},
                              "subtitle": {"runs": [{"text": "109K views"}, {"text": " • "}, {"text": "21h ago"}]},
                              "playbackProgress": {"musicPlaybackProgressRenderer": {"durationText": {"runs": [{"text": " • "}, {"text": "1 hr 10 min"}]}}}
                            }
                          }]
                        }
                      }]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val details = PodcastParser.parsePodcastDetails(showJson)
        assertEquals(2, details.sortOptions.size)
        assertTrue(details.sortOptions[0].isSelected)
        assertEquals("pod_popular", details.sortOptions[1].reloadToken)

        val ep = details.episodes.single()
        assertEquals("109K views", ep.playCountText)
        assertEquals(109_000L, ep.playCountEstimate)
        assertEquals("21h ago", ep.publishedAtText)
        assertEquals("21h ago", ep.releaseDate)
        assertEquals(4200.0, ep.duration, 0.01)
    }

    @Test
    fun podcastHeaderExtractsMetadataWithoutPromotingYearOrCountToCreator() {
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
                              "title": {"runs": [{"text": "Daily News"}]},
                              "subtitle": {"runs": [{"text": "Podcast"}, {"text": " • "}, {"text": "2025"}]},
                              "secondSubtitle": {"runs": [{"text": "18 episodes"}]}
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

        val details = PodcastParser.parsePodcastDetails(showJson)
        assertEquals("Unknown Creator", details.creator)
        assertNull(details.creatorId)
        assertEquals("Podcast", details.collectionTypeLabel)
        assertEquals("2025", details.year)
        assertEquals("18 episodes", details.itemCountText)
    }

    @Test
    fun albumDetailsPopulatesSingleAndMultiArtistCreditsCleanly() {
        val albumJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicResponsiveHeaderRenderer": {
                              "title": {"runs": [{"text": "After Hours"}]},
                              "straplineTextOne": {
                                "runs": [{
                                  "text": "The Weeknd",
                                  "navigationEndpoint": {
                                    "browseEndpoint": {
                                      "browseId": "UC0WP5P-ufpRfjbN6OWwLB4g",
                                      "browseEndpointContextSupportedConfigs": {
                                        "browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}
                                      }
                                    }
                                  }
                                }]
                              },
                              "subtitle": {"runs": [{"text": "Album"}, {"text": " • "}, {"text": "2020"}]}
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
                            "musicResponsiveListItemRenderer": {
                              "playlistItemData": {"videoId": "alone_again"},
                              "flexColumns": [
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Alone Again"}]}}},
                                {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "4:10"}]}}}
                              ]
                            }
                          }]
                        }
                      }]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val album = AlbumParser.parseAlbumDetails(albumJson, "MPREb_after_hours")
        assertEquals("The Weeknd", album.artist)
        assertEquals(
            listOf(ExtractedEntity("UC0WP5P-ufpRfjbN6OWwLB4g", "The Weeknd")),
            album.artists?.toList()
        )
        assertEquals(
            listOf(ExtractedEntity("UC0WP5P-ufpRfjbN6OWwLB4g", "The Weeknd")),
            album.tracks.single().artists?.toList()
        )
    }
}
