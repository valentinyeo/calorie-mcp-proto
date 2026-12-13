package ai.hypertask.calorie.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DayReducerTest {
    private val today = LocalDateIso.of("2026-12-12")
    private val yesterday = LocalDateIso.of("2026-12-11")
    private val goal = Kcal.of(2_000)

    private val porridge = meal(id = 1, name = "Porridge with banana", kcal = 310, source = EntrySource.Claude)
    private val toast = meal(id = 2, name = "Toast, wholemeal", kcal = 90, source = EntrySource.Manual)

    private val todaySummary = day(today, consumed = 400, meals = listOf(toast, porridge))
    private val yesterdaySummary = day(yesterday, consumed = 650, meals = listOf(meal(3, "Pasta bake", 650)))
    private val week =
        WeekSummary(
            goal = goal,
            timezone = "Europe/London",
            days =
            listOf(
                StripDay(yesterday, consumed = 650, entryCount = 1, status = DayStatus.UnderGoal),
                StripDay(today, consumed = 400, entryCount = 2, status = DayStatus.UnderGoal),
            ),
        )
    private val ready = DayUiState.Ready(selected = today, day = todaySummary, week = week)

    @Test
    fun `no stored session shows the sign-in form`() {
        assertEquals(DayUiState.SignedOut(), reduce(DayUiState.Loading, DayEvent.SessionMissing))
    }

    @Test
    fun `sign-in moves from idle to submitting to refused and back to submitting`() {
        val submitting = reduce(DayUiState.SignedOut(), DayEvent.SignInStarted)
        assertEquals(DayUiState.SignedOut(SignInStatus.Submitting), submitting)

        val refused = reduce(submitting, DayEvent.SignInFailed(LoadFailure.BadCredentials))
        assertEquals(DayUiState.SignedOut(SignInStatus.Refused(LoadFailure.BadCredentials)), refused)

        assertEquals(DayUiState.SignedOut(SignInStatus.Submitting), reduce(refused, DayEvent.SignInStarted))
    }

    @Test
    fun `a successful sign-in loads and then shows today`() {
        val loading = reduce(DayUiState.SignedOut(SignInStatus.Submitting), DayEvent.LoadStarted)
        assertEquals(DayUiState.Loading, loading)

        val shown = reduce(loading, DayEvent.Synced(todaySummary, week))
        assertEquals(ready, shown)
    }

    @Test
    fun `external sign-in moves to loading and replaces stale screen state before showing today`() {
        val intent = DayIntent.CompleteExternalSignIn(SessionToken("secret-token"))
        assertFalse(intent.toString().contains("secret-token"))

        assertEquals(DayUiState.Loading, reduce(DayUiState.SignedOut(), DayEvent.ExternalSignInStarted))

        val withSheet = reduce(ready, DayEvent.SheetChanged(SheetState.Add))
        val loading = reduce(withSheet, DayEvent.ExternalSignInStarted)
        assertEquals(DayUiState.Loading, loading)

        val shown = reduce(loading, DayEvent.Synced(todaySummary, week))
        assertEquals(ready, shown)
    }

    @Test
    fun `selecting a day marks it selected and refreshing until it arrives`() {
        val selecting = reduce(ready, DayEvent.DaySelected(yesterday)) as DayUiState.Ready
        assertEquals(yesterday, selecting.selected)
        assertTrue(selecting.refreshing)
        assertEquals(today, selecting.day.date)

        val shown = reduce(selecting, DayEvent.Synced(yesterdaySummary, week)) as DayUiState.Ready
        assertEquals(yesterday, shown.selected)
        assertEquals(650, shown.day.consumed)
        assertEquals(false, shown.refreshing)
    }

    @Test
    fun `a failed day switch stays on the day that is shown and says why`() {
        val selecting = reduce(ready, DayEvent.DaySelected(yesterday))
        val failed = reduce(selecting, DayEvent.LoadFailed(LoadFailure.Network)) as DayUiState.Ready

        assertEquals(today, failed.selected)
        assertEquals(LoadFailure.Network, failed.notice)
        assertEquals(false, failed.refreshing)
        assertNull((reduce(failed, DayEvent.NoticeDismissed) as DayUiState.Ready).notice)
    }

    @Test
    fun `the add sheet opens, saves and closes with the new total`() {
        val open = reduce(ready, DayEvent.SheetChanged(SheetState.Add)) as DayUiState.Ready
        assertEquals(SheetState.Add, open.sheet)

        val saving = reduce(open, DayEvent.LoadStarted) as DayUiState.Ready
        assertTrue(saving.refreshing)
        assertEquals(SheetState.Add, saving.sheet)

        val closed = reduce(saving, DayEvent.SheetChanged(SheetState.Closed))
        val added = day(today, consumed = 490, meals = listOf(meal(4, "Apple", 90), toast, porridge))
        val synced = reduce(closed, DayEvent.Synced(added, week)) as DayUiState.Ready

        assertEquals(SheetState.Closed, synced.sheet)
        assertEquals(490, synced.day.consumed)
        assertEquals(3, synced.day.meals.size)
    }

    @Test
    fun `a refused save keeps the sheet open and shows the reason`() {
        val saving = reduce(reduce(ready, DayEvent.SheetChanged(SheetState.Edit(toast))), DayEvent.LoadStarted)
        val refused = LoadFailure.Rejected("Check the food name, calories and portion.")
        val failed = reduce(saving, DayEvent.LoadFailed(refused)) as DayUiState.Ready

        assertEquals(SheetState.Edit(toast), failed.sheet)
        assertEquals(refused, failed.notice)
    }

    @Test
    fun `delete removes the row at once, closes the sheet and offers undo`() {
        val editing = reduce(ready, DayEvent.SheetChanged(SheetState.Edit(toast)))
        val deleting = reduce(editing, DayEvent.DeleteRequested(toast.id)) as DayUiState.Ready

        assertEquals(listOf(porridge), deleting.day.meals)
        assertEquals(SheetState.Closed, deleting.sheet)
        assertTrue(deleting.refreshing)

        val offered = reduce(deleting, DayEvent.UndoOffered(PendingUndo(toast.id, toast.name))) as DayUiState.Ready
        assertEquals(PendingUndo(toast.id, toast.name), offered.pendingUndo)
    }

    @Test
    fun `undo clears the offer and the restored row comes back with the sync`() {
        val offered =
            reduce(
                reduce(ready, DayEvent.DeleteRequested(toast.id)),
                DayEvent.UndoOffered(PendingUndo(toast.id, toast.name)),
            )
        val cleared = reduce(offered, DayEvent.UndoCleared) as DayUiState.Ready
        assertNull(cleared.pendingUndo)

        val restored = reduce(cleared, DayEvent.Synced(todaySummary, week)) as DayUiState.Ready
        assertEquals(listOf(toast, porridge), restored.day.meals)
    }

    @Test
    fun `a sync keeps an undo that is still on offer`() {
        val offered =
            reduce(
                reduce(ready, DayEvent.DeleteRequested(toast.id)),
                DayEvent.UndoOffered(PendingUndo(toast.id, toast.name)),
            )
        val synced = reduce(offered, DayEvent.Synced(day(today, 310, listOf(porridge)), week)) as DayUiState.Ready

        assertEquals(PendingUndo(toast.id, toast.name), synced.pendingUndo)
    }

    @Test
    fun `the hero says left under the goal and over above it, never a negative number`() {
        assertEquals(DayHero.Remaining(Kcal.of(1_600)), day(today, 400, emptyList()).hero)
        assertEquals(DayHero.Remaining(Kcal.of(0)), day(today, 2_000, emptyList()).hero)
        assertEquals(DayHero.Over(Kcal.of(120)), day(today, 2_120, emptyList()).hero)
        assertEquals(DayHero.Over(Kcal.of(Kcal.MAX)), day(today, 30_000, emptyList()).hero)
    }

    @Test
    fun `the strip dot follows the goal with five percent of slack`() {
        assertEquals(DayStatus.Empty, DayStatus.of(goal, consumed = 0, entryCount = 0))
        assertEquals(DayStatus.UnderGoal, DayStatus.of(goal, consumed = 1_999, entryCount = 3))
        assertEquals(DayStatus.NearGoal, DayStatus.of(goal, consumed = 2_000, entryCount = 3))
        assertEquals(DayStatus.NearGoal, DayStatus.of(goal, consumed = 2_100, entryCount = 3))
        assertEquals(DayStatus.OverGoal, DayStatus.of(goal, consumed = 2_101, entryCount = 3))
    }

    @Test
    fun `an expired session from any screen goes back to sign-in`() {
        assertEquals(DayUiState.SignedOut(), reduce(ready, DayEvent.LoadFailed(LoadFailure.SignedOut)))
        assertEquals(DayUiState.SignedOut(), reduce(DayUiState.Loading, DayEvent.LoadFailed(LoadFailure.SignedOut)))
    }

    @Test
    fun `a failed first load shows the failure and a retry recovers`() {
        val failed = reduce(DayUiState.Loading, DayEvent.LoadFailed(LoadFailure.Server))
        assertEquals(DayUiState.Failed(LoadFailure.Server), failed)

        val retrying = reduce(failed, DayEvent.LoadStarted)
        assertEquals(DayUiState.Loading, retrying)
        assertEquals(ready, reduce(retrying, DayEvent.Synced(todaySummary, week)))
    }

    @Test
    fun `sign out from the day screen returns to an empty sign-in form`() {
        assertEquals(DayUiState.SignedOut(), reduce(ready, DayEvent.SignedOut))
    }

    @Test
    fun `screen-only events leave states without a day untouched`() {
        val untouched =
            listOf(
                DayEvent.DaySelected(yesterday),
                DayEvent.SheetChanged(SheetState.Add),
                DayEvent.DeleteRequested(toast.id),
                DayEvent.UndoOffered(PendingUndo(toast.id, toast.name)),
                DayEvent.UndoCleared,
                DayEvent.NoticeDismissed,
            )
        val states = listOf(DayUiState.Loading, DayUiState.SignedOut(), DayUiState.Failed(LoadFailure.Network))

        states.forEach { state ->
            untouched.forEach { event -> assertSame("$event on $state", state, reduce(state, event)) }
        }
    }

    private fun meal(
        id: Long,
        name: String,
        kcal: Int,
        source: EntrySource = EntrySource.Manual,
    ): MealRow = MealRow(EntryId(id), "12:00", name, Kcal.of(kcal), portion = null, source = source)

    private fun day(
        date: LocalDateIso,
        consumed: Int,
        meals: List<MealRow>,
    ): DaySummary = DaySummary(date, goal, consumed, MacroSummary(0.0, 0.0, 0.0), "Europe/London", meals)
}
