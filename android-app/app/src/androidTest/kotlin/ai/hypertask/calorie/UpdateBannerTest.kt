package ai.hypertask.calorie

import ai.hypertask.calorie.domain.AppRelease
import ai.hypertask.calorie.domain.UpdateUiState
import ai.hypertask.calorie.ui.theme.CalorieTheme
import ai.hypertask.calorie.ui.update.UpdateBanner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The head banner on its own: one state at a time, no network and no installer. */
@RunWith(AndroidJUnit4::class)
class UpdateBannerTest {
    @get:Rule
    val compose = createComposeRule()

    private val release = AppRelease(42, "kotlin-android-42", "https://example.com/calorie-tracker.apk", 1_000L)

    private var taps = 0

    private fun show(state: UpdateUiState) {
        compose.setContent {
            CalorieTheme {
                UpdateBanner(
                    state = state,
                    onUpdateNow = { taps++ },
                    onOpenSettings = { taps++ },
                    onInstallNow = { taps++ },
                    onRetry = { taps++ },
                )
            }
        }
    }

    @Test
    fun availableOffersUpdateNow() {
        show(UpdateUiState.Available(release))

        compose.onNodeWithText("Version v42 is ready").assertIsDisplayed()
        compose
            .onNodeWithTag("update_now_button")
            .assertIsDisplayed()
            .assert(hasText("Update now"))
            .performClick()
        assertEquals(1, taps)
    }

    @Test
    fun downloadingShowsPercentAndProgress() {
        show(UpdateUiState.Downloading(release, downloadedBytes = 500, totalBytes = 1_000))

        compose.onNodeWithText("Downloading v42… 50%").assertIsDisplayed()
        compose
            .onNodeWithTag("update_progress")
            .assertIsDisplayed()
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo(HALF, 0f..1f)))
    }

    @Test
    fun readyToInstallOffersInstallNow() {
        show(UpdateUiState.ReadyToInstall(release, "/cache/updates/calorie-tracker-v42.apk"))

        compose.onNodeWithText("Version v42 ready to install").assertIsDisplayed()
        compose
            .onNodeWithTag("update_install_button")
            .assertIsDisplayed()
            .assert(hasText("Install now"))
            .performClick()
        assertEquals(1, taps)
    }

    @Test
    fun missingPermissionOffersSettingsAndFailureOffersRetry() {
        var state by mutableStateOf<UpdateUiState>(UpdateUiState.NeedsInstallPermission(release, "/cache/a.apk"))
        compose.setContent { CalorieTheme { UpdateBanner(state = state) } }

        compose.onNodeWithText("Allow installs from Calorie Tracker").assertIsDisplayed()
        compose.onNodeWithTag("update_permission_button").assert(hasText("Open settings"))

        state = UpdateUiState.Failed(release, "offline")
        compose.onNodeWithText("Update failed. Tap to retry.").assertIsDisplayed()
        compose.onNodeWithTag("update_retry_button").assert(hasText("Retry"))
    }

    @Test
    fun hiddenRendersNothing() {
        show(UpdateUiState.Hidden)

        compose.onNodeWithTag("update_banner").assertDoesNotExist()
        compose.onNodeWithTag("update_message").assertDoesNotExist()
    }

    private companion object {
        const val HALF = 0.5f
    }
}
