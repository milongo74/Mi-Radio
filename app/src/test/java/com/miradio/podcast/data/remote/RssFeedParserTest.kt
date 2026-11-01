package com.miradio.podcast.data.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class RssFeedParserTest {

    @Test
    fun `stripHtml decodes Spanish named and numeric HTML entities`() {
        val parser = RssFeedParser()
        val raw = "<p>Espa&ntilde;a: Tecnolog&iacute;a, comunicaci&oacute;n &#241; &#xE1; &iquest;Qu&eacute; pas&oacute;?</p>"
        assertEquals(
            "España: Tecnología, comunicación ñ á ¿Qué pasó?",
            parser.stripHtml(raw)
        )
    }
}
