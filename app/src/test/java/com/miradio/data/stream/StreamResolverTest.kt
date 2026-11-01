package com.miradio.data.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamResolverTest {

    @Test
    fun `isPlaylist detects pls m3u and asx but excludes m3u8 HLS`() {
        assertTrue(StreamResolver.isPlaylist("https://example.com/listen.pls"))
        assertTrue(StreamResolver.isPlaylist("https://example.com/stream.m3u?token=1"))
        assertTrue(StreamResolver.isPlaylist("https://example.com/live.asx"))
        assertFalse(StreamResolver.isPlaylist("https://example.com/hls/index.m3u8"))
        assertFalse(StreamResolver.isPlaylist("https://example.com/direct.mp3"))
    }

    @Test
    fun `extractStreamUrl extracts File1 from pls playlist`() {
        val pls = """
            [playlist]
            NumberOfEntries=1
            File1=https://stream.example.com:8000/live.mp3
            Title1=Test Radio
        """.trimIndent()

        val extracted = StreamResolver.extractStreamUrl(
            content = pls,
            playlistUrl = "https://example.com/listen.pls",
            base = "https://example.com"
        )

        assertEquals("https://stream.example.com:8000/live.mp3", extracted)
    }

    @Test
    fun `extractStreamUrl skips comments and resolves relative url in m3u`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,Radio Stream
            streams/channel1.aac
        """.trimIndent()

        val extracted = StreamResolver.extractStreamUrl(
            content = m3u,
            playlistUrl = "https://example.com/radio/playlist.m3u",
            base = "https://example.com/radio"
        )

        assertEquals("https://example.com/radio/streams/channel1.aac", extracted)
    }

    @Test
    fun `extractStreamUrl parses href from asx`() {
        val asx = """
            <asx version="3.0">
              <entry>
                <ref href="https://live.example.com/stream" />
              </entry>
            </asx>
        """.trimIndent()

        val extracted = StreamResolver.extractStreamUrl(
            content = asx,
            playlistUrl = "https://example.com/live.asx",
            base = "https://example.com"
        )

        assertEquals("https://live.example.com/stream", extracted)
    }
}
