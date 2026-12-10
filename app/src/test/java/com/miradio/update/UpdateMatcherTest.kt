package com.miradio.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateMatcherTest {

    @Test
    fun isNewerVersion_handlesStandardAndCarVersionStrings() {
        assertTrue(UpdateMatcher.isNewerVersion("v1.1", "1.0"))
        assertTrue(UpdateMatcher.isNewerVersion("v1.1", "1.0-coche"))
        assertTrue(UpdateMatcher.isNewerVersion("1.0.1", "1.0"))
        assertTrue(UpdateMatcher.isNewerVersion("v1.10.0", "1.2.0"))
        assertTrue(UpdateMatcher.isNewerVersion("v2.0", "1.9.9-coche"))

        assertFalse(UpdateMatcher.isNewerVersion("v1.0", "1.0"))
        assertFalse(UpdateMatcher.isNewerVersion("v1.0", "1.0-coche"))
        assertFalse(UpdateMatcher.isNewerVersion("1.0.0", "1.0"))
        assertFalse(UpdateMatcher.isNewerVersion("v0.9", "1.0"))
        assertFalse(UpdateMatcher.isNewerVersion("invalid", "1.0"))
    }

    @Test
    fun selectBestApkAsset_normalBuild_prefersMatchingAbiAndExcludesCar() {
        val assets = listOf(
            asset("compat-min24target34-arm64-v8a.apk"),
            asset("compat-min24target34-universal.apk"),
            asset("app-arm64-v8a-release.apk"),
            asset("app-armeabi-v7a-release.apk"),
            asset("app-universal-release.apk"),
            asset("SHA256.txt")
        )

        val selectedArm64 = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = false,
            carTargetSdk = 0,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertEquals("app-arm64-v8a-release.apk", selectedArm64?.name)

        val selectedFallbackUniversal = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = false,
            carTargetSdk = 0,
            supportedAbis = listOf("x86_64")
        )
        assertEquals("app-universal-release.apk", selectedFallbackUniversal?.name)
    }

    @Test
    fun selectBestApkAsset_carBuild_prefersMatchingTargetSdkAndAbi() {
        val assets = listOf(
            asset("app-arm64-v8a-release.apk"),
            asset("app-universal-release.apk"),
            asset("compat-min24target30-arm64-v8a.apk"),
            asset("compat-min24target30-armeabi-v7a.apk"),
            asset("compat-min24target30-universal.apk"),
            asset("compat-min24target34-arm64-v8a.apk"),
            asset("compat-min24target34-universal.apk")
        )

        val selectedTarget30 = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = true,
            carTargetSdk = 30,
            supportedAbis = listOf("armeabi-v7a")
        )
        assertEquals("compat-min24target30-armeabi-v7a.apk", selectedTarget30?.name)

        val selectedTarget34 = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = true,
            carTargetSdk = 34,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertEquals("compat-min24target34-arm64-v8a.apk", selectedTarget34?.name)

        val selectedTarget34Universal = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = true,
            carTargetSdk = 34,
            supportedAbis = listOf("x86")
        )
        assertEquals("compat-min24target34-universal.apk", selectedTarget34Universal?.name)
    }

    @Test
    fun selectBestApkAsset_supportsSimpleCocheAndNormalNames() {
        val assets = listOf(
            asset("MiRadio-v1.1.apk"),
            asset("MiRadio-v1.1-coche.apk")
        )

        val normal = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = false,
            carTargetSdk = 0,
            supportedAbis = listOf("arm64-v8a")
        )
        assertEquals("MiRadio-v1.1.apk", normal?.name)

        val car = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = true,
            carTargetSdk = 34,
            supportedAbis = listOf("arm64-v8a")
        )
        assertEquals("MiRadio-v1.1-coche.apk", car?.name)
    }

    @Test
    fun selectBestApkAsset_doesNotConfuseX86WithX86_64() {
        val assets = listOf(
            asset("app-x86_64-release.apk"),
            asset("app-x86-release.apk")
        )

        val selected = UpdateMatcher.selectBestApkAsset(
            assets = assets,
            isCarBuild = false,
            carTargetSdk = 0,
            supportedAbis = listOf("x86")
        )
        assertEquals("app-x86-release.apk", selected?.name)
    }

    @Test
    fun selectBestApkAsset_returnsNullWhenVariantMissing() {
        val onlyNormal = listOf(asset("app-universal-release.apk"))
        assertNull(
            UpdateMatcher.selectBestApkAsset(
                assets = onlyNormal,
                isCarBuild = true,
                carTargetSdk = 34,
                supportedAbis = listOf("arm64-v8a")
            )
        )

        val onlyCar = listOf(asset("compat-min24target34-universal.apk"))
        assertNull(
            UpdateMatcher.selectBestApkAsset(
                assets = onlyCar,
                isCarBuild = false,
                carTargetSdk = 0,
                supportedAbis = listOf("arm64-v8a")
            )
        )
    }

    private fun asset(name: String): GitHubAsset = GitHubAsset(
        name = name,
        size = 20_000_000L,
        browserDownloadUrl = "https://github.com/milongo74/Mi-Radio/releases/download/v1.1/$name"
    )
}
