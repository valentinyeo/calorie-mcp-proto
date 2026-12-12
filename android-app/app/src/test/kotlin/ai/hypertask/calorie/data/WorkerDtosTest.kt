package ai.hypertask.calorie.data

import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkerDtosTest {
    @Test
    fun `GET day parses every field the Worker sends`() {
        val day = workerJson.decodeFromString(DayDtoEnvelope.serializer(), WorkerPayloads.DAY).day

        assertEquals("2026-12-12", day.date)
        assertEquals(2000, day.goalKcal)
        assertEquals(730, day.consumedKcal)
        assertEquals(1270, day.remainingKcal)
        assertEquals(41.5, day.proteinG, 0.0)
        assertEquals(92.0, day.carbsG, 0.0)
        assertEquals("Europe/London", day.timezone)
        assertEquals(listOf(7L, 3L), day.entries.map { it.id })

        val salad = day.entries.first()
        assertEquals("2026-12-12T12:41:00.000Z", salad.eatenAt)
        assertEquals("2026-12-12", salad.localDate)
        assertEquals("1 bowl", salad.portionText)
        assertEquals("mcp", salad.source)
        assertEquals("Claude", salad.clientName)

        val porridge = day.entries.last()
        assertNull(porridge.proteinG)
        assertNull(porridge.portionText)
    }

    @Test
    fun `GET day for an empty day parses whole-number macros`() {
        val day = workerJson.decodeFromString(DayDtoEnvelope.serializer(), WorkerPayloads.EMPTY_DAY).day

        assertEquals(0, day.consumedKcal)
        assertEquals(0.0, day.fatG, 0.0)
        assertEquals(emptyList<EntryDto>(), day.entries)
    }

    @Test
    fun `GET days parses seven rows oldest first with negative remaining on an over day`() {
        val week = workerJson.decodeFromString(DaysStripDto.serializer(), WorkerPayloads.DAYS)

        assertEquals(7, week.days.size)
        assertEquals("2026-12-06", week.days.first().date)
        assertEquals("2026-12-12", week.days.last().date)
        assertEquals(-400, week.days[3].remainingKcal)
        assertEquals(0, week.days.first().entryCount)
    }

    @Test
    fun `a mutation reply carries today and the touched entry`() {
        val reply = workerJson.decodeFromString(EntryMutationDto.serializer(), WorkerPayloads.MUTATION)

        assertEquals(820, reply.day.consumedKcal)
        assertEquals(9L, reply.entry.id)
        assertEquals("Toast, wholemeal", reply.entry.name)
    }

    @Test
    fun `a field the app does not know is refused, not ignored`() {
        val skewed = WorkerPayloads.EMPTY_DAY.replace("\"timezone\"", "\"streak\":3,\"timezone\"")

        assertThrows(SerializationException::class.java) {
            workerJson.decodeFromString(DayDtoEnvelope.serializer(), skewed)
        }
    }

    @Test
    fun `a missing required field is refused`() {
        val broken = WorkerPayloads.EMPTY_DAY.replace("\"goal_kcal\":2000,", "")

        assertThrows(SerializationException::class.java) {
            workerJson.decodeFromString(DayDtoEnvelope.serializer(), broken)
        }
    }

    @Test
    fun `requests send only the fields the Worker's strict schema accepts`() {
        assertEquals(
            """{"name":"Toast","kcal":90}""",
            workerJson.encodeToString(CreateEntryRequest.serializer(), CreateEntryRequest("Toast", 90)),
        )
        assertEquals(
            """{"name":"Toast","kcal":90,"portion_text":"1 slice"}""",
            workerJson.encodeToString(CreateEntryRequest.serializer(), CreateEntryRequest("Toast", 90, "1 slice")),
        )
        assertEquals(
            """{"kcal":120}""",
            workerJson.encodeToString(UpdateEntryRequest.serializer(), UpdateEntryRequest(kcal = 120)),
        )
        assertEquals(
            """{"email":"a@example.com","password":"pw"}""",
            workerJson.encodeToString(SignInRequest.serializer(), SignInRequest("a@example.com", "pw")),
        )
    }

    @Test
    fun `the error body parses and a sign-in request never prints its password`() {
        val error = workerJson.decodeFromString(ApiErrorDto.serializer(), """{"error":"Entry not found"}""")

        assertEquals("Entry not found", error.error)
        val request = SignInRequest("a@example.com", "pw")
        assertEquals("SignInRequest(email=a@example.com, password=***)", request.toString())
    }
}
