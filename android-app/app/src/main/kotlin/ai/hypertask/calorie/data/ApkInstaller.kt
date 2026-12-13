package ai.hypertask.calorie.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

/**
 * Hands a downloaded APK to Android's own Package Installer, which shows its usual "Do you want
 * to update this app?" screen. The app never installs anything itself.
 */
class ApkInstaller(
    private val context: Context,
) {
    /** Whether the user has allowed this app to install apps ("Install unknown apps"). */
    fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Opens this app's own "Install unknown apps" switch in system settings. */
    fun openInstallPermissionSettings(): Result<Unit> =
        start(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

    /** Opens the system installer on [apkFile], shared read-only through the app's FileProvider. */
    fun launchInstall(apkFile: File): Result<Unit> =
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            start(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, APK_MIME_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (error: IllegalArgumentException) {
            // The file is outside the FileProvider's paths.
            Result.failure(error)
        }

    private fun start(intent: Intent): Result<Unit> =
        try {
            context.startActivity(intent)
            Result.success(Unit)
        } catch (error: ActivityNotFoundException) {
            Result.failure(error)
        } catch (error: SecurityException) {
            Result.failure(error)
        }
}
