package com.example.crossreel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Gestore aggiornamenti OTA Android tramite GitHub Releases (NewtonH725/OrangeBeat):
 * - Controlla automaticamente all'avvio se esiste una release più recente di BuildConfig.VERSION_NAME.
 * - Scarica automaticamente in background l'APK versionato (es. OrangeBeat-v3.0.0-android.apk).
 * - Espone i metadati per il popup di conferma e lancia l'installazione tramite FileProvider.
 */
object AppUpdater {

    private const val TAG = "AppUpdater"
    private const val USER_AGENT = "OrangeBeat-Android-Client"
    private const val MIN_VALID_APK_BYTES = 5L * 1024L * 1024L // 5 MB

    data class UpdateInfo(
        val versionName: String,
        val apkFileName: String,
        val apkFile: File,
        val downloadUrl: String,
        val expectedBytes: Long,
        val releaseNotes: String,
        val isReady: Boolean = false
    )

    suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates")
        ReleaseUpdaterCore.cleanupOldUpdates(
            updatesDir = updatesDir,
            currentVersion = BuildConfig.VERSION_NAME,
            extensions = TargetPlatform.ANDROID.primaryExtensions
        )

        try {
            var tagName = ""
            var notes = ""
            var assets = emptyList<GitHubReleaseAsset>()

            val rawJson = ReleaseUpdaterCore.fetchLatestReleaseJsonText(USER_AGENT)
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
                tagName = ReleaseUpdaterCore.fetchLatestTagViaWebRedirect(USER_AGENT) ?: return@withContext null
            }

            val normalizedLatest = ReleaseUpdaterCore.normalizeVersion(tagName)
            val normalizedCurrent = ReleaseUpdaterCore.normalizeVersion(BuildConfig.VERSION_NAME)

            if (!ReleaseUpdaterCore.isNewerVersion(normalizedLatest, normalizedCurrent)) {
                Log.i(TAG, "App già aggiornata ($normalizedCurrent >= $normalizedLatest)")
                return@withContext null
            }

            if (assets.isEmpty()) {
                assets = ReleaseUpdaterCore.buildFallbackAssets(normalizedLatest)
            }

            val selectedAsset = ReleaseUpdaterCore.selectAssetForPlatform(
                assets = assets,
                platform = TargetPlatform.ANDROID,
                normalizedVersion = normalizedLatest
            ) ?: run {
                Log.w(TAG, "Nessun asset APK trovato nella release $normalizedLatest")
                return@withContext null
            }

            val finalFileName = ReleaseUpdaterCore.buildVersionedLocalFileName(
                assetName = selectedAsset.name,
                normalizedVersion = normalizedLatest,
                platform = TargetPlatform.ANDROID
            )

            updatesDir.mkdirs()
            val targetApk = File(updatesDir, finalFileName)
            val alreadyReady = targetApk.exists() && targetApk.length() >= MIN_VALID_APK_BYTES

            return@withContext UpdateInfo(
                versionName = normalizedLatest,
                apkFileName = finalFileName,
                apkFile = targetApk,
                downloadUrl = selectedAsset.downloadUrl,
                expectedBytes = selectedAsset.sizeBytes,
                releaseNotes = notes,
                isReady = alreadyReady
            )
        } catch (e: Exception) {
            Log.w(TAG, "Controllo aggiornamenti non riuscito: ${e.message}")
            return@withContext null
        }
    }

    suspend fun downloadUpdate(
        update: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (update.apkFile.exists() && update.apkFile.length() >= MIN_VALID_APK_BYTES) {
            val len = update.apkFile.length()
            onProgress(len, len)
            return@withContext true
        }
        Log.i(TAG, "Download aggiornamento ${update.apkFileName} da ${update.downloadUrl}...")
        ReleaseUpdaterCore.downloadFileAtomically(
            downloadUrl = update.downloadUrl,
            targetFile = update.apkFile,
            minValidBytes = MIN_VALID_APK_BYTES,
            userAgent = USER_AGENT,
            expectedTotalBytes = update.expectedBytes,
            onProgress = onProgress
        )
    }

    suspend fun checkAndDownloadUpdate(context: Context): UpdateInfo? {
        val candidate = checkForUpdate(context) ?: return null
        if (candidate.isReady) return candidate
        val ok = downloadUpdate(candidate) { _, _ -> }
        return if (ok) candidate.copy(isReady = true) else null
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            return false
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}
