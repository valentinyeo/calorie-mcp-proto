package ai.hypertask.calorie

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the real MainActivity against the Worker that scripts/kotlin-emulator-proof.sh starts on
 * the CI runner, signed in as the account it seeds: one Claude meal today and one meal yesterday.
 * The script passes the account and the expected numbers as instrumentation arguments.
 *
 * It does not sign out at the end: the script relaunches the app afterwards and screenshots the
 * signed-in day screen.
 */
@RunWith(AndroidJUnit4::class)
class DayJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val args = InstrumentationRegistry.getArguments()

    private val expectedVersion = "v${BuildConfig.VERSION_NAME}"

    private fun arg(name: String): String =
        requireNotNull(args.getString(name)) { "missing instrumentation argument $name" }

    @Test
    fun signInSwitchDaysThenAddDeleteAndUndo() {
        val today = arg("today")
        val yesterday = arg("yesterday")
        val todayKcal = arg("todayKcal")
        val withToast = (todayKcal.toInt() + TOAST_KCAL).toString()

        signIn(arg("testEmail"), arg("testPassword"))

        // Today opens first, with the meal Claude logged over MCP and its source badge.
        waitFor(heroShows(todayKcal))
        assertVersionShown()
        waitFor(entryRow(arg("todayMeal")) and hasText("Claude"))

        // One tap on yesterday's pill shows yesterday; one tap back shows today again.
        compose.onNodeWithTag("day_strip_item_$yesterday").performClick()
        waitFor(heroShows(arg("yesterdayKcal")))
        waitFor(entryRow(arg("yesterdayMeal")))
        compose.onNodeWithTag("day_strip_item_$today").performClick()
        waitFor(heroShows(todayKcal))

        // Add a meal from the sheet; the total rises by its calories.
        compose.onNodeWithTag("fab_add_food").performClick()
        waitFor(hasTestTag("sheet_food"))
        compose.onNodeWithTag("sheet_food").performTextInput(TOAST)
        compose.onNodeWithTag("sheet_kcal").performTextInput(TOAST_KCAL.toString())
        compose.onNodeWithTag("sheet_portion").performTextInput("1 slice")
        compose.onNodeWithTag("sheet_submit").performClick()
        waitGone(hasTestTag("sheet_food"))
        waitFor(entryRow(TOAST))
        waitFor(heroShows(withToast))

        // Delete it from the edit sheet; the row leaves and the total drops back.
        compose.onNode(entryRow(TOAST)).performClick()
        waitFor(hasTestTag("sheet_delete"))
        compose.onNodeWithTag("sheet_delete").performClick()
        waitGone(entryRow(TOAST))
        waitFor(heroShows(todayKcal))

        // Undo inside the Worker's 30 second window brings the same row back exactly once.
        waitFor(hasTestTag("undo_button"))
        compose.onNodeWithTag("undo_button").performClick()
        waitFor(entryRow(TOAST))
        waitFor(heroShows(withToast))
        check(compose.onAllNodes(entryRow(TOAST)).fetchSemanticsNodes().size == 1) { "undo duplicated the entry" }
    }

    private fun signIn(email: String, password: String) {
        waitFor(hasTestTag("signin_google") and hasText("Continue with Google"))
        compose.onNodeWithTag("signin_google").assertIsDisplayed()
        assertVersionShown()
        waitFor(hasTestTag("signin_email"))
        compose.onNodeWithTag("signin_email").performTextInput(email)
        compose.onNodeWithTag("signin_password").performTextInput(password)
        compose.onNodeWithTag("signin_password").performImeAction()
        compose.waitForIdle()
        compose.onNodeWithTag("signin_submit").assertIsEnabled().performScrollTo().performClick()
    }

    private fun assertVersionShown() {
        waitFor(hasTestTag("app_version") and hasText(expectedVersion))
        compose.onNodeWithTag("app_version").assertIsDisplayed()
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitGone(matcher: SemanticsMatcher) {
        compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
    }

    private fun heroShows(kcal: String): SemanticsMatcher = hasTestTag("day_hero_kcal") and hasText(kcal)

    private fun entryRow(name: String): SemanticsMatcher =
        SemanticsMatcher("an entry row") { node ->
            node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("entry_row_") == true
        } and hasText(name)

    private companion object {
        const val TIMEOUT_MILLIS = 20_000L
        const val TOAST = "Toast, wholemeal"
        const val TOAST_KCAL = 90
    }
}
