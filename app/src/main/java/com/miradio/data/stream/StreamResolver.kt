package com.miradio.data.stream

import com.miradio.data.remote.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

object StreamResolver {

    private const val USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"

    suspend fun resolve(url: String): String = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return@withContext ""

        if (isPlaylist(trimmed)) {
            fetchAndParsePlaylist(trimmed)
        } else {
            trimmed
        }
    }

    internal fun isPlaylist(url: String): Boolean {
        val lower = url.lowercase().substringBefore('?')
        return lower.endsWith(".pls") ||
            lower.endsWith(".asx") ||
            (lower.endsWith(".m3u") && !lower.endsWith(".m3u8"))
    }

    private fun fetchAndParsePlaylist(url: String): String {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            ApiClient.sharedHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return ""
                val body = response.body?.string().orEmpty()
                val base = url.substringBeforeLast('/')
                extractStreamUrl(body, url, base)
            }
        } catch (_: Exception) {
            // Consistente con !response.isSuccessful: una URL .pls/.m3u/.asx sin resolver
            // no es reproducible directamente por ProgressiveMediaSource.
            ""
        }
    }

    internal fun extractStreamUrl(content: String, playlistUrl: String, base: String): String {
        val cleanPath = playlistUrl.lowercase().substringBefore('?')
        return when {
            cleanPath.endsWith(".pls") -> {
                Regex("""File\d+=(.+)""", RegexOption.IGNORE_CASE)
                    .find(content)
                    .let { match ->
                        match?.groupValues?.get(1)
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { resolveRelative(it, base) }
                            ?: ""
                    }
            }
            cleanPath.endsWith(".m3u") -> {
                content.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    ?.let { resolveRelative(it, base) }
                    ?: ""
            }
            cleanPath.endsWith(".asx") -> {
                Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(content)
                    ?.groupValues?.get(1)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { resolveRelative(it, base) }
                    ?: ""
            }
            else -> ""
        }
    }

    internal fun resolveRelative(url: String, base: String): String {
        if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
            return url
        }
        return "$base/${url.trimStart('/')}"
    }
}
