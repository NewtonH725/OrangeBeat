package com.example.crossreel.desktop

import com.example.crossreel.GitHubLatestRelease
import com.example.crossreel.GitHubReleaseAsset
import com.example.crossreel.ReleaseUpdaterCore
import com.example.crossreel.TargetPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class DesktopUpdateInfo(
    val versionName: String,
    val installerFileName: String,
    val installerFile: File,
    val downloadUrl: String,
    val expectedBytes: Long,
    val releaseNotes: String,
    val platform: TargetPlatform,
    val isReady: Boolean = false,
    val expectedSha256: String
)

/**
 * Auto-Updater Desktop per Ubuntu (.deb / .AppImage) e Windows (.msi / .exe)
 * collegato a GitHub Releases (NewtonH725/OrangeBeat).
 */
object DesktopAppUpdater {

    private const val MIN_VALID_INSTALLER_BYTES = 5L * 1024L * 1024L // 5 MB

    private fun userAgentFor(platform: TargetPlatform): String =
        if (platform == TargetPlatform.WINDOWS) "OrangeBeat-Windows-Client" else "OrangeBeat-Ubuntu-Client"

    suspend fun checkForUpdate(): DesktopUpdateInfo? = withContext(Dispatchers.IO) {
        val platform = ReleaseUpdaterCore.detectDesktopPlatform()
        try {
            val resolved = ReleaseUpdaterCore.checkLatestReleaseForPlatform(
                platform = platform,
                currentVersion = DesktopBuildConfig.VERSION_NAME,
                updatesDir = DesktopPaths.getUpdatesDir(),
                minValidBytes = MIN_VALID_INSTALLER_BYTES,
                userAgent = userAgentFor(platform),
                requireChecksum = true,
                parseReleaseJson = ::parseReleaseJson
            ) ?: return@withContext null

            val expectedSha = resolved.expectedSha256 ?: return@withContext null

            DesktopUpdateInfo(
                versionName = resolved.versionName,
                installerFileName = resolved.localFileName,
                installerFile = resolved.targetFile,
                downloadUrl = resolved.downloadUrl,
                expectedBytes = resolved.expectedBytes,
                releaseNotes = resolved.releaseNotes,
                platform = platform,
                isReady = resolved.isReady,
                expectedSha256 = expectedSha
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseReleaseJson(rawJson: String): GitHubLatestRelease? {
        val releaseJson = JSONObject(rawJson)
        val tagName = releaseJson.optString("tag_name", "").trim()
        val notes = releaseJson.optString("body", "").trim()
        val assetsJson = releaseJson.optJSONArray("assets")
        val assets = if (assetsJson != null) {
            buildList {
                for (i in 0 until assetsJson.length()) {
                    val obj = assetsJson.optJSONObject(i) ?: continue
                    add(
                        GitHubReleaseAsset(
                            name = obj.optString("name", ""),
                            downloadUrl = obj.optString("browser_download_url", ""),
                            sizeBytes = obj.optLong("size", 0L)
                        )
                    )
                }
            }
        } else {
            emptyList()
        }
        return GitHubLatestRelease(
            tagName = tagName,
            normalizedVersion = ReleaseUpdaterCore.normalizeVersion(tagName),
            releaseNotes = notes,
            assets = assets
        )
    }

    suspend fun downloadUpdate(
        update: DesktopUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (update.installerFile.exists() &&
            update.installerFile.length() >= MIN_VALID_INSTALLER_BYTES &&
            ReleaseUpdaterCore.verifyFileSha256(update.installerFile, update.expectedSha256)
        ) {
            val len = update.installerFile.length()
            onProgress(len, len)
            return@withContext true
        }
        ReleaseUpdaterCore.downloadFileAtomically(
            downloadUrl = update.downloadUrl,
            targetFile = update.installerFile,
            minValidBytes = MIN_VALID_INSTALLER_BYTES,
            userAgent = userAgentFor(update.platform),
            expectedTotalBytes = update.expectedBytes,
            expectedSha256 = update.expectedSha256,
            requireChecksum = true,
            onProgress = onProgress
        )
    }

    fun launchInstaller(update: DesktopUpdateInfo): Boolean {
        return try {
            val file = update.installerFile
            val updatesDir = DesktopPaths.getUpdatesDir().canonicalFile.toPath()
            if (!file.exists() || !file.canonicalFile.toPath().startsWith(updatesDir)) {
                return false
            }
            if (!ReleaseUpdaterCore.verifyFileSha256(file, update.expectedSha256)) {
                file.delete()
                return false
            }

            when (update.platform) {
                TargetPlatform.WINDOWS -> {
                    if (file.name.endsWith(".msi", ignoreCase = true)) {
                        ProcessBuilder("msiexec", "/i", file.absolutePath).start()
                    } else {
                        ProcessBuilder(file.absolutePath).start()
                    }
                    true
                }
                TargetPlatform.UBUNTU -> {
                    if (file.name.endsWith(".deb", ignoreCase = true)) {
                        ProcessBuilder("pkexec", "dpkg", "-i", file.absolutePath).start()
                    } else {
                        file.setExecutable(true)
                        ProcessBuilder(file.absolutePath).start()
                    }
                    true
                }
                TargetPlatform.ANDROID -> false
            }
        } catch (_: Exception) {
            false
        }
    }
}
