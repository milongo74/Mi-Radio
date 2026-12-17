package com.miradio.sync

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class GitHubGistClient(
    private val okHttpClient: OkHttpClient
) {
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private data class GistFileDto(
        @SerializedName("content") val content: String? = null,
        @SerializedName("truncated") val truncated: Boolean? = null,
        @SerializedName("raw_url") val rawUrl: String? = null
    )

    private data class GistDto(
        @SerializedName("id") val id: String? = null,
        @SerializedName("description") val description: String? = null,
        @SerializedName("files") val files: Map<String, GistFileDto>? = null
    )

    private data class CreateGistRequest(
        @SerializedName("description") val description: String,
        @SerializedName("public") val public: Boolean,
        @SerializedName("files") val files: Map<String, Map<String, String>>
    )

    private data class UpdateGistRequest(
        @SerializedName("description") val description: String,
        @SerializedName("files") val files: Map<String, Map<String, String>>
    )

    /**
     * Busca entre los Gists del usuario si ya existe uno creado por Mi Radio.
     */
    suspend fun findExistingSyncGist(token: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val request = baseRequestBuilder(token, "$API_BASE_URL/gists?per_page=100")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                checkHttpResponse(response.code, response.message)
                val body = response.body?.string().orEmpty()
                val type = object : TypeToken<List<GistDto>>() {}.type
                val gists: List<GistDto> = gson.fromJson(body, type) ?: emptyList()

                val match = gists.firstOrNull { gist ->
                    gist.files?.containsKey(SYNC_FILENAME) == true ||
                        gist.description == GIST_DESCRIPTION
                }
                match?.id
            }
        }
    }

    /**
     * Crea un nuevo Gist privado con el contenido inicial JSON y devuelve su ID.
     */
    suspend fun createSyncGist(token: String, contentJson: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = CreateGistRequest(
                description = GIST_DESCRIPTION,
                public = false,
                files = mapOf(SYNC_FILENAME to mapOf("content" to contentJson))
            )
            val body = gson.toJson(payload).toRequestBody(jsonMediaType)
            val request = baseRequestBuilder(token, "$API_BASE_URL/gists")
                .post(body)
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                checkHttpResponse(response.code, response.message)
                val responseBody = response.body?.string().orEmpty()
                val created = gson.fromJson(responseBody, GistDto::class.java)
                created?.id?.takeIf { it.isNotBlank() }
                    ?: throw IOException("GitHub no devolvió el ID del Gist creado")
            }
        }
    }

    /**
     * Descarga el contenido de miradio_sync.json desde un Gist existente.
     * Devuelve null si el archivo aún no existe dentro del Gist.
     */
    suspend fun fetchGistContent(token: String, gistId: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val request = baseRequestBuilder(token, "$API_BASE_URL/gists/${gistId.trim()}")
                .get()
                .build()

            val fileDto = okHttpClient.newCall(request).execute().use { response ->
                checkHttpResponse(response.code, response.message)
                val body = response.body?.string().orEmpty()
                val gist = gson.fromJson(body, GistDto::class.java)
                gist?.files?.get(SYNC_FILENAME)
            } ?: return@runCatching null

            if (fileDto.truncated == true && !fileDto.rawUrl.isNullOrBlank()) {
                val rawReq = Request.Builder()
                    .url(fileDto.rawUrl)
                    .header("Authorization", "Bearer ${token.trim()}")
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()
                okHttpClient.newCall(rawReq).execute().use { rawResp ->
                    checkHttpResponse(rawResp.code, rawResp.message)
                    rawResp.body?.string()
                }
            } else {
                fileDto.content
            }
        }
    }

    /**
     * Actualiza miradio_sync.json en el Gist indicado.
     */
    suspend fun updateGistContent(
        token: String,
        gistId: String,
        contentJson: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = UpdateGistRequest(
                description = GIST_DESCRIPTION,
                files = mapOf(SYNC_FILENAME to mapOf("content" to contentJson))
            )
            val body = gson.toJson(payload).toRequestBody(jsonMediaType)
            val request = baseRequestBuilder(token, "$API_BASE_URL/gists/${gistId.trim()}")
                .patch(body)
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                checkHttpResponse(response.code, response.message)
            }
        }
    }

    private fun baseRequestBuilder(token: String, url: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${token.trim()}")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", USER_AGENT)
    }

    private fun checkHttpResponse(code: Int, message: String) {
        if (code in 200..299) return
        val humanError = when (code) {
            401 -> "Token de GitHub inválido o caducado (HTTP 401)."
            403 -> "Sin permisos de Gist o límite de GitHub alcanzado (HTTP 403)."
            404 -> "No se encontró el Gist en GitHub (HTTP 404)."
            422 -> "Datos rechazados por GitHub Gist (HTTP 422)."
            else -> "Error de GitHub (HTTP $code: $message)."
        }
        throw IOException(humanError)
    }

    companion object {
        private const val API_BASE_URL = "https://api.github.com"
        private const val USER_AGENT = "MiRadio-Android/1.0"
        const val SYNC_FILENAME = "miradio_sync.json"
        const val GIST_DESCRIPTION = "MiRadio Sync Data"
    }
}
