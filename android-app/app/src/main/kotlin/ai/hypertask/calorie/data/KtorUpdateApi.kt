package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.AppRelease
import ai.hypertask.calorie.domain.parseKotlinReleaseNumber
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private const val CONNECT_TIMEOUT_MILLIS = 15_000L
private const val SOCKET_TIMEOUT_MILLIS = 30_000L
private const val CHECK_TIMEOUT_MILLIS = 15_000L
private const val BUFFER_BYTES = 64 * 1024
private const val UNKNOWN_SIZE = -1L
private const val PART_SUFFIX = ".part"
private const val GITHUB_JSON = "application/vnd.github+json"

// The GitHub Releases API sends dozens of fields per release; the updater reads four.
private val githubJson = Json { ignoreUnknownKeys = true }

/**
 * [UpdateApi] over Ktor and OkHttp against the GitHub Releases API. The download has no overall
 * time limit, only a socket timeout, so a slow connection finishes a large APK instead of failing.
 */
class KtorUpdateApi(
    private val releasesUrl: String,
    engine: HttpClientEngine = OkHttp.create(),
) : UpdateApi {
    private val client =
        HttpClient(engine) {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = CONNECT_TIMEOUT_MILLIS
                socketTimeoutMillis = SOCKET_TIMEOUT_MILLIS
            }
        }

    override suspend fun fetchReleases(): Result<List<AppRelease>> =
        try {
            val response =
                client.get(releasesUrl) {
                    header(HttpHeaders.Accept, GITHUB_JSON)
                    timeout { requestTimeoutMillis = CHECK_TIMEOUT_MILLIS }
                }
            if (response.status.isSuccess()) {
                Result.success(parseReleases(response.bodyAsText()))
            } else {
                Result.failure(IOException("The releases list answered ${response.status.value}"))
            }
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException: not the JSON we expected.
            Result.failure(error)
        }

    override suspend fun downloadApk(
        url: String,
        destFile: File,
        onProgress: (Long, Long) -> Unit,
    ): Result<File> =
        withContext(Dispatchers.IO) {
            val part = File(destFile.path + PART_SUFFIX)
            try {
                destFile.parentFile?.mkdirs()
                client.prepareGet(url).execute { response -> writeBody(response, part, onProgress) }
                replaceWith(part, destFile)
                Result.success(destFile)
            } catch (error: IOException) {
                Result.failure(error)
            } finally {
                // After a successful rename there is no part file left; on any failure or
                // cancellation this removes the half-written one.
                part.delete()
            }
        }
}

private fun parseReleases(body: String): List<AppRelease> =
    githubJson
        .decodeFromString(ListSerializer(GithubRelease.serializer()), body)
        .filterNot { it.draft || it.prerelease }
        .mapNotNull(::toAppRelease)

private fun toAppRelease(release: GithubRelease): AppRelease? {
    val versionCode = parseKotlinReleaseNumber(release.tagName)
    val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
    return if (versionCode == null || apk == null) {
        null
    } else {
        AppRelease(versionCode, release.tagName, apk.browserDownloadUrl, apk.size)
    }
}

private suspend fun writeBody(
    response: HttpResponse,
    part: File,
    onProgress: (Long, Long) -> Unit,
) {
    if (!response.status.isSuccess()) throw IOException("The download answered ${response.status.value}")
    val total = response.contentLength() ?: UNKNOWN_SIZE
    val channel = response.bodyAsChannel()
    val buffer = ByteArray(BUFFER_BYTES)
    var downloaded = 0L
    FileOutputStream(part).use { out ->
        var read = channel.readAvailable(buffer, 0, buffer.size)
        while (read >= 0) {
            if (read > 0) {
                out.write(buffer, 0, read)
                downloaded += read
                onProgress(downloaded, total)
            }
            read = channel.readAvailable(buffer, 0, buffer.size)
        }
        out.flush()
        out.fd.sync()
    }
}

/** Swaps the finished download into place, replacing an older copy of the same version. */
private fun replaceWith(
    part: File,
    destFile: File,
) {
    if (destFile.exists() && !destFile.delete()) throw IOException("Could not remove the old ${destFile.name}")
    if (!part.renameTo(destFile)) throw IOException("Could not save ${destFile.name}")
}

@Serializable
private data class GithubRelease(
    @SerialName("tag_name")
    val tagName: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
private data class GithubAsset(
    val name: String,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String,
    val size: Long = 0,
)
