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
        try {
            val resolved = ReleaseUpdaterCore.checkLatestReleaseForPlatform(
                platform = TargetPlatform.ANDROID,
                currentVersion = BuildConfig.VERSION_NAME,
                updatesDir = File(context.cacheDir, "updates"),
                minValidBytes = MIN_VALID_APK_BYTES,
                userAgent = USER_AGENT,
                parseReleaseJson = ::parseReleaseJson
            ) ?: return@withContext null

            UpdateInfo(
                versionName = resolved.versionName,
                apkFileName = resolved.localFileName,
                apkFile = resolved.targetFile,
                downloadUrl = resolved.downloadUrl,
                expectedBytes = resolved.expectedBytes,
                releaseNotes = resolved.releaseNotes,
                isReady = resolved.isReady
            )
        } catch (e: Exception) {
            Log.w(TAG, "Controllo aggiornamenti non riuscito: ${e.message}")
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
