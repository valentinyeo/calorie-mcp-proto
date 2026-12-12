package ai.hypertask.calorie

import ai.hypertask.calorie.ui.day.DayScreen
import ai.hypertask.calorie.ui.day.DayViewModel
import ai.hypertask.calorie.ui.theme.CalorieTheme
import ai.hypertask.calorie.ui.theme.Canvas
import ai.hypertask.calorie.ui.theme.LocalReducedMotion
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Read once per activity: at 0 every motion token collapses to 0 ms and press scale is skipped.
        val reducedMotion =
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val repository = (application as CalorieApplication).container.repository
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                CalorieTheme {
                    val viewModel: DayViewModel = viewModel(factory = DayViewModel.factory(repository))
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    // Test tags double as resource ids so `uiautomator dump` in the CI proof can see them.
                    val root = Modifier.fillMaxSize().background(Canvas).semantics { testTagsAsResourceId = true }
                    Box(modifier = root) {
                        DayScreen(state = state, onIntent = viewModel::onIntent)
                    }
                }
            }
        }
    }
}
