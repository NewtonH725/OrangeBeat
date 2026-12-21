package com.example.crossreel

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class TargetPlatform(
    val platformSuffix: String,
    val primaryExtensions: List<String>
) {
    ANDROID("android", listOf(".apk")),
    UBUNTU("ubuntu", listOf(".deb", ".appimage")),
    WINDOWS("windows", listOf(".exe", ".msi"))
}

data class GitHubReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class GitHubLatestRelease(
    val tagName: String,
    val normalizedVersion: String,
    val releaseNotes: String,
    val assets: List<GitHubReleaseAsset>
)

data class ResolvedUpdateCandidate(
    val versionName: String,
    val localFileName: String,
    val targetFile: File,
    val downloadUrl: String,
    val expectedBytes: Long,
    val releaseNotes: String,
    val isReady: Boolean
)

/**
 * Motore condiviso per controllo aggiornamenti OTA su GitHub Releases (NewtonH725/OrangeBeat)
 * per tutte e tre le piattaforme (Android, Ubuntu, Windows).
 * Garantisce che ogni file scaricato contenga sempre il numero di versione (es. OrangeBeat-v3.0.0-...).
 */
object ReleaseUpdaterCore {

    const val RELEASES_LATEST_URL = "https://api.github.com/repos/NewtonH725/OrangeBeat/releases/latest"
    const val RELEASES_WEB_LATEST_URL = "https://github.com/NewtonH725/OrangeBeat/releases/latest"
    const val RELEASES_DOWNLOAD_BASE_URL = "https://github.com/NewtonH725/OrangeBeat/releases/download"

    fun checkLatestReleaseForPlatform(
        platform: TargetPlatform,
        currentVersion: String,
        updatesDir: File,
        minValidBytes: Long,
        userAgent: String,
        parseReleaseJson: (String) -> GitHubLatestRelease?
    ): ResolvedUpdateCandidate? {
        cleanupOldUpdates(
            updatesDir = updatesDir,
            currentVersion = currentVersion,
            extensions = platform.primaryExtensions
        )

        val parsed = fetchLatestReleaseJsonText(userAgent)?.let(parseReleaseJson)
        val rawTag = parsed?.tagName?.trim().orEmpty().ifEmpty {
            fetchLatestTagViaWebRedirect(userAgent).orEmpty()
        }
        if (rawTag.isEmpty()) return null

        val normalizedLatest = normalizeVersion(rawTag)
        val normalizedCurrent = normalizeVersion(currentVersion)
        if (!isNewerVersion(normalizedLatest, normalizedCurrent)) return null

        val assets = parsed?.assets.orEmpty().ifEmpty { buildFallbackAssets(normalizedLatest) }
        val selectedAsset = selectAssetForPlatform(
            assets = assets,
            platform = platform,
            normalizedVersion = normalizedLatest
        ) ?: return null

        val finalFileName = buildVersionedLocalFileName(
            assetName = selectedAsset.name,
            normalizedVersion = normalizedLatest,
            platform = platform
        )

        updatesDir.mkdirs()
        val targetFile = File(updatesDir, finalFileName)
        val alreadyReady = targetFile.exists() && targetFile.length() >= minValidBytes

        return ResolvedUpdateCandidate(
            versionName = normalizedLatest,
            localFileName = finalFileName,
            targetFile = targetFile,
            downloadUrl = selectedAsset.downloadUrl,
            expectedBytes = selectedAsset.sizeBytes,
            releaseNotes = parsed?.releaseNotes.orEmpty(),
            isReady = alreadyReady
        )
    }

    fun detectDesktopPlatform(): TargetPlatform {
        val os = (System.getProperty("os.name") ?: "").lowercase(Locale.ROOT)
        return if (os.contains("win")) TargetPlatform.WINDOWS else TargetPlatform.UBUNTU
    }

    fun normalizeVersion(raw: String): String {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        return "v$cleaned"
    }

    fun parseVersionTuple(version: String): Triple<Int, Int, Int> {
        val parts = version.removePrefix("v").removePrefix("V").split(".")
        val major = parts.getOrNull(0)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        val minor = parts.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        val patch = parts.getOrNull(2)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        return Triple(major, minor, patch)
    }

    fun isNewerVersion(candidate: String, current: String): Boolean {
        val c = parseVersionTuple(candidate)
        val cur = parseVersionTuple(current)
        if (c.first != cur.first) return c.first > cur.first
        if (c.second != cur.second) return c.second > cur.second
        return c.third > cur.third
    }

    fun selectAssetForPlatform(
        assets: List<GitHubReleaseAsset>,
        platform: TargetPlatform,
        normalizedVersion: String
    ): GitHubReleaseAsset? {
        for (ext in platform.primaryExtensions) {
            val matching = assets.filter {
                it.name.endsWith(ext, ignoreCase = true) && it.downloadUrl.isNotEmpty()
            }
            if (matching.isEmpty()) continue

            val withVersionAndPlatform = matching.firstOrNull {
                it.name.contains(normalizedVersion, ignoreCase = true) &&
                    it.name.contains(platform.platformSuffix, ignoreCase = true)
            }
            if (withVersionAndPlatform != null) return withVersionAndPlatform

            val withVersion = matching.firstOrNull {
                it.name.contains(normalizedVersion, ignoreCase = true)
            }
            if (withVersion != null) return withVersion

            return matching.first()
        }
        return null
    }

