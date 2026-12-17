package com.example.crossreel.desktop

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
    val isReady: Boolean = false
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
        val userAgent = userAgentFor(platform)

        val updatesDir = DesktopPaths.getUpdatesDir()
        ReleaseUpdaterCore.cleanupOldUpdates(
            updatesDir = updatesDir,
            currentVersion = DesktopBuildConfig.VERSION_NAME,
            extensions = platform.primaryExtensions
        )

        try {
            var tagName = ""
            var notes = ""
            var assets = emptyList<GitHubReleaseAsset>()

            val rawJson = ReleaseUpdaterCore.fetchLatestReleaseJsonText(userAgent)
            if (rawJson != null) {
                val releaseJson = JSONObject(rawJson)
                tagName = releaseJson.optString("tag_name", "").trim()
                notes = releaseJson.optString("body", "").trim()
                val assetsJson = releaseJson.optJSONArray("assets")
                if (assetsJson != null) {
                    assets = buildList {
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
                }
            }

            if (tagName.isEmpty()) {
                tagName = ReleaseUpdaterCore.fetchLatestTagViaWebRedirect(userAgent) ?: return@withContext null
            }

            val normalizedLatest = ReleaseUpdaterCore.normalizeVersion(tagName)
            val normalizedCurrent = ReleaseUpdaterCore.normalizeVersion(DesktopBuildConfig.VERSION_NAME)

            if (!ReleaseUpdaterCore.isNewerVersion(normalizedLatest, normalizedCurrent)) {
                return@withContext null
            }

            if (assets.isEmpty()) {
                assets = ReleaseUpdaterCore.buildFallbackAssets(normalizedLatest)
            }

            val selectedAsset = ReleaseUpdaterCore.selectAssetForPlatform(
                assets = assets,
                platform = platform,
                normalizedVersion = normalizedLatest
            ) ?: return@withContext null

            val finalFileName = ReleaseUpdaterCore.buildVersionedLocalFileName(
                assetName = selectedAsset.name,
                normalizedVersion = normalizedLatest,
                platform = platform
            )

            updatesDir.mkdirs()
            val targetInstaller = File(updatesDir, finalFileName)
            val alreadyReady = targetInstaller.exists() && targetInstaller.length() >= MIN_VALID_INSTALLER_BYTES

            return@withContext DesktopUpdateInfo(
                versionName = normalizedLatest,
                installerFileName = finalFileName,
                installerFile = targetInstaller,
                downloadUrl = selectedAsset.downloadUrl,
                expectedBytes = selectedAsset.sizeBytes,
                releaseNotes = notes,
                platform = platform,
                isReady = alreadyReady
            )
        } catch (_: Exception) {
            return@withContext null
        }
    }

    suspend fun downloadUpdate(
        update: DesktopUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (update.installerFile.exists() && update.installerFile.length() >= MIN_VALID_INSTALLER_BYTES) {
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
            onProgress = onProgress
        )
    }

    suspend fun checkAndDownloadUpdate(): DesktopUpdateInfo? {
        val candidate = checkForUpdate() ?: return null
        if (candidate.isReady) return candidate
        val ok = downloadUpdate(candidate) { _, _ -> }
        return if (ok) candidate.copy(isReady = true) else null
    }

    fun launchInstaller(update: DesktopUpdateInfo): Boolean {
        return try {
            val file = update.installerFile
            if (!file.exists()) return false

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
