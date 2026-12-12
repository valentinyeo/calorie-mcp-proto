package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.domain.EntrySource
import ai.hypertask.calorie.domain.MealRow
import ai.hypertask.calorie.ui.theme.BadgeChatGpt
import ai.hypertask.calorie.ui.theme.BadgeChatGptText
import ai.hypertask.calorie.ui.theme.BadgeClaude
import ai.hypertask.calorie.ui.theme.BadgeClaudeText
import ai.hypertask.calorie.ui.theme.BadgeCli
import ai.hypertask.calorie.ui.theme.BadgeCliText
import ai.hypertask.calorie.ui.theme.BadgeManual
import ai.hypertask.calorie.ui.theme.BadgeManualText
import ai.hypertask.calorie.ui.theme.CardSurface
import ai.hypertask.calorie.ui.theme.Danger
import ai.hypertask.calorie.ui.theme.DangerSoft
import ai.hypertask.calorie.ui.theme.Dimens
import ai.hypertask.calorie.ui.theme.Ink
import ai.hypertask.calorie.ui.theme.InkMuted
import ai.hypertask.calorie.ui.theme.Motion
import ai.hypertask.calorie.ui.theme.motionTween
import ai.hypertask.calorie.ui.theme.pressScale
import ai.hypertask.calorie.ui.theme.tabular
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow

/**
 * The day's meals, newest first, in the order the Worker returned them. Tap a row to edit it;
 * swipe it left to delete it, then Undo brings it back for 30 seconds. Rows have one height
 * whether or not a portion exists, so nothing reflows when one leaves.
 */
fun LazyListScope.mealLedger(
    meals: List<MealRow>,
    onOpen: (MealRow) -> Unit,
    onDelete: (MealRow) -> Unit,
) {
    if (meals.isEmpty()) {
        item(key = "empty") { EmptyLedger() }
    }
    items(items = meals, key = { it.id.value }) { meal ->
        SwipeToDeleteRow(
            meal = meal,
            onOpen = onOpen,
            onDelete = onDelete,
            modifier =
                Modifier.animateItem(
                    fadeInSpec = motionTween(Motion.Fast),
                    placementSpec = motionTween(Motion.Fast),
                    fadeOutSpec = motionTween(Motion.Fast, Motion.Exit),
                ),
        )
    }
}

@Composable
private fun EmptyLedger() {
    Text(
        text = "Nothing logged yet. Tap + to add food.",
        style = MaterialTheme.typography.bodyMedium,
        color = InkMuted,
        modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.Xl).testTag("ledger_empty"),
    )
}

@Composable
private fun SwipeToDeleteRow(
    meal: MealRow,
    onOpen: (MealRow) -> Unit,
    onDelete: (MealRow) -> Unit,
    modifier: Modifier,
) {
    val state = rememberSwipeToDismissBoxState()
    val delete by rememberUpdatedState(onDelete)
    // Act on the settled value, not inside confirmValueChange, which can fire more than once per swipe.
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) delete(meal)
    }
    SwipeToDismissBox(
        state = state,
        backgroundContent = { DeleteBackground() },
        modifier = modifier.clip(RoundedCornerShape(Dimens.Md)),
        enableDismissFromStartToEnd = false,
    ) {
        LedgerRow(meal, onOpen)
    }
}

@Composable
private fun DeleteBackground() {
    Box(
        modifier = Modifier.fillMaxSize().background(DangerSoft).padding(horizontal = Dimens.Lg),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text("Delete", style = MaterialTheme.typography.labelLarge, color = Danger)
    }
}

@Composable
private fun LedgerRow(
    meal: MealRow,
    onOpen: (MealRow) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier =
            Modifier
                .testTag("entry_row_${meal.id.value}")
                .pressScale(interaction)
                .fillMaxWidth()
                .height(Dimens.RowHeight)
                .background(CardSurface)
                .clickable(interactionSource = interaction, indication = null) { onOpen(meal) }
                .padding(horizontal = Dimens.Lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = meal.time,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = InkMuted,
            modifier = Modifier.width(Dimens.TimeColumn),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Xs)) {
            Text(
                text = meal.name,
                style = MaterialTheme.typography.bodyLarge,
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.Sm),
            ) {
                meal.portion?.let { portion ->
                    Text(
                        text = portion,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                SourceBadge(meal.source)
            }
        }
        Row(modifier = Modifier.padding(start = Dimens.Md), verticalAlignment = Alignment.Bottom) {
            Text(
                text = groupThousands(meal.kcal.value),
                style = MaterialTheme.typography.titleMedium.tabular(),
                color = Ink,
            )
            Text(text = " kcal", style = MaterialTheme.typography.bodySmall, color = InkMuted)
        }
    }
}

@Composable
private fun SourceBadge(source: EntrySource) {
    val (fill, ink) = badgeColors(source)
    Text(
        text = source.label,
        style = MaterialTheme.typography.labelSmall,
        color = ink,
        maxLines = 1,
        modifier =
            Modifier
                .background(fill, RoundedCornerShape(Dimens.BadgeRadius))
                .padding(horizontal = Dimens.BadgePaddingH, vertical = Dimens.BadgePaddingV),
    )
}

private fun badgeColors(source: EntrySource): Pair<Color, Color> =
    when (source) {
        EntrySource.Claude -> BadgeClaude to BadgeClaudeText
        EntrySource.ChatGpt, EntrySource.ChatGptPhoto -> BadgeChatGpt to BadgeChatGptText
        EntrySource.Cli -> BadgeCli to BadgeCliText
        EntrySource.Manual -> BadgeManual to BadgeManualText
    }
