package com.nuvio.app.features.details

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetaTrailerParsingTest {

    @Test
    fun `trailer streams keep direct urls next to youtube ids`() {
        val trailers = parse(
            """
            {
              "trailers": [{ "source": "aaaaaaaaaaa", "type": "Trailer" }],
              "trailerStreams": [
                { "ytId": "aaaaaaaaaaa", "title": "Duplicate" },
                { "url": "https://cdn.example/trailer.mp4", "title": "Plex 1080p", "thumbnail": "https://cdn.example/thumb.jpg" },
                { "url": "https://cdn.example/trailer.mp4", "name": "Duplicate" },
                { "url": "magnet:?xt=urn:btih:abc" },
                { "ytId": "bbbbbbbbbbb", "name": "Teaser" }
              ]
            }
            """,
        )

        assertEquals(
            listOf("https://cdn.example/trailer.mp4", "aaaaaaaaaaa", "bbbbbbbbbbb"),
            trailers.map { it.key },
        )
        val direct = trailers[0]
        assertEquals("https://cdn.example/trailer.mp4", direct.directUrl)
        assertEquals(DIRECT_TRAILER_SITE, direct.site)
        assertEquals("Plex 1080p", direct.name)
        assertEquals("https://cdn.example/thumb.jpg", direct.thumbnail)
        // A trailer without a name takes the one its trailer stream gives.
        assertEquals("Duplicate", trailers[1].name)
        assertEquals("YouTube", trailers[1].site)
        assertNull(trailers[1].directUrl)
        assertEquals("Teaser", trailers[2].name)
    }

    @Test
    fun `stream objects with direct urls are read from trailers too`() {
        val trailers = parse(
            """
            {
              "trailers": [
                { "source": "aaaaaaaaaaa", "type": "Trailer" },
                { "ytId": "bbbbbbbbbbb", "name": "Teaser" },
                { "url": "https://cdn.example/trailer.mp4", "title": "Plex 1080p", "thumbnail": "https://cdn.example/thumb.jpg" }
              ],
              "trailerStreams": [
                { "url": "https://cdn.example/trailer.mp4", "title": "Duplicate" }
              ]
            }
            """,
        )

        assertEquals(
            listOf("https://cdn.example/trailer.mp4", "aaaaaaaaaaa", "bbbbbbbbbbb"),
            trailers.map { it.key },
        )
        assertEquals("Plex 1080p", trailers[0].name)
        assertEquals("https://cdn.example/thumb.jpg", trailers[0].thumbnail)
        assertTrue(trailers[0].isDirect)
    }

    @Test
    fun `a youtube page url is kept as a youtube trailer`() {
        val trailers = parse(
            """
            {
              "trailers": [
                { "url": "https://www.youtube.com/watch?v=ccccccccccc", "name": "Watch page", "type": "Trailer" },
                { "url": "https://youtu.be/ddddddddddd", "name": "Short link", "type": "Trailer" }
              ]
            }
            """,
        )

        assertEquals(2, trailers.size)
        trailers.forEach { trailer ->
            assertEquals("YouTube", trailer.site)
            assertNull(trailer.directUrl)
        }
        assertEquals("https://www.youtube.com/watch?v=ccccccccccc", trailers[0].youtubePlaybackUrl())
    }

    @Test
    fun `youtube trailers keep their fields and the generic label is used only when needed`() {
        var labelReads = 0
        val trailers = parse(
            """
            {
              "trailers": [
                { "key": "eeeeeeeeeee", "id": "tmdb-1", "site": "YouTube", "official": true, "published_at": "2026-01-01", "season_number": 2 },
                { "source": "fffffffffff", "name": "Named", "type": "Clip" }
              ]
            }
            """,
        ) {
            labelReads += 1
            "Trailer"
        }

        assertEquals(1, labelReads)
        assertEquals("tmdb-1", trailers[0].id)
        assertEquals("Trailer", trailers[0].name)
        assertEquals("Trailer", trailers[0].type)
        assertTrue(trailers[0].official)
        assertEquals("2026-01-01", trailers[0].publishedAt)
        assertEquals(2, trailers[0].seasonNumber)
        assertEquals("Named", trailers[1].name)
        assertEquals("Clip", trailers[1].type)
    }

    private fun parse(json: String, genericLabel: () -> String = { "Trailer" }): List<MetaTrailer> =
        MetaDetailsParser.parseTrailers(Json.parseToJsonElement(json.trimIndent()).jsonObject, genericLabel)
}
