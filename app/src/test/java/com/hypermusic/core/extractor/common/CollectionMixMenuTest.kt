package com.hypermusic.core.extractor.common

import com.hypermusic.core.extractor.toUiTrack
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.feature.shared.state.ActionContext
import com.hypermusic.feature.shared.utils.MediaActionHandler
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionMixMenuTest {
    @Test
    fun browsePlaylistCardFindsRadioAfterItsOrdinaryPlayAction() {
        val item = JSONObject("""
            {
              "musicTwoRowItemRenderer": {
                "title":{"runs":[{"text":"Road mix"}]},
                "navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLroad"}},
                "menu":{"menuRenderer":{"items":[
                  {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"PLroad"}}}},
                  {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDAMPLPLroad","params":"tuning"}}}}
                ]}}
              }
            }
        """.trimIndent())

        val card = requireNotNull(ItemParsers.parseBrowseItem(item))
        val endpoint = RadioEndpoint(playlistId = "RDAMPLPLroad", params = "tuning")
        assertEquals(endpoint, card.radioEndpoint)
        val track = card.toUiTrack(explicitAllowed = true)
        val context = MediaActionHandler.resolveActionContext(track) as ActionContext.PlaylistContext
        assertEquals(endpoint, context.radioEndpoint)
    }

    @Test
    fun searchAlbumKeepsSeedAndParamsFromWatchEndpoint() {
        val item = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "navigationEndpoint":{"browseEndpoint":{"browseId":"MPREbAlbum"}},
                "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Album"}]}}}],
                "menu":{"menuRenderer":{"items":[
                  {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchEndpoint":{"videoId":"seed","playlistId":"RDEMexample","params":"mix","index":2,"playlistSetVideoId":"occurrence"}}}}
                ]}}
              }
            }
        """.trimIndent())

        val card = requireNotNull(ItemParsers.parseSearchItem(item))
        val endpoint = RadioEndpoint("seed", "RDEMexample", "mix", 2, "occurrence")
        assertEquals(endpoint, card.radioEndpoint)
        val track = card.toUiTrack(explicitAllowed = true)
        assertEquals(endpoint, (MediaActionHandler.resolveActionContext(track) as ActionContext.AlbumContext).radioEndpoint)
    }

    @Test
    fun podcastCardDoesNotExposeRadioEvenWithAMatchingMenu() {
        val item = JSONObject("""
            {
              "musicTwoRowItemRenderer": {
                "title":{"runs":[{"text":"Podcast"}]},
                "navigationEndpoint":{"browseEndpoint":{"browseId":"MPSPshow"}},
                "menu":{"menuRenderer":{"items":[
                  {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDAMPLsomething"}}}}
                ]}}
              }
            }
        """.trimIndent())

        val card = requireNotNull(ItemParsers.parseBrowseItem(item))
        assertEquals("podcast_show", card.type)
        assertNull(card.radioEndpoint)
    }

    @Test
    fun ordinaryPlayActionIsNotUsedAsMix() {
        val item = JSONObject("""
            {
              "musicTwoRowItemRenderer": {
                "title":{"runs":[{"text":"Playlist"}]},
                "navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLregular"}},
                "menu":{"menuRenderer":{"items":[
                  {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"PLregular"}}}}
                ]}}
              }
            }
        """.trimIndent())
        assertNull(requireNotNull(ItemParsers.parseBrowseItem(item)).radioEndpoint)
    }

    @Test
    fun artistMenuAndSpotlightButtonsExposeArtistMix() {
        val searchArtist = JSONObject("""
            {
              "musicResponsiveListItemRenderer": {
                "navigationEndpoint": {
                  "browseEndpoint": {
                    "browseId": "UCartist123",
                    "browseEndpointContextSupportedConfigs": {
                      "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                    }
                  }
                },
                "flexColumns": [
                  {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist Name"}]}}},
                  {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist"}]}}}
                ],
                "menu":{"menuRenderer":{"items":[
                  {"menuNavigationItemRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDEMartist123","params":"mix"}}}}
                ]}}
              }
            }
        """.trimIndent())

        val artistItem = requireNotNull(ItemParsers.parseSearchItem(searchArtist))
        val menuEndpoint = RadioEndpoint(playlistId = "RDEMartist123", params = "mix")
        assertEquals("artist", artistItem.type)
        assertEquals(menuEndpoint, artistItem.radioEndpoint)
        val artistCtx = MediaActionHandler.resolveActionContext(
            artistItem.toUiTrack(explicitAllowed = true)
        ) as ActionContext.ArtistContext
        assertEquals(menuEndpoint, artistCtx.radioEndpoint)
        assertFalse(artistCtx.isUserProfile)

        val spotlightArtist = JSONObject("""
            {
              "title": {
                "runs": [{
                  "text": "Spotlight Artist",
                  "navigationEndpoint": {
                    "browseEndpoint": {
                      "browseId": "UCspot123",
                      "browseEndpointContextSupportedConfigs": {
                        "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                      }
                    }
                  }
                }]
              },
              "subtitle": {"runs": [{"text": "Artist"}]},
              "buttons": [
                {"buttonRenderer":{"command":{"watchPlaylistEndpoint":{"playlistId":"RDEMspot123","params":"spot"}}}}
              ]
            }
        """.trimIndent())

        val spotlightItem = requireNotNull(ItemParsers.parseMusicCardShelf(spotlightArtist))
        assertEquals("artist", spotlightItem.type)
        assertEquals(RadioEndpoint(playlistId = "RDEMspot123", params = "spot"), spotlightItem.radioEndpoint)
    }

    @Test
    fun spotlightAlbumPreservesExplicitFlagAndMixEndpointAlongPlayablePreviews() {
        val albumSpotlight = JSONObject("""
            {
              "title": {
                "runs": [{
                  "text": "After Hours",
                  "navigationEndpoint": {"browseEndpoint": {"browseId": "MPREb_after"}}
                }]
              },
              "subtitle": {"runs": [{"text": "Album • The Weeknd"}]},
              "subtitleBadges": [{
                "musicInlineBadgeRenderer": {"icon": {"iconType": "MUSIC_EXPLICIT_BADGE"}}
              }],
              "menu": {
                "menuRenderer": {
                  "items": [{
                    "menuNavigationItemRenderer": {
                      "navigationEndpoint": {
                        "watchPlaylistEndpoint": {
                          "playlistId": "RDAMPL_after",
                          "params": "wAEB"
                        }
                      }
                    }
                  }]
                }
              },
              "contents": [{
                "musicResponsiveListItemRenderer": {
                  "overlay": {"musicItemThumbnailOverlayRenderer": {"content": {"musicPlayButtonRenderer": {"playNavigationEndpoint": {"watchEndpoint": {"videoId": "song_e1"}}}}}},
                  "badges": [{"musicInlineBadgeRenderer": {"icon": {"iconType": "MUSIC_EXPLICIT_BADGE"}}}],
                  "flexColumns": [
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Heartless"}]}}},
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Song • 3:18"}]}}}
                  ]
                }
              }]
            }
        """.trimIndent())

        val item = requireNotNull(ItemParsers.parseMusicCardShelf(albumSpotlight))
        assertEquals("album", item.type)
        assertTrue(item.isExplicit)
        assertEquals(RadioEndpoint(playlistId = "RDAMPL_after", params = "wAEB"), item.radioEndpoint)
        val previews = requireNotNull(item.previewTracks)
        assertEquals(1, previews.size)
        assertTrue(previews[0].isExplicit)
    }
}
