package ai.hypertask.calorie.ui.update

import ai.hypertask.calorie.data.ApkInstaller
import ai.hypertask.calorie.data.UpdateApi
import ai.hypertask.calorie.domain.AppRelease
import ai.hypertask.calorie.domain.UpdateEvent
import ai.hypertask.calorie.domain.UpdateUiState
import ai.hypertask.calorie.domain.reduceUpdate
import ai.hypertask.calorie.domain.selectNewerRelease
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

private const val DOWNLOAD_FAILED = "The download did not finish."
private const val INSTALLER_FAILED = "The installer did not open."

/**
 * The update banner. Checks GitHub Releases once per launch, downloads the newer APK on "Update
 * now" and opens Android's installer. Every outcome goes through the pure [reduceUpdate].
 */
class UpdateViewModel(
    private val updateApi: UpdateApi,
    private val installer: ApkInstaller,
    private val updatesDir: File,
    currentVersionCode: Int,
) : ViewModel() {
    private val mutableState = MutableStateFlow<UpdateUiState>(UpdateUiState.Hidden)
    val state: StateFlow<UpdateUiState> = mutableState.asStateFlow()

    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            // A failed check stays Hidden: an offline launch never nags.
            updateApi.fetchReleases().onSuccess { releases ->
                emit(UpdateEvent.CheckCompleted(selectNewerRelease(currentVersionCode, releases)))
            }
        }
    }

    /** "Update now", and "Retry" after a failure. */
    fun onUpdateNow() {
        val release =
            when (val current = state.value) {
                is UpdateUiState.Available -> current.release
                is UpdateUiState.Failed -> current.release
                else -> null
            }
        if (release == null || downloadJob?.isActive == true) return
        emit(UpdateEvent.DownloadStarted(release))
        downloadJob = viewModelScope.launch { download(release) }
    }

    /** "Install now". Without the install permission it opens the settings switch instead. */
    fun onInstallNow() {
        val ready = state.value as? UpdateUiState.ReadyToInstall ?: return
        if (installer.canRequestPackageInstalls()) install(ready.apkPath) else onOpenSettings()
    }

    /** "Open settings" on the permission step. */
    fun onOpenSettings() {
        installer.openInstallPermissionSettings()
    }

    /** Back from settings with the permission now on: go straight to the installer. */
    fun onResume() {
        val waiting = state.value as? UpdateUiState.NeedsInstallPermission ?: return
        if (!installer.canRequestPackageInstalls()) return
        emit(UpdateEvent.InstallPermissionGranted)
        install(waiting.apkPath)
    }

    private suspend fun download(release: AppRelease) {
        val apk = File(updatesDir, "calorie-tracker-v${release.versionCode}.apk")
        // Older downloads are dead weight once a newer one starts.
        updatesDir.listFiles()?.filter { it.name != apk.name }?.forEach { it.delete() }
        // StateFlow keeps only the latest progress and Compose draws once per frame, so every
        // chunk can report without flooding the screen.
        updateApi
            .downloadApk(release.apkUrl, apk) { downloaded, total ->
                emit(UpdateEvent.DownloadProgress(downloaded, total))
            }.onSuccess { file ->
                emit(UpdateEvent.DownloadSucceeded(file.absolutePath, installer.canRequestPackageInstalls()))
                afterDownload()
            }.onFailure { emit(UpdateEvent.DownloadFailed(DOWNLOAD_FAILED)) }
    }

    private fun afterDownload() {
        when (val current = state.value) {
            is UpdateUiState.ReadyToInstall -> install(current.apkPath)
            is UpdateUiState.NeedsInstallPermission -> onOpenSettings()
            else -> Unit
        }
    }

    private fun install(apkPath: String) {
        installer.launchInstall(File(apkPath)).onFailure { emit(UpdateEvent.InstallFailed(INSTALLER_FAILED)) }
    }

    private fun emit(event: UpdateEvent) {
        mutableState.update { reduceUpdate(it, event) }
    }

    companion object {
        fun factory(
            updateApi: UpdateApi,
            installer: ApkInstaller,
            updatesDir: File,
            currentVersionCode: Int,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { UpdateViewModel(updateApi, installer, updatesDir, currentVersionCode) }
            }
    }
}
