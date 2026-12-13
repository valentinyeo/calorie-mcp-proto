package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.data.DayRepository
import ai.hypertask.calorie.data.toLoadFailure
import ai.hypertask.calorie.domain.DayEvent
import ai.hypertask.calorie.domain.DayIntent
import ai.hypertask.calorie.domain.DayUiState
import ai.hypertask.calorie.domain.LocalDateIso
import ai.hypertask.calorie.domain.MealRow
import ai.hypertask.calorie.domain.PendingUndo
import ai.hypertask.calorie.domain.SessionToken
import ai.hypertask.calorie.domain.SheetState
import ai.hypertask.calorie.domain.SignInStatus
import ai.hypertask.calorie.domain.UNDO_WINDOW_MILLIS
import ai.hypertask.calorie.domain.reduce
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * MVI: the screen sends a [DayIntent], this class talks to the Worker through [DayRepository], and
 * every outcome goes through the pure [reduce] as a [DayEvent]. Nothing else writes the state.
 */
class DayViewModel(
    private val repository: DayRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow<DayUiState>(DayUiState.Loading)
    val state: StateFlow<DayUiState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var undoJob: Job? = null

    init {
        loadJob =
            viewModelScope.launch {
                if (repository.hasSession()) sync(date = null) else emit(DayEvent.SessionMissing)
            }
    }

    fun onIntent(intent: DayIntent) {
        when (intent) {
            is DayIntent.SignIn -> signIn(intent.email, intent.password)
            is DayIntent.CompleteExternalSignIn -> completeExternalSignIn(intent.token)
            DayIntent.SignOut -> signOut()
            is DayIntent.SelectDay -> load(intent.date, DayEvent.DaySelected(intent.date))
            DayIntent.Refresh -> load(selectedDay(), DayEvent.LoadStarted)
            DayIntent.OpenAdd -> emit(DayEvent.SheetChanged(SheetState.Add))
            is DayIntent.OpenEdit -> emit(DayEvent.SheetChanged(SheetState.Edit(intent.entry)))
            DayIntent.CloseSheet -> emit(DayEvent.SheetChanged(SheetState.Closed))
            is DayIntent.AddEntry -> save(showDay = null) { repository.add(intent.name, intent.kcal, intent.portion) }
            is DayIntent.EditEntry ->
                save(showDay = selectedDay()) { repository.edit(intent.id, intent.name, intent.kcal, intent.portion) }
            is DayIntent.DeleteEntry -> delete(intent.entry)
            DayIntent.UndoDelete -> undo()
            DayIntent.DismissNotice -> emit(DayEvent.NoticeDismissed)
        }
    }

    private fun emit(event: DayEvent) {
        mutableState.update { reduce(it, event) }
    }

    private fun selectedDay(): LocalDateIso? = (state.value as? DayUiState.Ready)?.selected

    private fun signIn(email: String, password: String) {
        if (state.value == DayUiState.SignedOut(SignInStatus.Submitting)) return
        emit(DayEvent.SignInStarted)
        loadJob?.cancel()
        loadJob =
            viewModelScope.launch {
                repository
                    .signIn(email, password)
                    .onSuccess {
                        emit(DayEvent.LoadStarted)
                        sync(date = null)
                    }.onFailure { emit(DayEvent.SignInFailed(it.toLoadFailure())) }
            }
    }

    private fun completeExternalSignIn(token: SessionToken) {
        loadJob?.cancel()
        undoJob?.cancel()
        emit(DayEvent.ExternalSignInStarted)
        loadJob =
            viewModelScope.launch {
                repository
                    .completeExternalSignIn(token)
                    .onSuccess { sync(date = null) }
                    .onFailure { emit(DayEvent.SignInFailed(it.toLoadFailure())) }
            }
    }

    private fun signOut() {
        loadJob?.cancel()
        undoJob?.cancel()
        viewModelScope.launch {
            repository.signOut()
            emit(DayEvent.SignedOut)
        }
    }

    /** Shows [date] (today when null) after [first] marks the screen busy. A newer load cancels this one. */
    private fun load(date: LocalDateIso?, first: DayEvent) {
        loadJob?.cancel()
        emit(first)
        loadJob = viewModelScope.launch { sync(date) }
    }

    /** The day and the strip in parallel; one failure fails the pair, so the two never disagree. */
    private suspend fun sync(date: LocalDateIso?) {
        val (dayResult, weekResult) =
            coroutineScope {
                val dayCall = async { repository.day(date) }
                val weekCall = async { repository.week() }
                dayCall.await() to weekCall.await()
            }
        val event: DayEvent =
            runCatching { DayEvent.Synced(dayResult.getOrThrow(), weekResult.getOrThrow()) }
                .getOrElse { DayEvent.LoadFailed(it.toLoadFailure()) }
        emit(event)
    }

    private fun save(
        showDay: LocalDateIso?,
        call: suspend () -> Result<Unit>,
    ) {
        if ((state.value as? DayUiState.Ready)?.refreshing != false) return
        loadJob?.cancel()
        emit(DayEvent.LoadStarted)
        loadJob =
            viewModelScope.launch {
                call()
                    .onSuccess {
                        emit(DayEvent.SheetChanged(SheetState.Closed))
                        sync(showDay)
                    }.onFailure { emit(DayEvent.LoadFailed(it.toLoadFailure())) }
            }
    }

    private fun delete(entry: MealRow) {
        val ready = state.value as? DayUiState.Ready
        if (ready == null || ready.day.meals.none { it.id == entry.id }) return
        emit(DayEvent.DeleteRequested(entry.id))
        loadJob?.cancel()
        loadJob =
            viewModelScope.launch {
                repository
                    .delete(entry.id)
                    .onSuccess { offerUndo(PendingUndo(entry.id, entry.name)) }
                    .onFailure { emit(DayEvent.LoadFailed(it.toLoadFailure())) }
                sync(ready.selected)
            }
    }

    private fun offerUndo(undo: PendingUndo) {
        emit(DayEvent.UndoOffered(undo))
        undoJob?.cancel()
        undoJob =
            viewModelScope.launch {
                delay(UNDO_WINDOW_MILLIS)
                emit(DayEvent.UndoCleared)
            }
    }

    private fun undo() {
        val ready = state.value as? DayUiState.Ready ?: return
        val pending = ready.pendingUndo ?: return
        undoJob?.cancel()
        loadJob?.cancel()
        emit(DayEvent.UndoCleared)
        emit(DayEvent.LoadStarted)
        loadJob =
            viewModelScope.launch {
                repository.restore(pending.id).onFailure { emit(DayEvent.LoadFailed(it.toLoadFailure())) }
                sync(ready.selected)
            }
    }

    companion object {
        fun factory(repository: DayRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { DayViewModel(repository) }
            }
    }
}
