package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.AppRelease
import java.io.File

/** Where the in-app updater finds newer APKs, and how it downloads one. */
interface UpdateApi {
    /** Every published `kotlin-android-<N>` release with an APK, newest or not. */
    suspend fun fetchReleases(): Result<List<AppRelease>>

    /**
     * Streams [url] into [destFile], reporting `(downloaded, total)` bytes as it goes; total is -1
     * when the server sends no length. A half-written file never takes [destFile]'s name.
     */
    suspend fun downloadApk(
        url: String,
        destFile: File,
        onProgress: (Long, Long) -> Unit,
    ): Result<File>
}
