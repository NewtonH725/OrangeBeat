package com.example.crossreel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class ReleaseUpdaterCoreTest {

    @Test
    fun extractTagFromLatestRedirectUrl_parsesTagCleanly() {
        assertEquals(
            "v3.4.2",
            ReleaseUpdaterCore.extractTagFromLatestRedirectUrl(
                "https://github.com/NewtonH725/OrangeBeat/releases/tag/v3.4.2"
            )
        )
        assertEquals(
            "v3.4.1",
            ReleaseUpdaterCore.extractTagFromLatestRedirectUrl(
                "https://github.com/NewtonH725/OrangeBeat/releases/tag/v3.4.1/?source=ota#top"
            )
        )
        assertNull(ReleaseUpdaterCore.extractTagFromLatestRedirectUrl("https://github.com/NewtonH725/OrangeBeat/releases"))
        assertNull(ReleaseUpdaterCore.extractTagFromLatestRedirectUrl(null))
    }

    @Test
    fun buildFallbackAssets_resolvesAllThreePlatforms() {
        val assets = ReleaseUpdaterCore.buildFallbackAssets("3.4.2")
        val android = ReleaseUpdaterCore.selectAssetForPlatform(assets, TargetPlatform.ANDROID, "v3.4.2")
        val ubuntu = ReleaseUpdaterCore.selectAssetForPlatform(assets, TargetPlatform.UBUNTU, "v3.4.2")
        val windows = ReleaseUpdaterCore.selectAssetForPlatform(assets, TargetPlatform.WINDOWS, "v3.4.2")

        assertNotNull(android)
        assertEquals("OrangeBeat-v3.4.2-android.apk", android?.name)
        assertNotNull(ubuntu)
        assertEquals("OrangeBeat-v3.4.2-ubuntu-amd64.deb", ubuntu?.name)
        assertNotNull(windows)
        assertEquals("OrangeBeat-v3.4.2-windows-x64.exe", windows?.name)
    }

    @Test
    fun isNewerVersion_handlesPatchMinorMajor() {
        assertTrue(ReleaseUpdaterCore.isNewerVersion("v3.4.2", "v3.4.1"))
        assertTrue(ReleaseUpdaterCore.isNewerVersion("v3.5.0", "v3.4.9"))
        assertTrue(ReleaseUpdaterCore.isNewerVersion("v4.0.0", "v3.9.9"))
        assertFalse(ReleaseUpdaterCore.isNewerVersion("v3.4.1", "v3.4.1"))
        assertFalse(ReleaseUpdaterCore.isNewerVersion("v3.4.0", "v3.4.1"))
    }

    @Test
    fun isTrustedHttpsUrl_enforcesHttpsAndGitHubHosts() {
        assertTrue(ReleaseUpdaterCore.isTrustedHttpsUrl("https://github.com/NewtonH725/OrangeBeat/releases/latest"))
        assertTrue(ReleaseUpdaterCore.isTrustedHttpsUrl("https://api.github.com/repos/NewtonH725/OrangeBeat/releases/latest"))
        assertTrue(ReleaseUpdaterCore.isTrustedHttpsUrl("https://objects.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(ReleaseUpdaterCore.isTrustedHttpsUrl("http://github.com/NewtonH725/OrangeBeat/releases/latest"))
        assertFalse(ReleaseUpdaterCore.isTrustedHttpsUrl("https://evil.example.com/OrangeBeat.apk"))
        assertFalse(ReleaseUpdaterCore.isTrustedHttpsUrl("https://user:pass@github.com/NewtonH725/OrangeBeat"))
    }

    @Test
    fun buildVersionedLocalFileName_sanitizesPathTraversal() {
        val sanitized = ReleaseUpdaterCore.buildVersionedLocalFileName(
            assetName = "../../evil-v5.0.0.apk",
            normalizedVersion = "v5.0.0",
            platform = TargetPlatform.ANDROID
        )
        assertFalse(sanitized.contains("/"))
        assertFalse(sanitized.contains("\\"))
        assertFalse(sanitized.contains(".."))
        assertEquals("evil-v5.0.0.apk", sanitized)
    }

    @Test
    fun extractTagFromLatestRedirectUrl_rejectsNonSemverTags() {
        assertNull(
            ReleaseUpdaterCore.extractTagFromLatestRedirectUrl(
                "https://github.com/NewtonH725/OrangeBeat/releases/tag/v4.5.0-evil/../../x"
            )
        )
        assertNull(
            ReleaseUpdaterCore.extractTagFromLatestRedirectUrl(
                "https://github.com/NewtonH725/OrangeBeat/releases/tag/nightly"
            )
        )
    }

    @Test
    fun parseSha256AndVerifyFile_matchesAndRejectsMismatch() {
        val tmp = File.createTempFile("orangebeat_test", ".bin")
        try {
            val payload = "orange-beat-security-test".toByteArray()
            tmp.writeBytes(payload)
            val expected = MessageDigest.getInstance("SHA-256")
                .digest(payload)
                .joinToString("") { "%02x".format(it) }

            val manifest = """
                $expected  OrangeBeat-v4.5.0-android.apk
                0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef  OrangeBeat-v4.5.0-ubuntu-amd64.deb
            """.trimIndent()

            val parsed = ReleaseUpdaterCore.parseSha256ForAsset(manifest, "OrangeBeat-v4.5.0-android.apk")
            assertEquals(expected, parsed)
            assertTrue(ReleaseUpdaterCore.verifyFileSha256(tmp, expected))
            assertFalse(ReleaseUpdaterCore.verifyFileSha256(tmp, "0".repeat(64)))
        } finally {
            tmp.delete()
        }
    }
}
