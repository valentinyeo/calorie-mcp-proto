package ai.hypertask.calorie.domain

/** One installable APK from the Kotlin release line, `kotlin-android-<versionCode>` on GitHub. */
public data class AppRelease(
    public val versionCode: Int,
    public val tagName: String,
    public val apkUrl: String,
    public val apkSizeBytes: Long,
)

/** What the update banner at the top of the app shows. */
public sealed interface UpdateUiState {
    /** No newer release, or the check failed: an offline launch never nags. */
    public data object Hidden : UpdateUiState

    public data class Available(
        public val release: AppRelease,
    ) : UpdateUiState

    public data class Downloading(
        public val release: AppRelease,
        public val downloadedBytes: Long,
        public val totalBytes: Long,
    ) : UpdateUiState {
        /** 0 to 100, or 0 while the size is unknown. */
        public val percent: Int
            get() =
                if (totalBytes <= 0) {
                    0
                } else {
                    (downloadedBytes * FULL_PERCENT / totalBytes).toInt().coerceIn(0, FULL_PERCENT)
                }
    }

    public data class NeedsInstallPermission(
        public val release: AppRelease,
        public val apkPath: String,
    ) : UpdateUiState

    public data class ReadyToInstall(
        public val release: AppRelease,
        public val apkPath: String,
    ) : UpdateUiState

    public data class Failed(
        public val release: AppRelease,
        public val message: String,
    ) : UpdateUiState
}

/** Everything that moves the update banner. Only [reduceUpdate] turns these into state. */
public sealed interface UpdateEvent {
    public data class CheckCompleted(
        public val latest: AppRelease?,
    ) : UpdateEvent

    public data class DownloadStarted(
        public val release: AppRelease,
    ) : UpdateEvent

    public data class DownloadProgress(
        public val downloadedBytes: Long,
        public val totalBytes: Long,
    ) : UpdateEvent

    public data class DownloadSucceeded(
        public val apkPath: String,
        public val canInstallPackages: Boolean,
    ) : UpdateEvent

    public data class DownloadFailed(
        public val message: String,
    ) : UpdateEvent

    public data object InstallPermissionGranted : UpdateEvent

    public data class InstallFailed(
        public val message: String,
    ) : UpdateEvent
}

private const val FULL_PERCENT = 100
private val KOTLIN_RELEASE_TAG = Regex("^kotlin-android-(\\d+)$")

// The CI emulator reaches the runner host here; debug builds allow cleartext to it and nothing else.
private val EMULATOR_HOST_PREFIXES = listOf("http://10.0.2.2/", "http://10.0.2.2:")

/**
 * The run number in a `kotlin-android-<N>` tag, which is also that APK's versionCode. Anything
 * else is null, including the legacy Capacitor `android-<N>` tags.
 */
public fun parseKotlinReleaseNumber(tagName: String): Int? =
    KOTLIN_RELEASE_TAG
        .matchEntire(tagName)
        ?.groupValues
        ?.get(1)
        ?.toIntOrNull()
        ?.takeIf { it > 0 }

/**
 * The highest release newer than [currentVersionCode] with an APK the app may download: HTTPS, or
 * the CI emulator's host, and a `.apk` file. Null when the app is up to date.
 */
public fun selectNewerRelease(
    currentVersionCode: Int,
    releases: List<AppRelease>,
): AppRelease? =
    releases
        .filter { it.versionCode > currentVersionCode && isDownloadableApk(it.apkUrl) }
        .maxByOrNull { it.versionCode }

private fun isDownloadableApk(url: String): Boolean {
    val trustedHost = url.startsWith("https://") || EMULATOR_HOST_PREFIXES.any(url::startsWith)
    return trustedHost && url.endsWith(".apk")
}

/** The update banner's whole state machine. An event that does not fit the state leaves it as is. */
public fun reduceUpdate(
    state: UpdateUiState,
    event: UpdateEvent,
): UpdateUiState =
    when (event) {
        is UpdateEvent.CheckCompleted -> checkCompleted(state, event.latest)
        is UpdateEvent.DownloadStarted -> downloadStarted(state, event.release)
        is UpdateEvent.DownloadProgress -> downloadProgress(state, event)
        is UpdateEvent.DownloadSucceeded -> downloadSucceeded(state, event)
        is UpdateEvent.DownloadFailed -> downloadFailed(state, event.message)
        UpdateEvent.InstallPermissionGranted -> permissionGranted(state)
        is UpdateEvent.InstallFailed -> installFailed(state, event.message)
    }

/** A check only fills an idle banner; it never interrupts a download or an install. */
private fun checkCompleted(
    state: UpdateUiState,
    latest: AppRelease?,
): UpdateUiState {
    val idle = state is UpdateUiState.Hidden || state is UpdateUiState.Available
    if (!idle) return state
    return latest?.let(UpdateUiState::Available) ?: UpdateUiState.Hidden
}

/** Starting from the offer or from a failure (retry); a second tap while downloading does nothing. */
private fun downloadStarted(
    state: UpdateUiState,
    release: AppRelease,
): UpdateUiState {
    val startable = state is UpdateUiState.Available || state is UpdateUiState.Failed
    return if (startable) UpdateUiState.Downloading(release, 0, release.apkSizeBytes) else state
}

/** A server that sends no length keeps the size from the release listing. */
private fun downloadProgress(
    state: UpdateUiState,
    event: UpdateEvent.DownloadProgress,
): UpdateUiState =
    (state as? UpdateUiState.Downloading)
        ?.let {
            val total = if (event.totalBytes > 0) event.totalBytes else it.totalBytes
            it.copy(downloadedBytes = event.downloadedBytes, totalBytes = total)
        }
        ?: state

private fun downloadSucceeded(
    state: UpdateUiState,
    event: UpdateEvent.DownloadSucceeded,
): UpdateUiState =
    (state as? UpdateUiState.Downloading)
        ?.let {
            if (event.canInstallPackages) {
                UpdateUiState.ReadyToInstall(it.release, event.apkPath)
            } else {
                UpdateUiState.NeedsInstallPermission(it.release, event.apkPath)
            }
        }
        ?: state

private fun downloadFailed(
    state: UpdateUiState,
    message: String,
): UpdateUiState =
    (state as? UpdateUiState.Downloading)
        ?.let { UpdateUiState.Failed(it.release, message) }
        ?: state

private fun permissionGranted(state: UpdateUiState): UpdateUiState =
    (state as? UpdateUiState.NeedsInstallPermission)
        ?.let { UpdateUiState.ReadyToInstall(it.release, it.apkPath) }
        ?: state

private fun installFailed(
    state: UpdateUiState,
    message: String,
): UpdateUiState =
    when (state) {
        is UpdateUiState.ReadyToInstall -> UpdateUiState.Failed(state.release, message)
        is UpdateUiState.NeedsInstallPermission -> UpdateUiState.Failed(state.release, message)
        else -> state
    }
