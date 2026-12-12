package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.domain.DayHero
import ai.hypertask.calorie.domain.DaySummary
import ai.hypertask.calorie.domain.MacroSummary
import ai.hypertask.calorie.ui.theme.Accent
import ai.hypertask.calorie.ui.theme.AccentSoft
import ai.hypertask.calorie.ui.theme.CardSurface
import ai.hypertask.calorie.ui.theme.Dimens
import ai.hypertask.calorie.ui.theme.Hairline
import ai.hypertask.calorie.ui.theme.Ink
import ai.hypertask.calorie.ui.theme.InkMuted
import ai.hypertask.calorie.ui.theme.MacroScale
import ai.hypertask.calorie.ui.theme.Motion
import ai.hypertask.calorie.ui.theme.OverGoal
import ai.hypertask.calorie.ui.theme.OverGoalSoft
import ai.hypertask.calorie.ui.theme.entrance
import ai.hypertask.calorie.ui.theme.motionTween
import ai.hypertask.calorie.ui.theme.tabular
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp

/**
 * Apple Health's summary card: one big number, the goal line, one bar and three macro rows.
 * Every number uses tabular figures so it lines up with the ledger's kcal column. The goal line
 * reads "600 left" or "120 over" from the sealed [DayHero], never "-120".
 */
@Composable
fun DayHeroCard(
    day: DaySummary,
    isToday: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(Dimens.CardRadius),
        color = CardSurface,
        border = BorderStroke(Dimens.Hairline, Hairline),
        modifier = modifier.fillMaxWidth().entrance(),
    ) {
        Column(
            modifier = Modifier.padding(Dimens.Xl),
            verticalArrangement = Arrangement.spacedBy(Dimens.Md),
        ) {
            Text(
                text = if (isToday) "Calories eaten today" else "Calories eaten",
                style = MaterialTheme.typography.labelLarge,
                color = InkMuted,
            )
            EatenNumber(day.consumed)
            GoalLine(day)
            Bar(
                fraction = day.consumed.toFloat() / day.goal.value.coerceAtLeast(1),
                color = if (day.hero is DayHero.Over) OverGoal else Accent,
                track = if (day.hero is DayHero.Over) OverGoalSoft else AccentSoft,
                height = Dimens.ProgressHeight,
                modifier = Modifier.fillMaxWidth(),
            )
            Macros(day.macros)
        }
    }
}

@Composable
private fun EatenNumber(consumed: Int) {
    Crossfade(targetState = consumed, animationSpec = motionTween(Motion.Slow), label = "eaten") { eaten ->
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = groupThousands(eaten),
                style = MaterialTheme.typography.displayLarge.tabular(),
                color = Ink,
                modifier = Modifier.testTag("day_hero_kcal"),
            )
            Text(
                text = " kcal",
                style = MaterialTheme.typography.titleMedium,
                color = InkMuted,
                modifier = Modifier.padding(bottom = Dimens.Sm),
            )
        }
    }
}

@Composable
private fun GoalLine(day: DaySummary) {
    val hero = day.hero
    val (label, color) =
        when (hero) {
            is DayHero.Remaining -> "${groupThousands(hero.left.value)} left" to Accent
            is DayHero.Over -> "${groupThousands(hero.overshoot.value)} over" to OverGoal
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "of ${groupThousands(day.goal.value)} kcal goal",
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = InkMuted,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.tabular(),
            color = color,
            modifier = Modifier.testTag("day_hero_left"),
        )
    }
}

@Composable
private fun Macros(macros: MacroSummary) {
    Column(
        modifier = Modifier.padding(top = Dimens.Xs),
        verticalArrangement = Arrangement.spacedBy(Dimens.Sm),
    ) {
        MacroRow("Protein", macros.proteinG, MacroScale.PROTEIN_G)
        MacroRow("Carbs", macros.carbsG, MacroScale.CARBS_G)
        MacroRow("Fat", macros.fatG, MacroScale.FAT_G)
    }
}

@Composable
private fun MacroRow(
    label: String,
    grams: Double,
    fullScale: Double,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = InkMuted,
            modifier = Modifier.width(Dimens.MacroLabelWidth),
        )
        Bar(
            fraction = (grams / fullScale).toFloat(),
            color = Accent,
            track = AccentSoft,
            height = Dimens.MacroBarHeight,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatGrams(grams),
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = Ink,
            textAlign = TextAlign.End,
            modifier = Modifier.width(Dimens.MacroValueWidth),
        )
    }
}

/** A flat bar: accent under the goal, warning over it, no gradient. */
@Composable
private fun Bar(
    fraction: Float,
    color: Color,
    track: Color,
    height: Dp,
    modifier: Modifier,
) {
    val shown by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = motionTween(Motion.Slow),
        label = "bar",
    )
    val shape = RoundedCornerShape(height)
    Box(modifier = modifier.height(height).clip(shape).background(track)) {
        Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(shown).background(color, shape))
    }
}
