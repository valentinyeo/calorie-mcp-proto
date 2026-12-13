package ai.hypertask.calorie.di

import ai.hypertask.calorie.BuildConfig
import ai.hypertask.calorie.data.ApkInstaller
import ai.hypertask.calorie.data.DayApi
import ai.hypertask.calorie.data.DayRepository
import ai.hypertask.calorie.data.EncryptedSessionStore
import ai.hypertask.calorie.data.KtorDayApi
import ai.hypertask.calorie.data.KtorUpdateApi
import ai.hypertask.calorie.data.SessionStore
import ai.hypertask.calorie.data.UpdateApi
import android.content.Context
import java.io.File

/**
 * The app's whole object graph, built once in [ai.hypertask.calorie.CalorieApplication.onCreate].
 * Manual on purpose: no Hilt, no KSP, no reflection, so a missing dependency is a compile error.
 */
class AppContainer(
    context: Context,
    baseUrl: String = BuildConfig.API_BASE_URL,
) {
    val sessions: SessionStore = EncryptedSessionStore(context)
    val api: DayApi = KtorDayApi(baseUrl = baseUrl, sessionToken = sessions::read)
    val repository: DayRepository = DayRepository(api, sessions)
    val updateApi: UpdateApi = KtorUpdateApi(releasesUrl = BuildConfig.RELEASES_API_URL)
    val installer: ApkInstaller = ApkInstaller(context)

    /** Downloaded update APKs. The FileProvider shares this folder, and only this folder. */
    val updatesDir: File = File(context.cacheDir, "updates")
}
