package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.BuildConfig
import ai.hypertask.calorie.domain.DayIntent
import ai.hypertask.calorie.domain.DayUiState
import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.PendingUndo
import ai.hypertask.calorie.ui.theme.Accent
import ai.hypertask.calorie.ui.theme.Canvas
import ai.hypertask.calorie.ui.theme.CardSurface
import ai.hypertask.calorie.ui.theme.Dimens
import ai.hypertask.calorie.ui.theme.Ink
import ai.hypertask.calorie.ui.theme.InkMuted
import ai.hypertask.calorie.ui.theme.Motion
import ai.hypertask.calorie.ui.theme.TABULAR_FIGURES
import ai.hypertask.calorie.ui.theme.motionTween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow

/** The whole app is one screen: sign in, or one day with its week, hero card and ledger. */
@Composable
fun DayScreen(
    state: DayUiState,
    onIntent: (DayIntent) -> Unit,
    onGoogleSignIn: () -> Unit = {},
    appVersion: String = "v${BuildConfig.VERSION_NAME}",
) {
    when (state) {
        is DayUiState.SignedOut ->
            SignInScreen(
                status = state.status,
                onSignIn = { email, password -> onIntent(DayIntent.SignIn(email, password)) },
                onGoogleSignIn = onGoogleSignIn,
                appVersion = appVersion,
            )
        DayUiState.Loading -> CenteredProgress(appVersion = appVersion)
        is DayUiState.Failed -> FailedScreen(state.reason, onIntent, appVersion = appVersion)
        is DayUiState.Ready -> ReadyScreen(state, onIntent, appVersion = appVersion)
    }
}

@Composable
private fun ReadyScreen(
    state: DayUiState.Ready,
    onIntent: (DayIntent) -> Unit,
    appVersion: String,
) {
    Scaffold(
        containerColor = Canvas,
        topBar = { DayTopBar(refreshing = state.refreshing, onIntent = onIntent, appVersion = appVersion) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onIntent(DayIntent.OpenAdd) },
                containerColor = Accent,
                contentColor = CardSurface,
                modifier = Modifier.testTag("fab_add_food"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add food")
            }
        },
        snackbarHost = { DayMessages(undo = state.pendingUndo, notice = state.notice, onIntent = onIntent) },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            DayStrip(
                days = state.week.days,
                selected = state.selected,
                today = state.week.today,
                onSelect = { onIntent(DayIntent.SelectDay(it)) },
                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.Sm),
            )
            DayLedger(state = state, onIntent = onIntent, modifier = Modifier.weight(1f))
        }
    }
    EntrySheet(sheet = state.sheet, saving = state.refreshing, onIntent = onIntent)
}

/** The hero and the ledger cross-fade together when the selected day changes, and only then. */
@Composable
private fun DayLedger(
    state: DayUiState.Ready,
    onIntent: (DayIntent) -> Unit,
    modifier: Modifier,
) {
    val fade = motionTween<Float>(Motion.Slow)
    AnimatedContent(
        targetState = state.day,
        modifier = modifier,
        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
        contentKey = { it.date },
        label = "day",
    ) { day ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = Dimens.ScreenPadding,
                top = Dimens.Sm,
                end = Dimens.ScreenPadding,
                bottom = Dimens.FabClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.Sm),
        ) {
            item(key = "hero") {
                DayHeroCard(day = day, isToday = day.date == state.week.today)
            }
            item(key = "meals") {
                Text(
                    text = "Meals",
                    style = MaterialTheme.typography.titleSmall,
                    color = InkMuted,
                    modifier = Modifier.padding(top = Dimens.Md, bottom = Dimens.Xs),
                )
            }
            mealLedger(
                meals = day.meals,
                onOpen = { onIntent(DayIntent.OpenEdit(it)) },
                onDelete = { onIntent(DayIntent.DeleteEntry(it)) },
            )
        }
    }
}

@Composable
private fun DayTopBar(
    refreshing: Boolean,
    onIntent: (DayIntent) -> Unit,
    appVersion: String,
) {
    TopAppBar(
        title = {
            Column {
                Text(
                    text = "Calorie Tracker",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = appVersion,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkMuted,
                    maxLines = 1,
                    softWrap = false,
                    fontFeatureSettings = TABULAR_FIGURES,
                    modifier = Modifier.testTag("app_version"),
                )
            }
        },
        actions = {
            TextButton(
                onClick = { onIntent(DayIntent.Refresh) },
                enabled = !refreshing,
                modifier = Modifier.testTag("refresh_button"),
            ) {
                Text(if (refreshing) "Updating" else "Refresh")
            }
            TextButton(onClick = { onIntent(DayIntent.SignOut) }, modifier = Modifier.testTag("sign_out_button")) {
                Text("Sign out")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas, titleContentColor = Ink),
    )
}

/** The 30 second Undo bar after a delete, and a plain message when something did not go through. */
@Composable
private fun DayMessages(
    undo: PendingUndo?,
    notice: LoadFailure?,
    onIntent: (DayIntent) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = Dimens.Lg),
        verticalArrangement = Arrangement.spacedBy(Dimens.Sm),
    ) {
        if (notice != null) {
            Snackbar(
                modifier = Modifier.testTag("notice"),
                action = {
                    TextButton(onClick = { onIntent(DayIntent.DismissNotice) }) { Text("Dismiss") }
                },
            ) {
                Text(notice.message())
            }
        }
        if (undo != null) {
            Snackbar(
                action = {
                    TextButton(
                        onClick = { onIntent(DayIntent.UndoDelete) },
                        modifier = Modifier.testTag("undo_button"),
                    ) {
                        Text("Undo")
                    }
                },
            ) {
                Text("Deleted ${undo.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CenteredProgress(appVersion: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Ink)
        Text(
            text = appVersion,
            style = MaterialTheme.typography.labelSmall,
            color = InkMuted,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = Dimens.Xl)
                .testTag("app_version"),
        )
    }
}

@Composable
private fun FailedScreen(
    reason: LoadFailure,
    onIntent: (DayIntent) -> Unit,
    appVersion: String,
) {
    Box(modifier = Modifier.fillMaxSize().padding(Dimens.ScreenPadding), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.Md),
        ) {
            Text(reason.message(), style = MaterialTheme.typography.bodyLarge, color = Ink)
            Button(onClick = { onIntent(DayIntent.Refresh) }, modifier = Modifier.testTag("retry_button")) {
                Text("Try again")
            }
            TextButton(onClick = { onIntent(DayIntent.SignOut) }) { Text("Sign out") }
            Text(
                text = appVersion,
                style = MaterialTheme.typography.labelSmall,
                color = InkMuted,
                modifier = Modifier.testTag("app_version"),
            )
        }
    }
}
