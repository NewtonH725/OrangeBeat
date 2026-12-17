package com.example.crossreel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
