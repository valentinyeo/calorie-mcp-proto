package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.selectNewerRelease
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateApiTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val seen = mutableListOf<HttpRequestData>()

    private fun api(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: ByteArray = RELEASES_JSON.toByteArray(),
    ): KtorUpdateApi {
        val engine =
            MockEngine { request ->
                seen += request
                respond(content = body, status = status, headers = headersOf(HttpHeaders.ContentLength, "${body.size}"))
            }
        return KtorUpdateApi(releasesUrl = RELEASES_URL, engine = engine)
    }

    @Test
    fun `reads kotlin-android releases with an APK and skips Capacitor tags, drafts and prereleases`() =
        runTest {
            val releases = api().fetchReleases().getOrThrow()

            assertEquals(listOf(53, 52), releases.map { it.versionCode })
            val request = seen.single()
            assertEquals(RELEASES_URL, request.url.toString())
            val accepts = request.headers.getAll(HttpHeaders.Accept).orEmpty()
            assertTrue(accepts.contains("application/vnd.github+json"))
        }

    @Test
    fun `the newest kotlin-android release wins, and its APK is the one to download`() =
        runTest {
            val newest = selectNewerRelease(40, api().fetchReleases().getOrThrow())

            assertEquals("kotlin-android-53", newest?.tagName)
            assertEquals("$DOWNLOADS/kotlin-android-53/calorie-tracker-kotlin-debug.apk", newest?.apkUrl)
            assertEquals(9_437_184L, newest?.apkSizeBytes)
        }

    @Test
    fun `a refused or unreadable releases list is a failure, so the banner stays hidden`() =
        runTest {
            assertTrue(api(status = HttpStatusCode.Forbidden).fetchReleases().isFailure)
            assertTrue(api(body = "<html>rate limited</html>".toByteArray()).fetchReleases().isFailure)
        }

    @Test
    fun `downloads the APK in place of an older copy, reports progress, and leaves no part file`() =
        runTest {
            val bytes = ByteArray(APK_BYTES) { (it % BYTE_RANGE).toByte() }
            val dest = File(tmp.root, "updates/calorie-tracker-v53.apk")
            dest.parentFile?.mkdirs()
            dest.writeText("an older, broken download")
            val progress = mutableListOf<Pair<Long, Long>>()

            val result = api(body = bytes).downloadApk(APK_URL, dest) { done, total -> progress += done to total }

            assertEquals(dest, result.getOrThrow())
            assertArrayEquals(bytes, dest.readBytes())
            assertEquals(APK_BYTES.toLong() to APK_BYTES.toLong(), progress.last())
            assertTrue(progress.zipWithNext().all { (a, b) -> b.first > a.first })
            assertFalse(File(dest.path + ".part").exists())
        }

    @Test
    fun `a failed download keeps neither the APK nor a part file`() =
        runTest {
            val dest = File(tmp.root, "updates/calorie-tracker-v53.apk")

            val missing = api(status = HttpStatusCode.NotFound, body = "gone".toByteArray())

            val result = missing.downloadApk(APK_URL, dest) { _, _ -> }

            assertTrue(result.isFailure)
            assertFalse(dest.exists())
            assertFalse(File(dest.path + ".part").exists())
        }

    private companion object {
        const val RELEASES_URL = "https://api.github.com/repos/valentinyeo/calorie-mcp-proto/releases?per_page=10"
        const val DOWNLOADS = "https://github.com/valentinyeo/calorie-mcp-proto/releases/download"
        const val APK_URL = "$DOWNLOADS/kotlin-android-53/calorie-tracker-kotlin-debug.apk"
        const val APK_BYTES = 200_000
        const val BYTE_RANGE = 251

        // Trimmed GitHub Releases API response: extra fields the app ignores, a legacy Capacitor
        // release, a draft, a prerelease and a Kotlin release with no APK attached.
        val RELEASES_JSON =
            """
            [
              {"id": 1, "tag_name": "kotlin-android-55", "draft": false, "prerelease": true,
               "assets": [{"name": "calorie-tracker-kotlin-debug.apk", "size": 1,
                 "browser_download_url": "$DOWNLOADS/kotlin-android-55/calorie-tracker-kotlin-debug.apk"}]},
              {"id": 2, "tag_name": "kotlin-android-54", "draft": true, "prerelease": false,
               "assets": [{"name": "calorie-tracker-kotlin-debug.apk", "size": 1,
                 "browser_download_url": "$DOWNLOADS/kotlin-android-54/calorie-tracker-kotlin-debug.apk"}]},
              {"id": 3, "tag_name": "kotlin-android-53", "name": "Calorie Tracker Kotlin debug APK 53",
               "draft": false, "prerelease": false, "html_url": "https://github.com/x", "author": {"login": "bot"},
               "assets": [{"name": "calorie-tracker-kotlin-debug.apk", "size": 9437184,
                 "content_type": "application/vnd.android.package-archive", "download_count": 3,
                 "browser_download_url": "$DOWNLOADS/kotlin-android-53/calorie-tracker-kotlin-debug.apk"}]},
              {"id": 4, "tag_name": "android-51", "draft": false, "prerelease": false,
               "assets": [{"name": "calorie-tracker-debug.apk", "size": 1,
                 "browser_download_url": "$DOWNLOADS/android-51/calorie-tracker-debug.apk"}]},
              {"id": 5, "tag_name": "kotlin-android-52", "draft": false, "prerelease": false,
               "assets": [{"name": "calorie-tracker-kotlin-debug.apk", "size": 9000000,
                 "browser_download_url": "$DOWNLOADS/kotlin-android-52/calorie-tracker-kotlin-debug.apk"}]},
              {"id": 6, "tag_name": "kotlin-android-50", "draft": false, "prerelease": false, "assets": []}
            ]
            """.trimIndent()
    }
}
