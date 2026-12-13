package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.DayHero
import ai.hypertask.calorie.domain.DayStatus
import ai.hypertask.calorie.domain.EntryId
import ai.hypertask.calorie.domain.EntrySource
import ai.hypertask.calorie.domain.Kcal
import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.LocalDateIso
import ai.hypertask.calorie.domain.SessionToken
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayRepositoryTest {
    private val sessions = InMemorySessionStore(SessionToken("stored-session"))
    private val api = FakeDayApi()
    private val repository = DayRepository(api, sessions)

    @Test
    fun `a day maps to the domain with times in the profile timezone`() =
        runTest {
            val day = repository.day(LocalDateIso.of("2026-12-12")).getOrThrow()

            assertEquals(LocalDateIso.of("2026-12-12"), day.date)
            assertEquals(Kcal.of(2_000), day.goal)
            assertEquals(730, day.consumed)
            assertEquals(DayHero.Remaining(Kcal.of(1_270)), day.hero)
            assertEquals(41.5, day.macros.proteinG, 0.0)
            assertEquals(listOf("12:41", "07:40"), day.meals.map { it.time })
            assertEquals(listOf(EntrySource.Claude, EntrySource.Manual), day.meals.map { it.source })
            assertEquals("1 bowl", day.meals.first().portion)
            assertNull(day.meals.last().portion)
            assertEquals(LocalDateIso.of("2026-12-12"), api.lastDate)
        }

    @Test
    fun `an entry's time follows the profile timezone, not the phone's`() {
        assertEquals("12:41", clockTime("2026-12-12T12:41:00.000Z", "Europe/London"))
        assertEquals("07:41", clockTime("2026-12-12T12:41:00.000Z", "America/New_York"))
        assertEquals("02:41", clockTime("2026-12-12T12:41:00.000Z", "Pacific/Kiritimati"))
    }

    @Test
    fun `the week maps each day to its strip status`() =
        runTest {
            val week = repository.week().getOrThrow()

            assertEquals(STRIP_DAYS, api.lastCount)
            assertEquals(LocalDateIso.of("2026-12-12"), week.today)
            assertEquals(
                listOf(
                    DayStatus.Empty,
                    DayStatus.UnderGoal,
                    DayStatus.NearGoal,
                    DayStatus.OverGoal,
                    DayStatus.UnderGoal,
                    DayStatus.UnderGoal,
                    DayStatus.UnderGoal,
                ),
                week.days.map { it.status },
            )
        }

    @Test
    fun `sign-in stores the session and sign-out forgets it`() =
        runTest {
            val fresh = DayRepository(api, InMemorySessionStore())
            assertEquals(false, fresh.hasSession())

            fresh.signIn("  a@example.com ", "pw").getOrThrow()
            assertTrue(fresh.hasSession())
            assertEquals("a@example.com", api.lastEmail)

            fresh.signOut()
            assertEquals(false, fresh.hasSession())
        }

    @Test
    fun `external sign-in persists the session token for subsequent day reads`() =
        runTest {
            val store = InMemorySessionStore()
            val fresh = DayRepository(api, store)
            assertEquals(false, fresh.hasSession())

            val token = SessionToken("google-session")
            fresh.completeExternalSignIn(token).getOrThrow()

            assertTrue(fresh.hasSession())
            assertEquals(token, store.read())
            assertEquals(LocalDateIso.of("2026-12-12"), fresh.day(null).getOrThrow().date)
        }

    @Test
    fun `a 401 drops the stored session`() =
        runTest {
            api.failWith = LoadFailure.SignedOut

            val result = repository.day(null)

            assertEquals(LoadFailure.SignedOut, result.exceptionOrNull()?.toLoadFailure())
            assertNull(sessions.read())
        }

    @Test
    fun `other failures keep the session`() =
        runTest {
            api.failWith = LoadFailure.Network

            assertEquals(LoadFailure.Network, repository.week().exceptionOrNull()?.toLoadFailure())
            assertEquals(SessionToken("stored-session"), sessions.read())
        }

    @Test
    fun `writes trim the name, drop a blank portion on add and clear it with an empty string on edit`() =
        runTest {
            repository.add("  Toast, wholemeal ", Kcal.of(90), "   ").getOrThrow()
            assertEquals(CreateEntryRequest("Toast, wholemeal", 90, null), api.lastCreate)

            repository.edit(EntryId(9), "Toast", Kcal.of(100), null).getOrThrow()
            assertEquals(UpdateEntryRequest("Toast", 100, ""), api.lastUpdate)

            repository.delete(EntryId(9)).getOrThrow()
            repository.restore(EntryId(9)).getOrThrow()
            assertEquals(listOf("delete 9", "restore 9"), api.writes)
        }

    @Test
    fun `a payload the domain cannot hold is a bad response, not a crash`() =
        runTest {
            api.dayBody = WorkerPayloads.EMPTY_DAY.replace("\"date\":\"2026-12-11\"", "\"date\":\"2026-02-30\"")

            assertEquals(LoadFailure.BadResponse, repository.day(null).exceptionOrNull()?.toLoadFailure())
        }
}

/** A [DayApi] that answers with the Worker's own payloads and records what it was asked. */
private class FakeDayApi : DayApi {
    var failWith: LoadFailure? = null
    var dayBody: String = WorkerPayloads.DAY
    var lastDate: LocalDateIso? = null
    var lastCount: Int? = null
    var lastEmail: String? = null
    var lastCreate: CreateEntryRequest? = null
    var lastUpdate: UpdateEntryRequest? = null
    val writes = mutableListOf<String>()

    private fun <T> answer(value: () -> T): Result<T> =
        failWith?.let { Result.failure(DayApiException(it)) } ?: Result.success(value())

    private fun mutation(): EntryMutationDto =
        workerJson.decodeFromString(EntryMutationDto.serializer(), WorkerPayloads.MUTATION)

    override suspend fun signIn(email: String, password: String): Result<SessionToken> =
        answer {
            lastEmail = email
            SessionToken("fresh-session")
        }

    override suspend fun day(date: LocalDateIso?): Result<DayDto> =
        answer {
            lastDate = date
            workerJson.decodeFromString(DayDtoEnvelope.serializer(), dayBody).day
        }

    override suspend fun days(count: Int): Result<DaysStripDto> =
        answer {
            lastCount = count
            workerJson.decodeFromString(DaysStripDto.serializer(), WorkerPayloads.DAYS)
        }

    override suspend fun addEntry(request: CreateEntryRequest): Result<EntryMutationDto> =
        answer {
            lastCreate = request
            mutation()
        }

    override suspend fun updateEntry(id: EntryId, request: UpdateEntryRequest): Result<EntryMutationDto> =
        answer {
            lastUpdate = request
            mutation()
        }

    override suspend fun deleteEntry(id: EntryId): Result<EntryMutationDto> =
        answer {
            writes += "delete ${id.value}"
            mutation()
        }

    override suspend fun restoreEntry(id: EntryId): Result<EntryMutationDto> =
        answer {
            writes += "restore ${id.value}"
            mutation()
        }
}
