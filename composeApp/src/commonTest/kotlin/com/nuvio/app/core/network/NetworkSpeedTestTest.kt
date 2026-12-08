package com.nuvio.app.core.network

import com.nuvio.app.features.settings.formatOneDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetworkSpeedTestTest {

    @Test
    fun `remote http streams are kept and local proxies are not`() {
        assertTrue(isRemoteStreamUrl("https://comet.elfhosted.com/playback/abc"))
        assertTrue(isRemoteStreamUrl("http://192.168.1.20:8096/Videos/1/stream"))
        assertFalse(isRemoteStreamUrl("http://127.0.0.1:11470/abc/0"))
        assertFalse(isRemoteStreamUrl("http://localhost:8080/stream"))
        assertFalse(isRemoteStreamUrl("http://[::1]:8080/stream"))
        assertFalse(isRemoteStreamUrl("file:///storage/movie.mkv"))
        assertFalse(isRemoteStreamUrl("magnet:?xt=urn:btih:abc"))
        assertFalse(isRemoteStreamUrl("not a url"))
    }

    @Test
    fun `hls and dash playlists are not measured as files`() {
        assertTrue(isAdaptiveStream("https://cdn.example/live/index.m3u8?token=1", null))
        assertTrue(isAdaptiveStream("https://cdn.example/movie/manifest.mpd", null))
        assertTrue(isAdaptiveStream("https://cdn.example/play/abc", "hls"))
        assertFalse(isAdaptiveStream("https://cdn.example/movie.mkv", null))
        assertFalse(isAdaptiveStream("https://comet.elfhosted.com/playback/abc", "url"))
    }

    @Test
    fun `the host names the server`() {
        val stream = LastPlayedStream(url = "https://comet.elfhosted.com/playback/abc?x=1", durationMs = 1L)
        assertEquals("comet.elfhosted.com", stream.host)
    }

    @Test
    fun `content range gives the total size`() {
        assertEquals(12_345L, totalFromContentRange("bytes 0-0/12345"))
        assertNull(totalFromContentRange("bytes 0-0/*"))
        assertNull(totalFromContentRange("bytes 0-0"))
    }

    @Test
    fun `bytes over milliseconds give megabits per second`() {
        // 12.5 MB in one second is 100 Mbit/s.
        assertEquals(100.0, toMbps(12_500_000L, 1_000L), 1e-9)
    }

    @Test
    fun `speeds show one decimal place`() {
        assertEquals("110.9", formatOneDecimal(110.94))
        assertEquals("59.5", formatOneDecimal(59.46))
        assertEquals("0.0", formatOneDecimal(0.0))
        assertEquals("1.0", formatOneDecimal(0.96))
        assertEquals("0.0", formatOneDecimal(-3.0))
    }
}
