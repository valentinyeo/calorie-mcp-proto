package ai.hypertask.calorie.ui.update

import ai.hypertask.calorie.domain.UpdateUiState
import ai.hypertask.calorie.ui.theme.Accent
import ai.hypertask.calorie.ui.theme.AccentSoft
import ai.hypertask.calorie.ui.theme.CardSurface
import ai.hypertask.calorie.ui.theme.Dimens
import ai.hypertask.calorie.ui.theme.Ink
import ai.hypertask.calorie.ui.theme.Motion
import ai.hypertask.calorie.ui.theme.motionTween
import ai.hypertask.calorie.ui.theme.pressScale
import ai.hypertask.calorie.ui.theme.tabular
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * The head banner above every screen: a newer version is ready, it is downloading, it needs the
 * install permission, it is ready to install, or it failed. Nothing at all while [UpdateUiState.Hidden].
 */
@Composable
fun UpdateBanner(
    state: UpdateUiState,
    modifier: Modifier = Modifier,
    onUpdateNow: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onInstallNow: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    val spec = motionTween<Float>(Motion.Base)
    AnimatedVisibility(
        visible = state !is UpdateUiState.Hidden,
        modifier = modifier,
        enter = fadeIn(spec) + expandVertically(motionTween(Motion.Base)),
        exit = fadeOut(spec) + shrinkVertically(motionTween(Motion.Base)),
        label = "update_banner",
    ) {
        Surface(
            shape = RoundedCornerShape(Dimens.PillRadius),
            color = AccentSoft,
            contentColor = Ink,
            border = BorderStroke(Dimens.Hairline, Accent),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.Sm)
                .testTag("update_banner"),
        ) {
            BannerContent(state, onUpdateNow, onOpenSettings, onInstallNow, onRetry)
        }
    }
}

@Composable
private fun BannerContent(
    state: UpdateUiState,
    onUpdateNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onInstallNow: () -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        UpdateUiState.Hidden -> Unit
        is UpdateUiState.Available ->
            BannerRow("Version v${state.release.versionCode} is ready") {
                BannerButton("Update now", "update_now_button", onUpdateNow)
            }
        is UpdateUiState.Downloading -> DownloadingRow(state)
        is UpdateUiState.NeedsInstallPermission ->
            BannerRow("Allow installs from Calorie Tracker") {
                BannerButton("Open settings", "update_permission_button", onOpenSettings)
            }
        is UpdateUiState.ReadyToInstall ->
            BannerRow("Version v${state.release.versionCode} ready to install") {
                BannerButton("Install now", "update_install_button", onInstallNow)
            }
        is UpdateUiState.Failed ->
            BannerRow("Update failed. Tap to retry.") {
                BannerButton("Retry", "update_retry_button", onRetry)
            }
    }
}

@Composable
private fun BannerRow(
    message: String,
    button: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.padding(start = Dimens.Lg, top = Dimens.Sm, end = Dimens.Sm, bottom = Dimens.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Md),
    ) {
        BannerMessage(message, Modifier.weight(1f))
        button()
    }
}

@Composable
private fun DownloadingRow(state: UpdateUiState.Downloading) {
    Column(
        modifier = Modifier.padding(horizontal = Dimens.Lg, vertical = Dimens.Md),
        verticalArrangement = Arrangement.spacedBy(Dimens.Sm),
    ) {
        BannerMessage("Downloading v${state.release.versionCode}… ${state.percent}%", Modifier)
        val progressModifier = Modifier.fillMaxWidth().testTag("update_progress")
        if (state.totalBytes > 0) {
            LinearProgressIndicator(
                progress = { state.percent / FULL_PERCENT },
                modifier = progressModifier,
                color = Accent,
                trackColor = CardSurface,
            )
        } else {
            LinearProgressIndicator(modifier = progressModifier, color = Accent, trackColor = CardSurface)
        }
    }
}

@Composable
private fun BannerMessage(
    message: String,
    modifier: Modifier,
) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium.tabular(),
        color = Ink,
        modifier = modifier.testTag("update_message"),
    )
}

@Composable
private fun BannerButton(
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = interaction,
        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = CardSurface),
        modifier = Modifier.pressScale(interaction).testTag(tag),
    ) {
        Text(label)
    }
}

private const val FULL_PERCENT = 100f
