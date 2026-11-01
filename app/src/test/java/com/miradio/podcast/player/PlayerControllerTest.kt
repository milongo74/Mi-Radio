package com.miradio.podcast.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerControllerTest {

    @Test
    fun `inferAudioMimeType resolves m4a aac ogg wav and defaults to audio mpeg`() {
        assertEquals("audio/mp4", PlayerController.inferAudioMimeType("https://cdn.example.com/ep1.m4a?token=abc"))
        assertEquals("audio/aac", PlayerController.inferAudioMimeType("https://cdn.example.com/ep2.AAC"))
        assertEquals("audio/ogg", PlayerController.inferAudioMimeType("https://cdn.example.com/ep3.ogg"))
        assertEquals("audio/wav", PlayerController.inferAudioMimeType("https://cdn.example.com/ep4.wav"))
        assertEquals("audio/mpeg", PlayerController.inferAudioMimeType("https://cdn.example.com/ep5.mp3"))
        assertEquals("audio/mpeg", PlayerController.inferAudioMimeType("https://cdn.example.com/stream"))
    }
}
