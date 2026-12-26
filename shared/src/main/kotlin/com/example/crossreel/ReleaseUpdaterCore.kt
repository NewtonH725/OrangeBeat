package com.example.crossreel

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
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
    val isReady: Boolean,
    val expectedSha256: String? = null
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
    const val CHECKSUMS_ASSET_NAME = "SHA256SUMS.txt"

    private val VALID_SEMVER_TAG_REGEX = Regex("""^v\d+\.\d+\.\d+$""")
    private val SHA256_LINE_REGEX = Regex("""^([a-fA-F0-9]{64})\s+[* ]?(.+)$""")
    private val SAFE_FILENAME_CHARS_REGEX = Regex("""[^A-Za-z0-9._-]""")
    private const val MAX_JSON_BYTES = 1 * 1024 * 1024 // 1 MB
    private const val MAX_CHECKSUM_BYTES = 256 * 1024 // 256 KB
    private const val MAX_INSTALLER_BYTES = 350L * 1024L * 1024L // 350 MB

    fun isTrustedHttpsUrl(rawUrl: String): Boolean {
        return try {
            val url = URL(rawUrl)
            if (!url.protocol.equals("https", ignoreCase = true)) return false
            if (!url.userInfo.isNullOrEmpty()) return false
            val host = url.host?.lowercase(Locale.ROOT).orEmpty()
            host == "github.com" ||
                host == "api.github.com" ||
                (host.endsWith(".githubusercontent.com") && host.length > ".githubusercontent.com".length)
        } catch (_: Exception) {
            false
        }
    }

    fun isValidSemverTag(tag: String): Boolean {
        return VALID_SEMVER_TAG_REGEX.matches(normalizeVersion(tag))
    }

    fun checkLatestReleaseForPlatform(
        platform: TargetPlatform,
        currentVersion: String,
        updatesDir: File,
        minValidBytes: Long,
        userAgent: String,
        requireChecksum: Boolean = false,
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
        if (rawTag.isEmpty() || !isValidSemverTag(rawTag)) return null

        val normalizedLatest = normalizeVersion(rawTag)
        val normalizedCurrent = normalizeVersion(currentVersion)
        if (!isNewerVersion(normalizedLatest, normalizedCurrent)) return null

        val assets = parsed?.assets.orEmpty().ifEmpty { buildFallbackAssets(normalizedLatest) }
        val selectedAsset = selectAssetForPlatform(
            assets = assets,
            platform = platform,
            normalizedVersion = normalizedLatest
        ) ?: return null
        if (!isTrustedHttpsUrl(selectedAsset.downloadUrl)) return null

        val checksumsAsset = assets.firstOrNull {
            it.name.equals(CHECKSUMS_ASSET_NAME, ignoreCase = true) && isTrustedHttpsUrl(it.downloadUrl)
        }
        val checksumsUrl = checksumsAsset?.downloadUrl
            ?: "$RELEASES_DOWNLOAD_BASE_URL/$normalizedLatest/$CHECKSUMS_ASSET_NAME"
        val checksumsText = fetchChecksumsText(checksumsUrl, userAgent)
        val expectedSha256 = checksumsText?.let { parseSha256ForAsset(it, selectedAsset.name) }
        if (requireChecksum && expectedSha256 == null) return null

        val finalFileName = buildVersionedLocalFileName(
            assetName = selectedAsset.name,
            normalizedVersion = normalizedLatest,
            platform = platform
        )

        updatesDir.mkdirs()
        val canonicalUpdatesPath = updatesDir.canonicalFile.toPath()
        val targetFile = File(updatesDir, finalFileName)
        if (!targetFile.canonicalFile.toPath().startsWith(canonicalUpdatesPath)) {
            return null
        }

        val alreadyReady = targetFile.exists() &&
            targetFile.length() >= minValidBytes &&
            expectedSha256 != null &&
            verifyFileSha256(targetFile, expectedSha256)

        return ResolvedUpdateCandidate(
            versionName = normalizedLatest,
            localFileName = finalFileName,
            targetFile = targetFile,
            downloadUrl = selectedAsset.downloadUrl,
            expectedBytes = selectedAsset.sizeBytes,
            releaseNotes = parsed?.releaseNotes.orEmpty(),
            isReady = alreadyReady,
            expectedSha256 = expectedSha256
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
     * Garantisce che il file salvato localmente includa sempre il numero di versione dell'app
     * e sia un basename sicuro privo di sequenze di path traversal.
     */
    fun buildVersionedLocalFileName(
        assetName: String,
        normalizedVersion: String,
        platform: TargetPlatform
    ): String {
        val baseName = assetName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("..", "_")
            .replace(SAFE_FILENAME_CHARS_REGEX, "_")
            .trim('.')
        if (baseName.isNotEmpty() && baseName.contains(normalizedVersion, ignoreCase = true)) {
            return baseName
        }
        val dotIdx = baseName.lastIndexOf('.')
        val ext = if (dotIdx >= 0) baseName.substring(dotIdx) else platform.primaryExtensions.first()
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
        return rawTag.takeIf { it.isNotEmpty() && isValidSemverTag(it) }
    }

    fun parseSha256ForAsset(checksumsText: String, assetName: String): String? {
        val targetBaseName = assetName.substringAfterLast('/').substringAfterLast('\\')
        if (targetBaseName.isEmpty()) return null
        for (rawLine in checksumsText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val match = SHA256_LINE_REGEX.matchEntire(line) ?: continue
            val hash = match.groupValues[1].lowercase(Locale.ROOT)
            val entryName = match.groupValues[2].trim().substringAfterLast('/').substringAfterLast('\\')
            if (entryName.equals(targetBaseName, ignoreCase = true)) {
                return hash
            }
        }
        return null
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun verifyFileSha256(file: File, expectedHex: String): Boolean {
        if (!file.exists() || !file.isFile) return false
        val normalizedExpected = expectedHex.trim().lowercase(Locale.ROOT)
        if (normalizedExpected.length != 64 || !normalizedExpected.all { it in '0'..'9' || it in 'a'..'f' }) {
            return false
        }
        return try {
            val actual = computeSha256(file)
            MessageDigest.isEqual(
                actual.toByteArray(Charsets.US_ASCII),
                normalizedExpected.toByteArray(Charsets.US_ASCII)
            )
        } catch (_: Exception) {
            false
        }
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
                if (!isTrustedHttpsUrl(RELEASES_WEB_LATEST_URL)) return null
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
                    val location = connection.getHeaderField("Location") ?: continue
                    val resolved = URL(URL(RELEASES_WEB_LATEST_URL), location).toString()
                    if (!isTrustedHttpsUrl(resolved)) continue
                    val tag = extractTagFromLatestRedirectUrl(resolved)
                    if (tag != null) return tag
                } else if (code == HttpURLConnection.HTTP_OK) {
                    val finalUrl = connection.url?.toString()
                    if (finalUrl != null && isTrustedHttpsUrl(finalUrl)) {
                        val tag = extractTagFromLatestRedirectUrl(finalUrl)
                        if (tag != null) return tag
                    }
                }
            } catch (_: Exception) {
                // Prova metodo successivo o fallback
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun readUtf8Bounded(input: InputStream, maxBytes: Int): String? {
        val buffer = ByteArray(8 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun fetchTrustedText(
        initialUrl: String,
        userAgent: String,
        acceptHeader: String?,
        maxBytes: Int
    ): String? {
        var connection: HttpURLConnection? = null
        return try {
            var currentUrl = initialUrl
            var redirectCount = 0
            while (true) {
                if (!isTrustedHttpsUrl(currentUrl)) return null
                connection?.disconnect()
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    useCaches = false
                    connectTimeout = 5000
                    readTimeout = 8000
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    if (acceptHeader != null) {
                        setRequestProperty("Accept", acceptHeader)
                    }
                    setRequestProperty("User-Agent", userAgent)
                }
                connection = conn
                val code = conn.responseCode
                if (code in 300..399 && redirectCount < 6) {
                    val nextLocation = conn.getHeaderField("Location")
                    if (!nextLocation.isNullOrBlank()) {
                        val resolved = URL(URL(currentUrl), nextLocation).toString()
                        if (!isTrustedHttpsUrl(resolved)) return null
                        currentUrl = resolved
                        redirectCount++
                        continue
                    }
                }
                break
            }
            val active = connection ?: return null
            if (active.responseCode == HttpURLConnection.HTTP_OK) {
                active.inputStream.use { readUtf8Bounded(it, maxBytes) }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    fun fetchLatestReleaseJsonText(userAgent: String): String? {
        return fetchTrustedText(
            initialUrl = RELEASES_LATEST_URL,
            userAgent = userAgent,
            acceptHeader = "application/vnd.github+json",
            maxBytes = MAX_JSON_BYTES
        )
    }

    fun fetchChecksumsText(checksumsUrl: String, userAgent: String): String? {
        return fetchTrustedText(
            initialUrl = checksumsUrl,
            userAgent = userAgent,
            acceptHeader = "text/plain",
            maxBytes = MAX_CHECKSUM_BYTES
        )
    }

    fun downloadFileAtomically(
        downloadUrl: String,
        targetFile: File,
        minValidBytes: Long,
        userAgent: String,
        expectedTotalBytes: Long = -1L,
        expectedSha256: String? = null,
        requireChecksum: Boolean = false,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): Boolean {
        if (requireChecksum && expectedSha256.isNullOrBlank()) return false
        if (!isTrustedHttpsUrl(downloadUrl)) return false

        val parentDir = targetFile.parentFile ?: return false
        parentDir.mkdirs()
        if (!targetFile.canonicalFile.toPath().startsWith(parentDir.canonicalFile.toPath())) {
            return false
        }

        val tempFile = File(parentDir, "${targetFile.name}.tmp")
        var connection: HttpURLConnection? = null
        try {
            var currentUrl = downloadUrl
            var redirectCount = 0
            while (true) {
                if (!isTrustedHttpsUrl(currentUrl)) return false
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
                        val resolved = URL(URL(currentUrl), nextLocation).toString()
                        if (!isTrustedHttpsUrl(resolved)) return false
                        currentUrl = resolved
                        redirectCount++
                        continue
                    }
                }
                break
            }

            val activeConnection = connection ?: return false
            if (activeConnection.responseCode == HttpURLConnection.HTTP_OK) {
                val contentLength = activeConnection.contentLengthLong
                if (contentLength > MAX_INSTALLER_BYTES) return false
                val totalBytes = contentLength.takeIf { it > 0L } ?: expectedTotalBytes
                val buffer = ByteArray(32 * 1024)
                var downloaded = 0L
                var lastEmitMs = 0L
                onProgress?.invoke(0L, totalBytes)

                activeConnection.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            downloaded += read
                            if (downloaded > MAX_INSTALLER_BYTES) {
                                return false
                            }
                            output.write(buffer, 0, read)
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
                    if (expectedSha256 != null && !verifyFileSha256(tempFile, expectedSha256)) {
                        return false
                    }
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
