package ai.hypertask.calorie.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PrimitivesTest {
    @Test
    fun `session token never prints its value`() {
        val token = SessionToken("secret-session-value")

        assertEquals("SessionToken(***)", token.toString())
        assertEquals("SessionToken(***)", "$token")
        assertFalse(listOf(token).toString().contains("secret-session-value"))
    }

    @Test
    fun `session token refuses a blank value`() {
        assertThrows(IllegalArgumentException::class.java) { SessionToken(" ") }
    }

    @Test
    fun `kcal accepts the worker's whole range and nothing outside it`() {
        assertEquals(0, Kcal.of(0).value)
        assertEquals(20_000, Kcal.of(20_000).value)
        assertThrows(IllegalArgumentException::class.java) { Kcal.of(-1) }
        assertThrows(IllegalArgumentException::class.java) { Kcal.of(20_001) }
        assertNull(Kcal.ofOrNull(20_001))
        assertEquals(Kcal.of(20_000), Kcal.saturating(25_000))
        assertEquals(Kcal.of(0), Kcal.saturating(-5))
    }

    @Test
    fun `entry id must be positive`() {
        assertEquals(1L, EntryId(1).value)
        assertThrows(IllegalArgumentException::class.java) { EntryId(0) }
        assertThrows(IllegalArgumentException::class.java) { EntryId(-3) }
    }

    @Test
    fun `local date takes YYYY-MM-DD calendar days only`() {
        assertEquals("2026-02-01", LocalDateIso.of("2026-02-01").value)
        assertEquals("2028-02-29", LocalDateIso.of("2028-02-29").value)
        listOf("2026-2-01", "2026-02-1", "20260201", "2026-02-30", "2027-02-29", "2026-13-01", "", " 2026-02-01")
            .forEach { raw ->
                assertThrows(raw, IllegalArgumentException::class.java) { LocalDateIso.of(raw) }
            }
    }

    @Test
    fun `local date knows its weekday and day of month without a clock`() {
        val monday = LocalDateIso.of("2026-12-07")
        val sunday = LocalDateIso.of("2026-12-13")

        assertEquals(1, monday.isoDayOfWeek)
        assertEquals(7, sunday.isoDayOfWeek)
        assertEquals(13, sunday.dayOfMonth)
    }
}
