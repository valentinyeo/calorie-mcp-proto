package ai.hypertask.calorie.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppUpdaterTest {
    private fun release(
        code: Int,
        url: String = "https://github.com/valentinyeo/calorie-mcp-proto/releases/download/kotlin-android-$code/app.apk",
    ): AppRelease = AppRelease(code, "kotlin-android-$code", url, SIZE)

    private val v42 = release(42)

    @Test
    fun `parses the run number from a kotlin-android tag`() {
        assertEquals(42, parseKotlinReleaseNumber("kotlin-android-42"))
        assertEquals(1, parseKotlinReleaseNumber("kotlin-android-1"))
        assertEquals(7, parseKotlinReleaseNumber("kotlin-android-007"))
    }

    @Test
    fun `rejects Capacitor tags and anything that is not exactly kotlin-android-N`() {
        assertNull(parseKotlinReleaseNumber("android-51"))
        assertNull(parseKotlinReleaseNumber("kotlin-android-"))
        assertNull(parseKotlinReleaseNumber("kotlin-android-0"))
        assertNull(parseKotlinReleaseNumber("kotlin-android--3"))
        assertNull(parseKotlinReleaseNumber("kotlin-android-12a"))
        assertNull(parseKotlinReleaseNumber("xkotlin-android-12"))
        assertNull(parseKotlinReleaseNumber("kotlin-android-12 "))
        assertNull(parseKotlinReleaseNumber("kotlin-android-99999999999"))
        assertNull(parseKotlinReleaseNumber(""))
    }

    @Test
    fun `picks the highest release newer than the installed one`() {
        val picked = selectNewerRelease(40, listOf(release(41), release(44), release(43)))

        assertEquals(44, picked?.versionCode)
    }

    @Test
    fun `ignores older and equal versions`() {
        assertNull(selectNewerRelease(44, listOf(release(41), release(44))))
        assertNull(selectNewerRelease(44, emptyList()))
    }

    @Test
    fun `ignores APKs that are not https or the emulator host, and files that are not APKs`() {
        val releases =
            listOf(
                release(50, url = "http://example.com/app.apk"),
                release(51, url = "https://example.com/app.zip"),
                release(52, url = "http://10.0.2.20.example.com/app.apk"),
                release(45),
            )

        assertEquals(45, selectNewerRelease(40, releases)?.versionCode)
        assertEquals(46, selectNewerRelease(40, listOf(release(46, url = "http://10.0.2.2:8788/a.apk")))?.versionCode)
    }

    @Test
    fun `a completed check offers the release, or hides the banner when there is none`() {
        assertEquals(UpdateUiState.Available(v42), reduceUpdate(UpdateUiState.Hidden, UpdateEvent.CheckCompleted(v42)))
        assertEquals(UpdateUiState.Hidden, reduceUpdate(UpdateUiState.Hidden, UpdateEvent.CheckCompleted(null)))
    }

    @Test
    fun `a late check never interrupts a download`() {
        val downloading = UpdateUiState.Downloading(v42, 10, SIZE)

        assertSame(downloading, reduceUpdate(downloading, UpdateEvent.CheckCompleted(null)))
    }

    @Test
    fun `download progress moves the bar and keeps the listed size when the server sends none`() {
        var state = reduceUpdate(UpdateUiState.Available(v42), UpdateEvent.DownloadStarted(v42))
        assertEquals(UpdateUiState.Downloading(v42, 0, SIZE), state)

        state = reduceUpdate(state, UpdateEvent.DownloadProgress(SIZE / 2, SIZE))
        assertEquals(50, (state as UpdateUiState.Downloading).percent)

        state = reduceUpdate(state, UpdateEvent.DownloadProgress(SIZE * 3 / 4, -1))
        assertEquals(UpdateUiState.Downloading(v42, SIZE * 3 / 4, SIZE), state)
        assertEquals(75, (state as UpdateUiState.Downloading).percent)
    }

    @Test
    fun `percent is zero while the size is unknown and never passes 100`() {
        assertEquals(0, UpdateUiState.Downloading(v42, 500, 0).percent)
        assertEquals(100, UpdateUiState.Downloading(v42, 2_000, 1_000).percent)
    }

    @Test
    fun `a second tap while downloading does not restart it`() {
        val downloading = UpdateUiState.Downloading(v42, 300, SIZE)

        assertSame(downloading, reduceUpdate(downloading, UpdateEvent.DownloadStarted(v42)))
    }

    @Test
    fun `a finished download is ready to install when the app may install packages`() {
        val state =
            reduceUpdate(
                UpdateUiState.Downloading(v42, SIZE, SIZE),
                UpdateEvent.DownloadSucceeded(APK, canInstallPackages = true),
            )

        assertEquals(UpdateUiState.ReadyToInstall(v42, APK), state)
    }

    @Test
    fun `without install permission the banner asks for it, then is ready once granted`() {
        val needs =
            reduceUpdate(
                UpdateUiState.Downloading(v42, SIZE, SIZE),
                UpdateEvent.DownloadSucceeded(APK, canInstallPackages = false),
            )
        assertEquals(UpdateUiState.NeedsInstallPermission(v42, APK), needs)

        assertEquals(UpdateUiState.ReadyToInstall(v42, APK), reduceUpdate(needs, UpdateEvent.InstallPermissionGranted))
    }

    @Test
    fun `permission granted outside the permission step changes nothing`() {
        val available = UpdateUiState.Available(v42)

        assertSame(available, reduceUpdate(available, UpdateEvent.InstallPermissionGranted))
    }

    @Test
    fun `a failed download can be retried from the start`() {
        val failed = reduceUpdate(UpdateUiState.Downloading(v42, 10, SIZE), UpdateEvent.DownloadFailed("offline"))
        assertEquals(UpdateUiState.Failed(v42, "offline"), failed)

        assertEquals(UpdateUiState.Downloading(v42, 0, SIZE), reduceUpdate(failed, UpdateEvent.DownloadStarted(v42)))
    }

    @Test
    fun `an installer that will not open fails the update, from either install step`() {
        val failed = UpdateUiState.Failed(v42, "no installer")
        val event = UpdateEvent.InstallFailed("no installer")

        assertEquals(failed, reduceUpdate(UpdateUiState.ReadyToInstall(v42, APK), event))
        assertEquals(failed, reduceUpdate(UpdateUiState.NeedsInstallPermission(v42, APK), event))
    }

    @Test
    fun `download events outside a download change nothing`() {
        val hidden = UpdateUiState.Hidden

        assertSame(hidden, reduceUpdate(hidden, UpdateEvent.DownloadProgress(1, 2)))
        assertSame(hidden, reduceUpdate(hidden, UpdateEvent.DownloadSucceeded(APK, canInstallPackages = true)))
        assertSame(hidden, reduceUpdate(hidden, UpdateEvent.DownloadFailed("x")))
        assertSame(hidden, reduceUpdate(hidden, UpdateEvent.DownloadStarted(v42)))
        assertSame(hidden, reduceUpdate(hidden, UpdateEvent.InstallFailed("x")))
    }

    private companion object {
        const val SIZE = 8_000_000L
        const val APK = "/data/cache/updates/calorie-tracker-v42.apk"
    }
}
