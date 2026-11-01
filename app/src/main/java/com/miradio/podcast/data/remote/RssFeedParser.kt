package com.miradio.podcast.data.remote

import android.util.Xml
import com.miradio.podcast.data.local.EpisodeEntity
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

data class ParsedRssFeed(
    val channelTitle: String,
    val channelAuthor: String,
    val channelDescription: String,
    val channelImageUrl: String,
    val episodes: List<EpisodeEntity>
)

class RssFeedParser {

    private val dateFormats = listOf(
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US),
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm Z", Locale.US),
        SimpleDateFormat("dd MMM yyyy HH:mm:ss Z", Locale.US),
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    )

    fun parse(
        inputStream: InputStream,
        podcastId: Long,
        podcastTitle: String = "",
        podcastAuthor: String = "",
        defaultArtworkUrl: String = ""
    ): ParsedRssFeed {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var parsedChannelTitle = ""
        var parsedChannelAuthor = ""
        var channelDescription = ""
        var channelImageUrl = defaultArtworkUrl
        val episodes = mutableListOf<EpisodeEntity>()

        var insideItem = false
        var insideChannelImage = false

        var itemTitle = ""
        var itemDescription = ""
        var itemItunesSummary = ""
        var itemPubDate = ""
        var itemAudioUrl = ""
        var itemGuid = ""
        var itemDuration = ""
        var itemImageUrl = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tagName = parser.name?.lowercase(Locale.ROOT) ?: ""

            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when {
                        tagName == "item" -> {
                            insideItem = true
                            itemTitle = ""
                            itemDescription = ""
                            itemItunesSummary = ""
                            itemPubDate = ""
                            itemAudioUrl = ""
                            itemGuid = ""
                            itemDuration = ""
                            itemImageUrl = ""
                        }

                        !insideItem && tagName == "image" -> {
                            insideChannelImage = true
                        }

                        !insideItem && !insideChannelImage && tagName == "title" -> {
                            val titleText = safeNextText(parser).trim()
                            if (titleText.isNotBlank() && parsedChannelTitle.isBlank()) {
                                parsedChannelTitle = stripHtml(titleText)
                            }
                        }

                        !insideItem && !insideChannelImage && (
                            tagName == "itunes:author" ||
                                tagName == "author" ||
                                tagName == "dc:creator" ||
                                tagName == "managingeditor"
                            ) -> {
                            val authorText = safeNextText(parser).trim()
                            if (authorText.isNotBlank() && parsedChannelAuthor.isBlank()) {
                                parsedChannelAuthor = stripHtml(authorText)
                            }
                        }

                        !insideItem && tagName == "itunes:image" -> {
                            val href = parser.getAttributeValue(null, "href")
                            if (!href.isNullOrBlank()) {
                                channelImageUrl = href.trim()
                            }
                        }

                        !insideItem && insideChannelImage && tagName == "url" -> {
                            val urlText = safeNextText(parser).trim()
                            if (urlText.isNotBlank() && channelImageUrl.isBlank()) {
                                channelImageUrl = urlText
                            }
                        }

                        !insideItem && (tagName == "description" || tagName == "itunes:summary") -> {
                            val desc = safeNextText(parser).trim()
                            if (desc.isNotBlank() && channelDescription.isBlank()) {
                                channelDescription = stripHtml(desc)
                            }
                        }

                        insideItem -> {
                            when (tagName) {
                                "title" -> itemTitle = safeNextText(parser).trim()
                                "description", "content:encoded" -> {
                                    val text = safeNextText(parser).trim()
                                    if (text.isNotBlank() && itemDescription.isBlank()) {
                                        itemDescription = text
                                    }
                                }
                                "itunes:summary" -> {
                                    itemItunesSummary = safeNextText(parser).trim()
                                }
                                "pubdate", "dc:date" -> {
                                    itemPubDate = safeNextText(parser).trim()
                                }
                                "guid" -> {
                                    itemGuid = safeNextText(parser).trim()
                                }
                                "itunes:duration" -> {
                                    itemDuration = formatDuration(safeNextText(parser).trim())
                                }
                                "enclosure" -> {
                                    val url = parser.getAttributeValue(null, "url")
                                    if (!url.isNullOrBlank()) {
                                        itemAudioUrl = url.trim()
                                    }
                                }
                                "media:content" -> {
                                    if (itemAudioUrl.isBlank()) {
                                        val url = parser.getAttributeValue(null, "url")
                                        val medium = parser.getAttributeValue(null, "medium")
                                        val type = parser.getAttributeValue(null, "type")
                                        if (!url.isNullOrBlank() &&
                                            (medium == "audio" || type?.startsWith("audio") == true || url.endsWith(".mp3"))
                                        ) {
                                            itemAudioUrl = url.trim()
                                        }
                                    }
                                }
                                "itunes:image" -> {
                                    val href = parser.getAttributeValue(null, "href")
                                    if (!href.isNullOrBlank()) {
                                        itemImageUrl = href.trim()
                                    }
                                }
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (tagName) {
                        "image" -> insideChannelImage = false
                        "item" -> {
                            insideItem = false
                            if (itemAudioUrl.isNotBlank()) {
                                val resolvedGuid = itemGuid.ifBlank { "$podcastId-$itemAudioUrl" }
                                val cleanTitle = stripHtml(itemTitle).ifBlank { "Episodio sin título" }
                                val rawDescription = itemDescription.ifBlank { itemItunesSummary }
                                val cleanDesc = stripHtml(rawDescription)
                                val timestamp = parsePubDate(itemPubDate)

                                episodes.add(
                                    EpisodeEntity(
                                        guid = resolvedGuid,
                                        podcastId = podcastId,
                                        podcastTitle = podcastTitle,
                                        podcastAuthor = podcastAuthor,
                                        title = cleanTitle,
                                        description = cleanDesc,
                                        pubDate = formatReadableDate(timestamp, itemPubDate),
                                        publishedTimestamp = timestamp,
                                        audioUrl = itemAudioUrl,
                                        duration = itemDuration,
                                        imageUrl = itemImageUrl.ifBlank { channelImageUrl.ifBlank { defaultArtworkUrl } }
                                    )
                                )
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        val resolvedTitle = podcastTitle.ifBlank { parsedChannelTitle.ifBlank { "Podcast personalizado" } }
        val resolvedAuthor = podcastAuthor.ifBlank { parsedChannelAuthor.ifBlank { "Feed RSS" } }
        val resolvedImage = channelImageUrl.ifBlank { defaultArtworkUrl }

        val resolvedEpisodes = episodes.map { episode ->
            episode.copy(
                podcastTitle = episode.podcastTitle.ifBlank { resolvedTitle },
                podcastAuthor = episode.podcastAuthor.ifBlank { resolvedAuthor },
                imageUrl = episode.imageUrl.ifBlank { resolvedImage }
            )
        }

        return ParsedRssFeed(
            channelTitle = resolvedTitle,
            channelAuthor = resolvedAuthor,
            channelDescription = channelDescription,
            channelImageUrl = resolvedImage,
            episodes = resolvedEpisodes
        )
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText() ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    internal fun stripHtml(input: String): String {
        if (input.isBlank()) return ""
        val withoutTags = input
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n\n")
            .replace(Regex("<[^>]+>"), "")
        return decodeHtmlEntities(withoutTags)
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun decodeHtmlEntities(text: String): String {
        val namedReplaced = text
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&aacute;", "á")
            .replace("&eacute;", "é")
            .replace("&iacute;", "í")
            .replace("&oacute;", "ó")
            .replace("&uacute;", "ú")
            .replace("&ntilde;", "ñ")
            .replace("&uuml;", "ü")
            .replace("&Aacute;", "Á")
            .replace("&Eacute;", "É")
            .replace("&Iacute;", "Í")
            .replace("&Oacute;", "Ó")
            .replace("&Uacute;", "Ú")
            .replace("&Ntilde;", "Ñ")
            .replace("&Uuml;", "Ü")
            .replace("&iquest;", "¿")
            .replace("&iexcl;", "¡")
            .replace("&ndash;", "–")
            .replace("&mdash;", "—")
            .replace("&hellip;", "…")
            .replace("&laquo;", "«")
            .replace("&raquo;", "»")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")

        val decimalDecoded = Regex("&#(\\d+);").replace(namedReplaced) { match ->
            val codePoint = match.groupValues[1].toIntOrNull()
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }

        val hexDecoded = Regex("&#[xX]([0-9a-fA-F]+);").replace(decimalDecoded) { match ->
            val codePoint = match.groupValues[1].toIntOrNull(16)
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }

        return hexDecoded.replace("&amp;", "&")
    }

    private fun parsePubDate(pubDate: String): Long {
        if (pubDate.isBlank()) return 0L
        for (format in dateFormats) {
            try {
                val parsed = format.parse(pubDate)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // Intentar siguiente formato
            }
        }
        return 0L
    }

    private fun formatReadableDate(timestamp: Long, fallback: String): String {
        if (timestamp <= 0L) return fallback.take(16)
        return try {
            val outFormat = SimpleDateFormat("dd MMM yyyy", Locale("es", "ES"))
            outFormat.format(timestamp)
        } catch (_: Exception) {
            fallback.take(16)
        }
    }

    private fun formatDuration(raw: String): String {
        if (raw.isBlank()) return ""
        // Si viene en segundos puros (ej. "3645")
        val seconds = raw.toLongOrNull()
        if (seconds != null && seconds > 0) {
            val hrs = seconds / 3600
            val mins = (seconds % 3600) / 60
            val secs = seconds % 60
            return if (hrs > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
        }
        return raw
    }
}
