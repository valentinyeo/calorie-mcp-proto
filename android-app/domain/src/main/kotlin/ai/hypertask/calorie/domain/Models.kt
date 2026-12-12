package ai.hypertask.calorie.domain

/** One row of the meal ledger, in the order the Worker returned it (newest first). */
public data class MealRow(
    public val id: EntryId,
    /** HH:mm in the profile timezone, the same timezone the Worker used for the entry's day. */
    public val time: String,
    public val name: String,
    public val kcal: Kcal,
    public val portion: String?,
    public val source: EntrySource,
)

/** Grams eaten that day, already rounded by the Worker. The app never rounds them again. */
public data class MacroSummary(
    public val proteinG: Double,
    public val carbsG: Double,
    public val fatG: Double,
)

/** How far over the goal still counts as on target in the day strip: 5 percent. */
public const val NEAR_GOAL_PERCENT: Int = 5

/** The day strip's status dot. */
public enum class DayStatus {
    /** Nothing logged. */
    Empty,

    /** Eaten, and under the goal. */
    UnderGoal,

    /** At the goal or at most 5 percent over it. */
    NearGoal,

    /** More than 5 percent over the goal. */
    OverGoal,
    ;

    public companion object {
        public fun of(goal: Kcal, consumed: Int, entryCount: Int): DayStatus {
            val nearLimit = goal.value + goal.value * NEAR_GOAL_PERCENT / PERCENT
            return when {
                entryCount == 0 -> Empty
                consumed < goal.value -> UnderGoal
                consumed <= nearLimit -> NearGoal
                else -> OverGoal
            }
        }

        private const val PERCENT = 100
    }
}

/** One pill in the 7-day strip. */
public data class StripDay(
    public val date: LocalDateIso,
    public val consumed: Int,
    public val entryCount: Int,
    public val status: DayStatus,
)

/** The hero's goal line: calories left, or calories over. One of, never a pair of booleans. */
public sealed interface DayHero {
    public data class Remaining(public val left: Kcal) : DayHero

    public data class Over(public val overshoot: Kcal) : DayHero

    public companion object {
        public fun of(goal: Kcal, consumed: Int): DayHero {
            val remaining = goal.value - consumed
            return if (remaining >= 0) {
                Remaining(Kcal.of(remaining))
            } else {
                // A day more than 20,000 kcal over shows 20,000 over; the eaten total is never clamped.
                Over(Kcal.saturating(-remaining))
            }
        }
    }
}

/** One day as the Worker reports it. */
public data class DaySummary(
    public val date: LocalDateIso,
    public val goal: Kcal,
    public val consumed: Int,
    public val macros: MacroSummary,
    public val timezone: String,
    public val meals: List<MealRow>,
) {
    init {
        require(consumed >= 0) { "consumed kcal must not be negative: $consumed" }
    }

    public val hero: DayHero get() = DayHero.of(goal, consumed)
}

/** The rolling week the strip shows, oldest first, ending today in the profile timezone. */
public data class WeekSummary(
    public val goal: Kcal,
    public val timezone: String,
    public val days: List<StripDay>,
) {
    init {
        require(days.isNotEmpty()) { "a week summary has at least one day" }
    }

    /** Today, as the Worker sees it: the last day it returned. */
    public val today: LocalDateIso get() = days.last().date
}

/** A deleted entry the user can still bring back. The Worker restores it for 30 seconds. */
public data class PendingUndo(
    public val id: EntryId,
    public val name: String,
)

/** The add and edit sheet. */
public sealed interface SheetState {
    public data object Closed : SheetState

    public data object Add : SheetState

    public data class Edit(public val entry: MealRow) : SheetState
}

/** Why a load or a change did not go through. Each case has one message in the UI. */
public sealed interface LoadFailure {
    /** The session is missing or expired: 401. */
    public data object SignedOut : LoadFailure

    /** Sign-in was refused: wrong email or password. */
    public data object BadCredentials : LoadFailure

    /** No answer from the Worker: offline, timeout, DNS. */
    public data object Network : LoadFailure

    /** The Worker answered something the app cannot read. */
    public data object BadResponse : LoadFailure

    /** The Worker failed: 5xx. */
    public data object Server : LoadFailure

    /** The Worker refused the request and said why: 400, 403, 404. */
    public data class Rejected(public val message: String) : LoadFailure
}
