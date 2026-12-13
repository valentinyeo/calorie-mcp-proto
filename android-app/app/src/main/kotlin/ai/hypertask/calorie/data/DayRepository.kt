package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.DayStatus
import ai.hypertask.calorie.domain.DaySummary
import ai.hypertask.calorie.domain.EntryId
import ai.hypertask.calorie.domain.EntrySource
import ai.hypertask.calorie.domain.Kcal
import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.LocalDateIso
import ai.hypertask.calorie.domain.MacroSummary
import ai.hypertask.calorie.domain.MealRow
import ai.hypertask.calorie.domain.SessionToken
import ai.hypertask.calorie.domain.StripDay
import ai.hypertask.calorie.domain.WeekSummary
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** How many days the strip shows. */
const val STRIP_DAYS = 7

/**
 * The only place that maps Worker DTOs to domain types and owns the session. Every call returns a
 * [Result]; nothing here throws into a composable. A 401 clears the stored session.
 */
class DayRepository(
    private val api: DayApi,
    private val sessions: SessionStore,
) {
    suspend fun hasSession(): Boolean = sessions.read() != null

    suspend fun signIn(email: String, password: String): Result<Unit> =
        api.signIn(email.trim(), password).mapCatching { sessions.write(it) }

    suspend fun completeExternalSignIn(token: SessionToken): Result<Unit> =
        runCatching { sessions.write(token) }

    suspend fun signOut() {
        sessions.clear()
    }

    /** One day, or today when [date] is null. */
    suspend fun day(date: LocalDateIso?): Result<DaySummary> = guard { api.day(date).mapCatching(::toDaySummary) }

    suspend fun week(): Result<WeekSummary> = guard { api.days(STRIP_DAYS).mapCatching(::toWeekSummary) }

    suspend fun add(name: String, kcal: Kcal, portion: String?): Result<Unit> =
        guard { api.addEntry(CreateEntryRequest(name.trim(), kcal.value, portion.cleaned())).map { } }

    suspend fun edit(id: EntryId, name: String, kcal: Kcal, portion: String?): Result<Unit> =
        guard {
            // An empty string clears the portion: the Worker refuses null for portion_text.
            api.updateEntry(id, UpdateEntryRequest(name.trim(), kcal.value, portion.cleaned().orEmpty())).map { }
        }

    suspend fun delete(id: EntryId): Result<Unit> = guard { api.deleteEntry(id).map { } }

    suspend fun restore(id: EntryId): Result<Unit> = guard { api.restoreEntry(id).map { } }

    /** A 401 anywhere means the stored session is dead: drop it so the next launch asks to sign in. */
    private suspend fun <T> guard(call: suspend () -> Result<T>): Result<T> {
        val result = call()
        if (result.exceptionOrNull()?.toLoadFailure() == LoadFailure.SignedOut) sessions.clear()
        return result
    }
}

private fun String?.cleaned(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** HH:mm in the profile timezone, which is the timezone the Worker used to pick the entry's day. */
internal fun clockTime(eatenAt: String, timezone: String): String {
    val zone =
        try {
            ZoneId.of(timezone)
        } catch (ignored: DateTimeException) {
            ZoneId.systemDefault()
        }
    return CLOCK.format(Instant.parse(eatenAt).atZone(zone))
}

internal fun toMealRow(dto: EntryDto, timezone: String): MealRow =
    MealRow(
        id = EntryId(dto.id),
        time = clockTime(dto.eatenAt, timezone),
        name = dto.name,
        kcal = Kcal.of(dto.kcal),
        portion = dto.portionText.cleaned(),
        source = EntrySource.from(dto.source, dto.clientName),
    )

internal fun toDaySummary(dto: DayDto): DaySummary =
    DaySummary(
        date = LocalDateIso.of(dto.date),
        goal = Kcal.of(dto.goalKcal),
        consumed = dto.consumedKcal,
        macros = MacroSummary(proteinG = dto.proteinG, carbsG = dto.carbsG, fatG = dto.fatG),
        timezone = dto.timezone,
        meals = dto.entries.map { toMealRow(it, dto.timezone) },
    )

internal fun toWeekSummary(dto: DaysStripDto): WeekSummary {
    val goal = Kcal.of(dto.goalKcal)
    return WeekSummary(
        goal = goal,
        timezone = dto.timezone,
        days = dto.days.map { day ->
            StripDay(
                date = LocalDateIso.of(day.date),
                consumed = day.consumedKcal,
                entryCount = day.entryCount,
                status = DayStatus.of(goal, day.consumedKcal, day.entryCount),
            )
        },
    )
}
