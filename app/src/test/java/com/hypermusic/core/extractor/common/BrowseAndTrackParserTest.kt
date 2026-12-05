package com.hypermusic.core.extractor.common

import com.hypermusic.core.extractor.models.BrowseItem
import com.hypermusic.core.extractor.models.BrowseShelf
import com.hypermusic.core.extractor.models.ExtractedEntity
import com.hypermusic.core.extractor.parsers.RadioQueueParser
import com.hypermusic.core.extractor.toUiTrack
import com.hypermusic.feature.shared.state.ActionContext
import com.hypermusic.feature.shared.utils.MediaActionHandler
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseAndTrackParserTest {
    @Test
    fun userChannelResolvesToNonPlayableUserProfile() {
        val item = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "navigationEndpoint": {
                  "browseEndpoint": {
                    "browseId": "UCuserChannel123",
                    "browseEndpointContextSupportedConfigs": {
                      "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_USER_CHANNEL" }
                    }
                  }
                },
                "flexColumns": [
                  {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Curator User"}]}}},
                  {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Profile"}]}}}
                ]
              }
            }
        """.trimIndent())

        val card = requireNotNull(ItemParsers.parseSearchItem(item))
        assertEquals("user_profile", card.type)
        val track = card.toUiTrack(explicitAllowed = true)
        assertFalse(MediaActionHandler.isPlayable(track))
        assertFalse(MediaActionHandler.isArtist(track))
        assertTrue(MediaActionHandler.isUserProfile(track))
        val context = MediaActionHandler.resolveActionContext(track) as ActionContext.ArtistContext
        assertTrue(context.isUserProfile)
        assertNull(context.radioEndpoint)
    }

    @Test
    fun browsePlaylistExtractsThumbnailCornerOverlayCreatorAvatar() {
        val item = JSONObject("""
            {
              "musicTwoRowItemRenderer": {
                "title":{"runs":[{"text":"Community Vibes"}]},
                "subtitle":{"runs":[{"text":"Creator Name"}]},
                "navigationEndpoint":{
                  "browseEndpoint":{
                    "browseId":"VLPLcomm123",
                    "browseEndpointContextSupportedConfigs":{
                      "browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_PLAYLIST"}
                    }
                  }
                },
                "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://example.com/pl.jpg","width":544,"height":544}]}}},
                "thumbnailCornerOverlay":{
                  "musicThumbnailRenderer":{
                    "thumbnail":{"thumbnails":[{"url":"https://example.com/avatar.jpg","width":96,"height":96}]},
                    "onTap":{
                      "browseEndpoint":{
                        "browseId":"UCcreatorCorner",
                        "browseEndpointContextSupportedConfigs":{
                          "browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_USER_CHANNEL"}
                        }
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent())

        val card = requireNotNull(ItemParsers.parseBrowseItem(item))
        assertEquals("playlist", card.type)
        assertEquals("https://example.com/avatar.jpg", card.creatorAvatarUrl)
        assertEquals("UCcreatorCorner", card.artistId)
    }

    @Test
    fun spotlightCardExtractsUpToThreePreviewItemsAndSkipsMessages() {
        val cardShelf = JSONObject("""
            {
              "title": {
                "runs": [{
                  "text": "Top Artist",
                  "navigationEndpoint": {
                    "browseEndpoint": {
                      "browseId": "UCtopArtist",
                      "browseEndpointContextSupportedConfigs": {
                        "browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}
                      }
                    }
                  }
                }]
              },
              "subtitle": {"runs": [{"text": "Artist"}]},
              "contents": [
                {"messageRenderer": {"text": {"runs": [{"text": "Notice"}]}}},
                {
                  "musicResponsiveListItemRenderer": {
                    "overlay": {"musicItemThumbnailOverlayRenderer": {"content": {"musicPlayButtonRenderer": {"playNavigationEndpoint": {"watchEndpoint": {"videoId": "v1"}}}}}},
                    "flexColumns": [
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Hit One"}]}}},
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Song • 3:20"}]}}}
                    ]
                  }
                },
                {
                  "musicResponsiveListItemRenderer": {
                    "overlay": {"musicItemThumbnailOverlayRenderer": {"content": {"musicPlayButtonRenderer": {"playNavigationEndpoint": {"watchEndpoint": {"videoId": "v2"}}}}}},
                    "flexColumns": [
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Hit Two"}]}}},
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Song • 4:00"}]}}}
                    ]
                  }
                },
                {
                  "musicResponsiveListItemRenderer": {
                    "navigationEndpoint": {"browseEndpoint": {"browseId": "MPREb_alb1"}},
                    "flexColumns": [
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Best Album"}]}}},
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Album • 2026"}]}}}
                    ]
                  }
                },
                {
                  "musicResponsiveListItemRenderer": {
                    "overlay": {"musicItemThumbnailOverlayRenderer": {"content": {"musicPlayButtonRenderer": {"playNavigationEndpoint": {"watchEndpoint": {"videoId": "v4"}}}}}},
                    "flexColumns": [
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Ignored Fourth"}]}}},
                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Song • 2:50"}]}}}
                    ]
                  }
                }
              ]
            }
        """.trimIndent())

        val item = requireNotNull(ItemParsers.parseMusicCardShelf(cardShelf))
        val previews = requireNotNull(item.previewTracks)
        assertEquals(3, previews.size)
        assertEquals(listOf("v1", "v2", "MPREb_alb1"), previews.map { it.id })
        assertEquals("album", previews[2].type)
    }

    @Test
    fun searchTitleFallbackPreservesUserChannelPageType() {
        val response = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "navigationEndpoint": {
                  "browseEndpoint": {
                    "browseEndpointContextSupportedConfigs": {
                      "browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}
                    }
                  }
                },
                "flexColumns": [{
                  "musicResponsiveListItemFlexColumnRenderer": {
                    "text": {"runs": [{
                      "text": "Channel name",
                      "navigationEndpoint": {
                        "browseEndpoint": {
                          "browseId": "UCprofile",
                          "browseEndpointContextSupportedConfigs": {
                            "browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_USER_CHANNEL"}
                          }
                        }
                      }
                    }]}
                  }
                }]
              }
            }
        """.trimIndent())
        val item = requireNotNull(ItemParsers.parseSearchItem(response))
        assertEquals("UCprofile", item.id)
        assertEquals("user_profile", item.type)
        assertFalse(MediaActionHandler.isPlayable(item.toUiTrack(explicitAllowed = true)))
    }

    @Test
    fun cleanSpotlightFiltersItsExplicitPreviewRows() {
        val clean = BrowseItem("clean", "song", "Clean", "Artist", "")
        val explicit = clean.copy(id = "explicit", isExplicit = true)
        val spotlight = BrowseItem("MPREb_album", "album", "Album", "Artist", "",
            previewTracks = arrayOf(explicit, clean))

        assertEquals(listOf("clean"), spotlight.toUiTrack(explicitAllowed = false).previewTracks?.map { it.id })
        assertEquals(listOf("explicit", "clean"), spotlight.toUiTrack(explicitAllowed = true).previewTracks?.map { it.id })
    }

    @Test
    fun searchAndWatchNextRunsPreserveArtistUserChannelFlag() {
        val searchSong = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "navigationEndpoint": {"watchEndpoint": {"videoId": "vid1"}},
                "flexColumns": [
                  {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Track"}]}}},
                  {
                    "musicResponsiveListItemFlexColumnRenderer": {
                      "text": {
                        "runs": [
                          {"text": "Main Artist", "navigationEndpoint": {"browseEndpoint": {"browseId": "UCmain", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}}}}},
                          {"text": " & "},
                          {"text": "Guest Channel", "navigationEndpoint": {"browseEndpoint": {"browseId": "UCguest", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_USER_CHANNEL"}}}}}
                        ]
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent())

        val parsedItem = requireNotNull(ItemParsers.parseSearchItem(searchSong))
        assertEquals(
            listOf(
                ExtractedEntity("UCmain", "Main Artist", isUserProfile = false),
                ExtractedEntity("UCguest", "Guest Channel", isUserProfile = true)
            ),
            parsedItem.artists?.toList()
        )

        val panelItem = JSONObject("""
            {
              "playlistPanelVideoRenderer": {
                "videoId": "vid2",
                "title": {"runs": [{"text": "Queue Track"}]},
                "longBylineText": {
                  "runs": [
                    {"text": "Channel Host", "navigationEndpoint": {"browseEndpoint": {"browseId": "UChost", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_USER_CHANNEL"}}}}}
                  ]
                }
              }
            }
        """.trimIndent())

        val panelTrack = requireNotNull(RadioQueueParser.parsePanelTrack(panelItem, "seed"))
        assertEquals(
            listOf(ExtractedEntity("UChost", "Channel Host", isUserProfile = true)),
            panelTrack.artists?.toList()
        )
    }

    @Test
    fun multiRowShelfItemsDistinguishVideosAndSongsFromPodcastEpisodes() {
        val sections = JSONArray("""
            [{
              "musicCarouselShelfRenderer": {
                "header": {"musicCarouselShelfBasicHeaderRenderer": {"title": {"runs": [{"text": "Mixed MultiRow"}]}}},
                "contents": [
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "Music Video Clip"}]},
                      "badges": [{"musicInlineBadgeRenderer": {"icon": {"iconType": "MUSIC_EXPLICIT_BADGE"}}}],
                      "subtitle": {"runs": [{"text": "Artist • 1M views"}]},
                      "onTap": {"watchEndpoint": {"videoId": "vid_omv", "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_OMV"}}}}
                    }
                  },
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "User Video"}]},
                      "secondTitle": {"runs": [{"text": "Channel"}]},
                      "onTap": {"watchEndpoint": {"videoId": "vid_ugc", "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_UGC"}}}}
                    }
                  },
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "Audio Song"}]},
                      "subtitleBadges": [{"musicInlineBadgeRenderer": {"icon": {"iconType": "MUSIC_EXPLICIT_BADGE"}}}],
                      "secondTitle": {"runs": [{"text": "Artist"}]},
                      "onTap": {"watchEndpoint": {"videoId": "vid_atv", "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_ATV"}}}}
                    }
                  },
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "Explicit Episode Type"}]},
                      "badges": [{"musicInlineBadgeRenderer": {"icon": {"iconType": "MUSIC_EXPLICIT_BADGE"}}}],
                      "secondTitle": {"runs": [{"text": "Show A"}]},
                      "onTap": {"watchEndpoint": {"videoId": "ep_mvt", "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"}}}}
                    }
                  },
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "Fallback Episode"}]},
                      "playbackProgress": {"musicPlaybackProgressRenderer": {"durationText": {"runs": [{"text": "20 min"}]}}},
                      "onTap": {"watchEndpoint": {"videoId": "ep_prog"}}
                    }
                  },
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "Prefixed Video"}]},
                      "subtitle": {"runs": [{"text": "Video • Artist"}]},
                      "onTap": {"watchEndpoint": {"videoId": "vid_prefix"}}
                    }
                  },
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "Untyped Music"}]},
                      "secondTitle": {"runs": [{"text": "Artist"}]},
                      "description": {"runs": [{"text": "A music description"}]},
                      "onTap": {"watchEndpoint": {"videoId": "untyped_music"}}
                    }
                  },
                  {
                    "musicMultiRowListItemRenderer": {
                      "title": {"runs": [{"text": "Podcast Show"}]},
                      "onTap": {"browseEndpoint": {"browseId": "MPSPshow1"}}
                    }
                  }
                ]
              }
            }]
        """.trimIndent())

        val shelves = mutableListOf<BrowseShelf>()
        ItemParsers.extractShelves(sections, shelves)
        assertEquals(1, shelves.size)
        val byId = shelves[0].items.associate { it.id to it.type }
        assertEquals("video", byId["vid_omv"])
        assertEquals("video", byId["vid_ugc"])
        assertEquals("song", byId["vid_atv"])
        assertEquals("podcast_episode", byId["ep_mvt"])
        assertEquals("podcast_episode", byId["ep_prog"])
        assertEquals("video", byId["vid_prefix"])
        assertEquals("podcast_show", byId["MPSPshow1"])
        assertEquals("song", byId["untyped_music"])
        assertEquals(
            setOf("vid_omv", "vid_atv", "ep_mvt"),
            shelves[0].items.filter { it.isExplicit }.map { it.id }.toSet()
        )
        assertTrue(shelves[0].items.single { it.id == "vid_atv" }.isAudioTypeConfirmed)
        assertFalse(shelves[0].items.single { it.id == "untyped_music" }.isAudioTypeConfirmed)
    }

    @Test
    fun linkedArtistNamedEpisodeAndVideoMusicTypePreventFalsePodcastTag() {
        val songByArtistEpisode = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "navigationEndpoint": {"watchEndpoint": {"videoId": "song_ep_artist"}},
                "flexColumns": [
                  {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Track Title"}]}}},
                  {
                    "musicResponsiveListItemFlexColumnRenderer": {
                      "text": {
                        "runs": [
                          {"text": "Episode", "navigationEndpoint": {"browseEndpoint": {"browseId": "UCepisodeBand"}}},
                          {"text": " • 3:45"}
                        ]
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent())
        val parsedSong = requireNotNull(ItemParsers.parseSearchItem(songByArtistEpisode))
        assertEquals("song", parsedSong.type)

        val searchVideo = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "overlay": {
                  "musicItemThumbnailOverlayRenderer": {
                    "content": {
                      "musicPlayButtonRenderer": {
                        "playNavigationEndpoint": {
                          "watchEndpoint": {
                            "videoId": "vid_search_ugc",
                            "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_UGC"}}
                          }
                        }
                      }
                    }
                  }
                },
                "navigationEndpoint": {
                  "browseEndpoint": {
                    "browseId": "MPED_vid_search_ugc",
                    "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_NON_MUSIC_AUDIO_TRACK_PAGE"}}
                  }
                },
                "flexColumns": [
                  {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Live Performance"}]}}},
                  {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Creator"}]}}}
                ]
              }
            }
        """.trimIndent())
        val parsedSearchVideo = requireNotNull(ItemParsers.parseSearchItem(searchVideo))
        assertEquals("video", parsedSearchVideo.type)
        assertEquals("vid_search_ugc", parsedSearchVideo.id)

        val spotlightVideo = JSONObject("""
            {
              "title": {
                "runs": [{
                  "text": "Spotlight Video",
                  "navigationEndpoint": {
                    "watchEndpoint": {
                      "videoId": "spot_omv",
                      "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_OMV"}}
                    }
                  }
                }]
              },
              "subtitle": {"runs": [{"text": "Episode", "navigationEndpoint": {"browseEndpoint": {"browseId": "UCep"}}}]}
            }
        """.trimIndent())
        assertEquals("video", requireNotNull(ItemParsers.parseMusicCardShelf(spotlightVideo)).type)

        val twoRowVideoWithNonMusicBrowse = JSONObject("""
            {
              "musicTwoRowItemRenderer": {
                "aspectRatio": "MUSIC_TWO_ROW_ITEM_THUMBNAIL_ASPECT_RATIO_RECTANGLE_16_BY_9",
                "title": {"runs": [{"text": "Comedy Video"}]},
                "subtitle": {"runs": [{"text": "Creator • 50K views"}]},
                "navigationEndpoint": {
                  "browseEndpoint": {
                    "browseId": "VTX_video_page",
                    "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_NON_MUSIC_AUDIO_TRACK_PAGE"}}
                  }
                },
                "thumbnailOverlay": {},
                "overlay": {
                  "musicItemThumbnailOverlayRenderer": {
                    "content": {
                      "musicPlayButtonRenderer": {
                        "playNavigationEndpoint": {"watchEndpoint": {"videoId": "vid_16_9"}}
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent())
        val parsedBrowseVideo = requireNotNull(ItemParsers.parseBrowseItem(twoRowVideoWithNonMusicBrowse))
        assertEquals("video", parsedBrowseVideo.type)
        assertEquals("vid_16_9", parsedBrowseVideo.id)
    }

    @Test
    fun playlistTrackParserPreservesVideoAndPodcastEpisodeTypes() {
        fun row(id: String, musicVideoType: String) = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "playlistItemData": {"videoId": "$id"},
                "overlay": {
                  "musicItemThumbnailOverlayRenderer": {
                    "content": {
                      "musicPlayButtonRenderer": {
                        "playNavigationEndpoint": {
                          "watchEndpoint": {
                            "videoId": "$id",
                            "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "$musicVideoType"}}
                          }
                        }
                      }
                    }
                  }
                },
                "flexColumns": [
                  {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Row $id"}]}}},
                  {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Artist"}]}}}
                ]
              }
            }
        """.trimIndent())

        assertEquals("video", requireNotNull(ItemParsers.parseTrackItem(row("v_omv", "MUSIC_VIDEO_TYPE_OMV"))).trackType)
        assertEquals("podcast_episode", requireNotNull(ItemParsers.parseTrackItem(row("ep_1", "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"))).trackType)
        assertEquals("song", requireNotNull(ItemParsers.parseTrackItem(row("s_atv", "MUSIC_VIDEO_TYPE_ATV"))).trackType)
        assertNull(requireNotNull(ItemParsers.parseTrackItem(row("untyped", "MUSIC_VIDEO_TYPE_UNKNOWN"))).trackType)
    }

    @Test
    fun searchAndSpotlightUseOnlyTheTypeFromThePlayableWatchEndpoint() {
        val partial = watchEndpoint(null, "ATV")
        val video = watchEndpoint("video-id", "OMV")
        val search = JSONObject().put("musicResponsiveListItemRenderer", JSONObject()
            .put("flexColumns", trackColumns())
            .put("navigationEndpoint", JSONObject().put("watchEndpoint", partial))
            .put("overlay", overlay(video)))
        val searchItem = requireNotNull(ItemParsers.parseSearchItem(search))
        assertEquals("video-id", searchItem.id)
        assertEquals("video", searchItem.type)

        val spotlight = JSONObject()
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject()
                .put("text", "Spotlight")
                .put("navigationEndpoint", JSONObject().put("watchEndpoint", partial)))))
            .put("buttons", JSONArray()
                .put(JSONObject().put("buttonRenderer", JSONObject()
                    .put("command", JSONObject().put("watchEndpoint", video))))
                .put(JSONObject().put("buttonRenderer", JSONObject()
                    .put("command", JSONObject().put("watchPlaylistEndpoint",
                        JSONObject().put("playlistId", "RDEMmix"))))))
        val spotlightItem = requireNotNull(ItemParsers.parseMusicCardShelf(spotlight))
        assertEquals("video-id", spotlightItem.id)
        assertEquals("video", spotlightItem.type)
    }

    @Test
    fun playlistUsesTrackTypeOnlyFromAnEndpointForTheSameOccurrence() {
        val row = JSONObject()
            .put("flexColumns", trackColumns())
            .put("playlistItemData", JSONObject().put("videoId", "selected"))
            .put("overlay", overlay(watchEndpoint("different", "ATV")))
        val item = JSONObject().put("musicResponsiveListItemRenderer", row)
        val unclassified = requireNotNull(ItemParsers.parseTrackItem(item))
        assertEquals("selected", unclassified.id)
        assertNull(unclassified.trackType)

        row.put("navigationEndpoint", JSONObject().put("watchEndpoint", watchEndpoint("selected", "OMV")))
        assertEquals("video", ItemParsers.parseTrackItem(item)?.trackType)

        row.remove("playlistItemData")
        row.put("overlay", overlay(watchEndpoint(null, "ATV")))
        val fallback = requireNotNull(ItemParsers.parseTrackItem(item))
        assertEquals("selected", fallback.id)
        assertEquals("video", fallback.trackType)
    }

    @Test
    fun radioPanelPreservesKnownTypesAndLeavesMissingOrMismatchedTypesUnknown() {
        fun panel(videoId: String?, type: String, wrapped: Boolean = false): JSONObject {
            val track = JSONObject()
                .put("videoId", "radio-id")
                .put("navigationEndpoint", JSONObject().put("watchEndpoint", watchEndpoint(videoId, type)))
            val item = JSONObject().put("playlistPanelVideoRenderer", track)
            return if (wrapped) JSONObject().put("playlistPanelVideoWrapperRenderer",
                JSONObject().put("primaryRenderer", item)) else item
        }

        assertEquals("video", RadioQueueParser.parsePanelTrack(panel("radio-id", "UGC", wrapped = true))?.trackType)
        assertEquals("song", RadioQueueParser.parsePanelTrack(panel("radio-id", "ATV"))?.trackType)
        assertEquals("song", RadioQueueParser.parsePanelTrack(panel("radio-id", "PRIVATELY_OWNED_TRACK"))?.trackType)
        assertEquals("podcast_episode", RadioQueueParser.parsePanelTrack(panel("radio-id", "PODCAST_EPISODE"))?.trackType)
        assertNull(requireNotNull(RadioQueueParser.parsePanelTrack(panel("radio-id", "UNKNOWN"))).trackType)
        assertNull(requireNotNull(RadioQueueParser.parsePanelTrack(panel("different", "ATV"))).trackType)
        assertNull(requireNotNull(RadioQueueParser.parsePanelTrack(
            JSONObject().put("playlistPanelVideoRenderer", JSONObject().put("videoId", "radio-id"))
        )).trackType)
    }

    private fun trackColumns(): JSONArray = JSONArray("""[
        {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Track"}]}}},
        {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist"}]}}}
    ]""")

    private fun watchEndpoint(videoId: String?, type: String): JSONObject = JSONObject()
        .put("videoId", videoId)
        .put("watchEndpointMusicSupportedConfigs", JSONObject().put("watchEndpointMusicConfig",
            JSONObject().put("musicVideoType", "MUSIC_VIDEO_TYPE_" + type)))

    private fun overlay(endpoint: JSONObject): JSONObject = JSONObject().put(
        "musicItemThumbnailOverlayRenderer", JSONObject().put("content", JSONObject().put(
            "musicPlayButtonRenderer", JSONObject().put("playNavigationEndpoint",
                JSONObject().put("watchEndpoint", endpoint))
        ))
    )
}
