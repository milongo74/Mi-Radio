package com.miradio.update

import java.util.Locale

object UpdateMatcher {

    private val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86", "armeabi")

    /**
     * Extrae los componentes numéricos de una etiqueta de versión.
     * Ejemplos: "v1.2.3" -> [1, 2, 3], "1.0-coche" -> [1, 0], "release-2.10" -> [2, 10].
     */
    fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()

        val match = Regex("\\d+(?:\\.\\d+)*").find(cleaned) ?: return emptyList()
        return match.value.split('.').mapNotNull { it.toIntOrNull() }
    }

    /**
     * Devuelve true si [remoteTag] representa una versión estrictamente superior a [currentVersionName].
     */
    fun isNewerVersion(remoteTag: String, currentVersionName: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val currentParts = parseVersionParts(currentVersionName)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    /**
     * Selecciona el APK más adecuado de una release de GitHub según:
     * 1) Variante instalada: versión coche ([isCarBuild] == true) vs versión normal ([isCarBuild] == false).
     * 2) Para versión coche, preferencia por el mismo targetSdk (p.ej. target30 / target34) si hay varios.
     * 3) Arquitectura del dispositivo ([supportedAbis]) -> universal -> genérico sin etiqueta de ABI.
     */
    fun selectBestApkAsset(
        assets: List<GitHubAsset>,
        isCarBuild: Boolean,
        carTargetSdk: Int,
        supportedAbis: List<String>
    ): GitHubAsset? {
        val apkAssets = assets.filter { asset ->
            asset.name.lowercase(Locale.ROOT).endsWith(".apk") &&
                asset.browserDownloadUrl.isNotBlank()
        }
        if (apkAssets.isEmpty()) return null

        val variantCandidates = if (isCarBuild) {
            val carAssets = apkAssets.filter { isCarAssetName(it.name) }
            if (carAssets.isEmpty()) return null

            if (carTargetSdk > 0) {
                val targetToken = "target$carTargetSdk"
                val targetMatched = carAssets.filter {
                    it.name.lowercase(Locale.ROOT).contains(targetToken)
                }
                if (targetMatched.isNotEmpty()) targetMatched else carAssets
            } else {
                carAssets
            }
        } else {
            val normalAssets = apkAssets.filterNot { isCarAssetName(it.name) }
            if (normalAssets.isEmpty()) return null
            normalAssets
        }

        // 1. Buscar coincidencia exacta con los ABIs soportados por el dispositivo en orden de preferencia
        for (abi in supportedAbis) {
            val abiLower = abi.lowercase(Locale.ROOT)
            val matched = variantCandidates.firstOrNull { containsAbi(it.name, abiLower) }
            if (matched != null) return matched
        }

        // 2. Fallback a APK universal
        variantCandidates.firstOrNull {
            it.name.lowercase(Locale.ROOT).contains("universal")
        }?.let { return it }

        // 3. Fallback a un APK sin indicador explícito de ABI (ej. MiRadio-1.1.apk o MiRadio-coche-1.1.apk)
        return variantCandidates.firstOrNull { candidate ->
            KNOWN_ABIS.none { abi -> containsAbi(candidate.name, abi) }
        }
    }

    internal fun isCarAssetName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return containsToken(lower, "coche") ||
            containsToken(lower, "car") ||
            containsToken(lower, "compat")
    }

    private fun containsAbi(fileName: String, abi: String): Boolean {
        val lower = fileName.lowercase(Locale.ROOT)
        val suffixGuard = if (abi == "x86") "(?!_64)" else ""
        val regex = Regex("(^|[^a-z0-9])${Regex.escape(abi)}$suffixGuard([^a-z0-9]|$)")
        return regex.containsMatchIn(lower)
    }

    private fun containsToken(fileName: String, token: String): Boolean {
        val lower = fileName.lowercase(Locale.ROOT)
        val regex = Regex("(^|[^a-z0-9])${Regex.escape(token)}([^a-z0-9]|$)")
        return regex.containsMatchIn(lower)
    }
}
