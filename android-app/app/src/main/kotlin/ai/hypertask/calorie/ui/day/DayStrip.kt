package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.domain.DayStatus
import ai.hypertask.calorie.domain.LocalDateIso
import ai.hypertask.calorie.domain.StripDay
import ai.hypertask.calorie.ui.theme.Accent
import ai.hypertask.calorie.ui.theme.CardSurface
import ai.hypertask.calorie.ui.theme.Dimens
import ai.hypertask.calorie.ui.theme.EmptyDot
import ai.hypertask.calorie.ui.theme.Ink
import ai.hypertask.calorie.ui.theme.InkMuted
import ai.hypertask.calorie.ui.theme.Motion
import ai.hypertask.calorie.ui.theme.OverGoal
import ai.hypertask.calorie.ui.theme.motionTween
import ai.hypertask.calorie.ui.theme.pressScale
import ai.hypertask.calorie.ui.theme.tabular
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

/**
 * The rolling week from `GET /api/app/days?days=7`, oldest first and ending today. One tap selects
 * a day. The selected pill is filled; the others are not. Today says "Today" to TalkBack, never
 * with a second colour.
 */
@Composable
fun DayStrip(
    days: List<StripDay>,
    selected: LocalDateIso,
    today: LocalDateIso,
    onSelect: (LocalDateIso) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Xs),
    ) {
        days.forEach { day ->
            DayPill(
                day = day,
                isSelected = day.date == selected,
                isToday = day.date == today,
                onClick = { onSelect(day.date) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DayPill(
    day: StripDay,
    isSelected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val fill by animateColorAsState(
        targetValue = if (isSelected) Ink else Color.Transparent,
        animationSpec = motionTween(Motion.Fast),
        label = "pill fill",
    )
    val text by animateColorAsState(
        targetValue = if (isSelected) CardSurface else Ink,
        animationSpec = motionTween(Motion.Fast),
        label = "pill text",
    )
    val description = (if (isToday) "Today, " else "") + weekdayName(day.date) + ", " + statusWords(day.status)
    Column(
        modifier = modifier
            .testTag("day_strip_item_${day.date.value}")
            .pressScale(interaction)
            .height(Dimens.PillHeight)
            .clip(RoundedCornerShape(Dimens.PillRadius))
            .background(fill)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                selected = isSelected
            }
            .padding(horizontal = Dimens.Xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Xs, Alignment.CenterVertically),
    ) {
        Text(
            text = weekdayInitial(day.date),
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) text else InkMuted,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = day.date.dayOfMonth.toString(),
            style = MaterialTheme.typography.titleMedium.tabular(),
            color = text,
            maxLines = 1,
            softWrap = false,
        )
        StatusDot(day.status)
    }
}

@Composable
private fun StatusDot(status: DayStatus) {
    val dot = Modifier.size(Dimens.StatusDot)
    val styled =
        when (status) {
            DayStatus.Empty -> dot.border(Dimens.Hairline, EmptyDot, CircleShape)
            DayStatus.UnderGoal -> dot.background(Accent, CircleShape)
            DayStatus.NearGoal -> dot.border(Dimens.Hairline, Accent, CircleShape)
            DayStatus.OverGoal -> dot.background(OverGoal, CircleShape)
        }
    Box(styled)
}

private fun statusWords(status: DayStatus): String =
    when (status) {
        DayStatus.Empty -> "nothing logged"
        DayStatus.UnderGoal -> "under goal"
        DayStatus.NearGoal -> "at goal"
        DayStatus.OverGoal -> "over goal"
    }
