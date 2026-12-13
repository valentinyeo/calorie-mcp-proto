package ai.hypertask.calorie.domain

/** How long the Worker keeps a deleted entry restorable, and so how long Undo stays on screen. */
public const val UNDO_WINDOW_MILLIS: Long = 30_000

/** The day screen's state machine. Pure: no coroutines, no clock, no Android types. */
public fun reduce(state: DayUiState, event: DayEvent): DayUiState =
    when (event) {
        DayEvent.SessionMissing, DayEvent.SignedOut -> DayUiState.SignedOut()
        DayEvent.SignInStarted -> DayUiState.SignedOut(SignInStatus.Submitting)
        DayEvent.ExternalSignInStarted -> DayUiState.Loading
        is DayEvent.SignInFailed -> DayUiState.SignedOut(SignInStatus.Refused(event.failure))
        DayEvent.LoadStarted -> loadStarted(state)
        is DayEvent.Synced -> synced(state, event)
        is DayEvent.DaySelected -> state.whenReady { it.copy(selected = event.date, refreshing = true) }
        is DayEvent.LoadFailed -> loadFailed(state, event.failure)
        is DayEvent.SheetChanged -> state.whenReady { it.copy(sheet = event.sheet) }
        is DayEvent.DeleteRequested -> state.whenReady { deleteRequested(it, event.id) }
        is DayEvent.UndoOffered -> state.whenReady { it.copy(pendingUndo = event.undo) }
        DayEvent.UndoCleared -> state.whenReady { it.copy(pendingUndo = null) }
        DayEvent.NoticeDismissed -> state.whenReady { it.copy(notice = null) }
    }

private inline fun DayUiState.whenReady(update: (DayUiState.Ready) -> DayUiState): DayUiState =
    if (this is DayUiState.Ready) update(this) else this

private fun loadStarted(state: DayUiState): DayUiState =
    if (state is DayUiState.Ready) state.copy(refreshing = true) else DayUiState.Loading

private fun synced(state: DayUiState, event: DayEvent.Synced): DayUiState =
    if (state is DayUiState.Ready) {
        state.copy(selected = event.day.date, day = event.day, week = event.week, refreshing = false)
    } else {
        DayUiState.Ready(selected = event.day.date, day = event.day, week = event.week)
    }

private fun loadFailed(state: DayUiState, failure: LoadFailure): DayUiState =
    when {
        failure == LoadFailure.SignedOut -> DayUiState.SignedOut()
        state is DayUiState.Ready -> state.copy(selected = state.day.date, refreshing = false, notice = failure)
        else -> DayUiState.Failed(failure)
    }

private fun deleteRequested(state: DayUiState.Ready, id: EntryId): DayUiState =
    state.copy(
        day = state.day.copy(meals = state.day.meals.filterNot { it.id == id }),
        sheet = SheetState.Closed,
        refreshing = true,
    )