    /**
     * Garantisce che il file salvato localmente includa sempre il numero di versione dell'app.
     */
    fun buildVersionedLocalFileName(
        assetName: String,
        normalizedVersion: String,
        platform: TargetPlatform
    ): String {
        if (assetName.contains(normalizedVersion, ignoreCase = true)) {
            return assetName
        }
        val dotIdx = assetName.lastIndexOf('.')
        val ext = if (dotIdx >= 0) assetName.substring(dotIdx) else platform.primaryExtensions.first()
        return "OrangeBeat-$normalizedVersion-${platform.platformSuffix}$ext"
    }

    fun extractTagFromLatestRedirectUrl(locationUrl: String?): String? {
        if (locationUrl.isNullOrBlank()) return null
        val marker = "/releases/tag/"
        val idx = locationUrl.indexOf(marker, ignoreCase = true)
        if (idx < 0) return null
        val rawTag = locationUrl
            .substring(idx + marker.length)
            .substringBefore('?')
            .substringBefore('#')
            .trim('/')
            .trim()
        return rawTag.takeIf { it.isNotEmpty() }
    }

    fun buildFallbackAssets(normalizedVersion: String): List<GitHubReleaseAsset> {
        val ver = normalizeVersion(normalizedVersion)
        return listOf(
            GitHubReleaseAsset(
                name = "OrangeBeat-$ver-android.apk",
                downloadUrl = "$RELEASES_DOWNLOAD_BASE_URL/$ver/OrangeBeat-$ver-android.apk",
                sizeBytes = 0L
            ),
            GitHubReleaseAsset(
                name = "OrangeBeat-$ver-ubuntu-amd64.deb",
                downloadUrl = "$RELEASES_DOWNLOAD_BASE_URL/$ver/OrangeBeat-$ver-ubuntu-amd64.deb",
                sizeBytes = 0L
            ),
            GitHubReleaseAsset(
                name = "OrangeBeat-$ver-windows-x64.exe",
                downloadUrl = "$RELEASES_DOWNLOAD_BASE_URL/$ver/OrangeBeat-$ver-windows-x64.exe",
                sizeBytes = 0L
            )
        )
    }

    fun fetchLatestTagViaWebRedirect(userAgent: String): String? {
        for (method in listOf("HEAD", "GET")) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(RELEASES_WEB_LATEST_URL).openConnection() as HttpURLConnection).apply {
                    useCaches = false
                    connectTimeout = 5000
                    readTimeout = 8000
                    requestMethod = method
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", userAgent)
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    val tag = extractTagFromLatestRedirectUrl(connection.getHeaderField("Location"))
                    if (tag != null) return tag
                } else if (code == HttpURLConnection.HTTP_OK) {
                    val tag = extractTagFromLatestRedirectUrl(connection.url?.toString())
                    if (tag != null) return tag
                }
            } catch (_: Exception) {
                // Prova metodo successivo o fallback
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    fun fetchLatestReleaseJsonText(userAgent: String): String? {
        val url = URL(RELEASES_LATEST_URL)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            useCaches = false
            connectTimeout = 5000
            readTimeout = 8000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", userAgent)
        }
        return try {
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            connection.disconnect()
        }
    }

    fun downloadFileAtomically(
        downloadUrl: String,
        targetFile: File,
        minValidBytes: Long,
        userAgent: String,
        expectedTotalBytes: Long = -1L,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): Boolean {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        var connection: HttpURLConnection? = null
        try {
            var currentUrl = downloadUrl
            var redirectCount = 0
            while (true) {
                connection?.disconnect()
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    useCaches = false
                    connectTimeout = 8000
                    readTimeout = 90000
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", userAgent)
                }
                connection = conn
                val code = conn.responseCode
                if (code in 300..399 && redirectCount < 6) {
                    val nextLocation = conn.getHeaderField("Location")
                    if (!nextLocation.isNullOrBlank()) {
                        currentUrl = URL(URL(currentUrl), nextLocation).toString()
                        redirectCount++
                        continue
                    }
                }
                break
            }

            val activeConnection = connection ?: return false
            if (activeConnection.responseCode == HttpURLConnection.HTTP_OK) {
                val totalBytes = activeConnection.contentLengthLong.takeIf { it > 0L } ?: expectedTotalBytes
                val buffer = ByteArray(32 * 1024)
                var downloaded = 0L
                var lastEmitMs = 0L
                onProgress?.invoke(0L, totalBytes)

                activeConnection.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (onProgress != null) {
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 150L) {
                                    lastEmitMs = now
                                    onProgress.invoke(downloaded, totalBytes)
                                }
                            }
                        }
                    }
                }
                onProgress?.invoke(downloaded, totalBytes.takeIf { it > 0L } ?: downloaded)

                if (tempFile.length() >= minValidBytes) {
                    if (targetFile.exists()) targetFile.delete()
                    return tempFile.renameTo(targetFile)
                }
            }
            return false
        } catch (_: Exception) {
            return false
        } finally {
            connection?.disconnect()
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun cleanupOldUpdates(
        updatesDir: File,
        currentVersion: String,
        extensions: List<String>
    ) {
        if (!updatesDir.exists()) return
        val currentVer = normalizeVersion(currentVersion)
        val verRegex = Regex("""v?\d+\.\d+\.\d+""")
        updatesDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp")) {
                file.delete()
            } else if (extensions.any { file.name.endsWith(it, ignoreCase = true) } && !file.name.contains(currentVer)) {
                val match = verRegex.find(file.name)?.value
                if (match == null || !isNewerVersion(normalizeVersion(match), currentVer)) {
                    file.delete()
                }
            }
        }
    }
}
