package com.miradio.data.stream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object StreamResolver {

    private const val USER_AGENT =
        "VLC/3.0.20 LibVLC/3.0.20"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun resolve(url: String): String = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return@withContext ""

        if (isPlaylist(trimmed)) {
            fetchAndParsePlaylist(trimmed)
        } else {
            trimmed
        }
    }

    private fun isPlaylist(url: String): Boolean {
        val lower = url.lowercase()
        return lower.endsWith(".pls") ||
            lower.endsWith(".asx") ||
            (lower.endsWith(".m3u") && !lower.endsWith(".m3u8"))
    }

    private suspend fun fetchAndParsePlaylist(url: String): String {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return ""
                val body = response.body?.string().orEmpty()
                val base = url.substringBeforeLast('/')
                extractStreamUrl(body, url, base)
            }
        } catch (e: Exception) {
            url
        }
    }

    private fun extractStreamUrl(content: String, playlistUrl: String, base: String): String {
        return when {
            playlistUrl.lowercase().endsWith(".pls") -> {
                Regex("""File\d+=(.+)""", RegexOption.IGNORE_CASE)
                    .find(content)
                    ?.groupValues?.get(1)
                    ?.trim()
                    ?.let { resolveRelative(it, base) }
                    ?: ""
            }
            playlistUrl.lowercase().endsWith(".m3u") -> {
                content.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    ?.let { resolveRelative(it, base) }
                    ?: ""
            }
            playlistUrl.lowercase().endsWith(".asx") -> {
                Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(content)
                    ?.groupValues?.get(1)
                    ?.trim()
                    ?.let { resolveRelative(it, base) }
                    ?: ""
            }
            else -> ""
        }
    }

    private fun resolveRelative(url: String, base: String): String {
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        return "$base/$url"
    }
}