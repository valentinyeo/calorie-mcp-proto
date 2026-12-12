package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.EntryId
import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.LocalDateIso
import ai.hypertask.calorie.domain.SessionToken

/**
 * The Worker's app API, one function per route. Every call answers with a [Result]; a failure
 * carries a [DayApiException] whose [DayApiException.failure] says what went wrong.
 */
interface DayApi {
    /** `POST /sign-in/email`. The session is the `set-auth-token` response header. */
    suspend fun signIn(email: String, password: String): Result<SessionToken>

    /** `GET /api/app/day?date=`. A null date reads today in the profile timezone. */
    suspend fun day(date: LocalDateIso?): Result<DayDto>

    /** `GET /api/app/days?days=`. */
    suspend fun days(count: Int): Result<DaysStripDto>

    /** `POST /api/app/entries`. */
    suspend fun addEntry(request: CreateEntryRequest): Result<EntryMutationDto>

    /** `PATCH /api/app/entries/{id}`. */
    suspend fun updateEntry(id: EntryId, request: UpdateEntryRequest): Result<EntryMutationDto>

    /** `DELETE /api/app/entries/{id}`. */
    suspend fun deleteEntry(id: EntryId): Result<EntryMutationDto>

    /** `POST /api/app/entries/{id}/restore`, inside the Worker's 30 second window. */
    suspend fun restoreEntry(id: EntryId): Result<EntryMutationDto>
}

/** The one exception type a [DayApi] or [DayRepository] result fails with. */
class DayApiException(
    val failure: LoadFailure,
    cause: Throwable? = null,
) : Exception(failure.toString(), cause)

/** The [LoadFailure] inside a failed result, or [LoadFailure.BadResponse] for anything else. */
fun Throwable.toLoadFailure(): LoadFailure = (this as? DayApiException)?.failure ?: LoadFailure.BadResponse
