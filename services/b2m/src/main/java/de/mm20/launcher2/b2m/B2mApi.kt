package de.mm20.launcher2.b2m

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class B2mApiException(message: String) : Exception(message)

class B2mApi(
    private val context: Context,
    @Suppress("unused") private val configStore: B2mConfigStore,
) {

    suspend fun fetchSync(config: B2mConfig): B2mSync = withContext(Dispatchers.IO) {
        val body = getJson(config, config.endpoint("/api/launcher/sync"))
        B2mJson.decodeFromString<B2mSync>(body)
    }

    suspend fun fetchTheme(config: B2mConfig): B2mTheme = withContext(Dispatchers.IO) {
        val body = getJson(config, config.endpoint("/api/launcher/theme"))
        B2mJson.decodeFromString<B2mTheme>(body)
    }

    /**
     * The wallpaper endpoint authenticates through ?token= because it is loaded
     * by the image loader, not by the JSON client.
     */
    fun wallpaperUrl(config: B2mConfig, path: String): String {
        val base = config.endpoint(path)
        if (config.token.isBlank()) return base
        val separator = if ('?' in base) "&" else "?"
        return base + separator + "token=" + URLEncoder.encode(config.token, "UTF-8")
    }

    suspend fun fetchLatestRelease(): GithubRelease = withContext(Dispatchers.IO) {
        val headers = mapOf(
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28",
        )
        val latest = runCatching {
            getJsonUrl("https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest", headers)
        }.getOrNull()
        if (latest != null) {
            val release = B2mJson.decodeFromString<GithubRelease>(latest)
            if (release.tag.isNotBlank()) return@withContext release
        }
        val listBody = getJsonUrl(
            "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=10",
            headers,
        )
        val releases = B2mJson.decodeFromString<List<GithubRelease>>(listBody)
        releases.firstOrNull { !it.draft && !it.prerelease && it.assets.any { a -> a.name.endsWith(".apk") } }
            ?: releases.firstOrNull { !it.draft && it.assets.any { a -> a.name.endsWith(".apk") } }
            ?: throw B2mApiException("No release with an APK was found")
    }

    suspend fun downloadApk(url: String, destination: File): File = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val temp = File(destination.parentFile, destination.name + ".part")
        if (temp.exists()) temp.delete()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", userAgent())
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw B2mApiException("APK download failed: HTTP $code")
            }
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            }
            if (temp.length() <= 0L) throw B2mApiException("Downloaded APK is empty")
            if (destination.exists()) destination.delete()
            if (!temp.renameTo(destination)) {
                throw B2mApiException("Could not move the downloaded APK")
            }
            destination
        } finally {
            connection.disconnect()
            if (temp.exists()) temp.delete()
        }
    }

    fun candidateApkAsset(release: GithubRelease): GithubAsset? {
        val apks = release.assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        return apks.firstOrNull { it.name.contains("latest", ignoreCase = true) }
            ?: apks.firstOrNull { !it.name.contains("fdroid", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    private fun getJson(config: B2mConfig, url: String): String {
        val headers = if (config.token.isNotBlank()) {
            mapOf("Authorization" to "Bearer ${config.token}")
        } else {
            emptyMap()
        }
        return getJsonUrl(url, headers)
    }

    private fun getJsonUrl(url: String, headers: Map<String, String>): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent())
            for ((key, value) in headers) setRequestProperty(key, value)
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val reason = when (code) {
                    401, 403 -> "Unauthorized. Check the B2M PIN/token."
                    404 -> "Endpoint not found. Check the server URL."
                    else -> "HTTP $code"
                }
                val detail = body.trim().take(160)
                throw B2mApiException(if (detail.isEmpty()) reason else "$reason $detail")
            }
            return body
        } catch (e: B2mApiException) {
            throw e
        } catch (e: Exception) {
            throw B2mApiException(e.message ?: "Network error")
        } finally {
            connection.disconnect()
        }
    }

    private fun userAgent(): String {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "unknown"
        return "B2M-Launcher/$version (Kvaesitso)"
    }

    companion object {
        const val REPO_OWNER = "INiNiDS"
        const val REPO_NAME = "Kvaesitso"
        const val RELEASES_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"
    }
}
