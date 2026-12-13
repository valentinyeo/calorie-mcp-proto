package ai.hypertask.calorie

import ai.hypertask.calorie.domain.AuthCallbackParser
import ai.hypertask.calorie.domain.DayIntent
import ai.hypertask.calorie.ui.day.DayScreen
import ai.hypertask.calorie.ui.day.DayViewModel
import ai.hypertask.calorie.ui.theme.CalorieTheme
import ai.hypertask.calorie.ui.theme.Canvas
import ai.hypertask.calorie.ui.theme.LocalReducedMotion
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private var dayViewModel: DayViewModel? = null

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        // Read once per activity: at 0 every motion token collapses to 0 ms and press scale is skipped.
        val reducedMotion =
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val repository = (application as CalorieApplication).container.repository
        val viewModel = ViewModelProvider(this, DayViewModel.factory(repository))[DayViewModel::class.java]
        dayViewModel = viewModel
        handleAuthCallback(intent)
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                CalorieTheme {
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    // Test tags double as resource ids so `uiautomator dump` in the CI proof can see them.
                    val root = Modifier.fillMaxSize().background(Canvas).semantics { testTagsAsResourceId = true }
                    Box(modifier = root) {
                        DayScreen(
                            state = state,
                            onIntent = viewModel::onIntent,
                            onGoogleSignIn = ::openGoogleSignIn,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthCallback(intent)
    }

    private fun handleAuthCallback(intent: Intent?) {
        val token = AuthCallbackParser.extractToken(intent?.dataString) ?: return
        intent?.data = null
        dayViewModel?.onIntent(DayIntent.CompleteExternalSignIn(token))
    }

    private fun openGoogleSignIn() {
        val url = "${BuildConfig.API_BASE_URL.trimEnd('/')}/api/app/auth/google"
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}
