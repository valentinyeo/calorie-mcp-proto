package ai.hypertask.calorie.domain

/** The sign-in form: idle, waiting on the Worker, or refused with a reason. */
public sealed interface SignInStatus {
    public data object Idle : SignInStatus

    public data object Submitting : SignInStatus

    public data class Refused(public val failure: LoadFailure) : SignInStatus
}

/** Everything the day screen can show. One of these at a time, never a loading flag next to an error. */
public sealed interface DayUiState {
    public data class SignedOut(public val status: SignInStatus = SignInStatus.Idle) : DayUiState

    public data object Loading : DayUiState

    public data class Ready(
        public val selected: LocalDateIso,
        public val day: DaySummary,
        public val week: WeekSummary,
        public val sheet: SheetState = SheetState.Closed,
        public val pendingUndo: PendingUndo? = null,
        public val refreshing: Boolean = false,
        public val notice: LoadFailure? = null,
    ) : DayUiState {
        public val hero: DayHero get() = day.hero
    }

    public data class Failed(public val reason: LoadFailure) : DayUiState
}

/** What the person asked for. The view model turns each intent into Worker calls and events. */
public sealed interface DayIntent {
    public data class SignIn(public val email: String, public val password: String) : DayIntent {
        override fun toString(): String = "SignIn(email=$email, password=***)"
    }

    public data class CompleteExternalSignIn(public val token: SessionToken) : DayIntent

    public data object SignOut : DayIntent

    public data class SelectDay(public val date: LocalDateIso) : DayIntent

    public data object Refresh : DayIntent

    public data object OpenAdd : DayIntent

    public data class OpenEdit(public val entry: MealRow) : DayIntent

    public data object CloseSheet : DayIntent

    public data class AddEntry(
        public val name: String,
        public val kcal: Kcal,
        public val portion: String?,
    ) : DayIntent

    public data class EditEntry(
        public val id: EntryId,
        public val name: String,
        public val kcal: Kcal,
        public val portion: String?,
    ) : DayIntent

    public data class DeleteEntry(public val entry: MealRow) : DayIntent

    public data object UndoDelete : DayIntent

    public data object DismissNotice : DayIntent
}

/** What happened. [reduce] is the only function that turns an event into the next state. */
public sealed interface DayEvent {
    /** No stored session at start. */
    public data object SessionMissing : DayEvent

    public data object SignInStarted : DayEvent

    public data object ExternalSignInStarted : DayEvent

    public data class SignInFailed(public val failure: LoadFailure) : DayEvent

    /** A load or a change went to the Worker. */
    public data object LoadStarted : DayEvent

    /** The Worker answered with the selected day and the week around it. */
    public data class Synced(public val day: DaySummary, public val week: WeekSummary) : DayEvent

    public data class DaySelected(public val date: LocalDateIso) : DayEvent

    public data class LoadFailed(public val failure: LoadFailure) : DayEvent

    public data class SheetChanged(public val sheet: SheetState) : DayEvent

    /** The row leaves the ledger at once; the totals follow when the Worker confirms. */
    public data class DeleteRequested(public val id: EntryId) : DayEvent

    public data class UndoOffered(public val undo: PendingUndo) : DayEvent

    public data object UndoCleared : DayEvent

    public data object NoticeDismissed : DayEvent

    public data object SignedOut : DayEvent
}
