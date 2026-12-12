package ai.hypertask.calorie.domain

import java.time.LocalDate

/** Calories for one entry or one goal: a whole number the Worker accepts, 0 to 20,000. */
@JvmInline
public value class Kcal private constructor(public val value: Int) {
    public companion object {
        public const val MAX: Int = 20_000
        public val RANGE: IntRange = 0..MAX

        public fun of(raw: Int): Kcal {
            require(raw in RANGE) { "kcal outside $RANGE: $raw" }
            return Kcal(raw)
        }

        public fun ofOrNull(raw: Int): Kcal? = if (raw in RANGE) Kcal(raw) else null

        /** For derived amounts that can pass the range, such as how far a huge day went over. */
        public fun saturating(raw: Int): Kcal = Kcal(raw.coerceIn(RANGE))
    }
}

/** The Worker's row id for one entry. Always positive. */
@JvmInline
public value class EntryId(public val value: Long) {
    init {
        require(value > 0) { "entry id must be positive: $value" }
    }
}

/**
 * A calendar day as YYYY-MM-DD, the same string src/db.ts localDate() produces. It is a date, not
 * an instant: the app never computes one from the phone's clock, it shows what the Worker sent.
 */
@JvmInline
public value class LocalDateIso private constructor(public val value: String) {
    /** 1 for Monday through 7 for Sunday. */
    public val isoDayOfWeek: Int get() = LocalDate.parse(value).dayOfWeek.value

    public val dayOfMonth: Int get() = LocalDate.parse(value).dayOfMonth

    override fun toString(): String = value

    public companion object {
        private val SHAPE = Regex("""\d{4}-\d{2}-\d{2}""")

        public fun of(raw: String): LocalDateIso {
            require(SHAPE.matches(raw) && isCalendarDate(raw)) { "not a local date: $raw" }
            return LocalDateIso(raw)
        }

        private fun isCalendarDate(raw: String): Boolean =
            runCatching { LocalDate.parse(raw) }.getOrNull()?.toString() == raw
    }
}

/** The Better Auth session token. Its text never reaches a log or a crash report. */
@JvmInline
public value class SessionToken(public val value: String) {
    init {
        require(value.isNotBlank()) { "session token must not be blank" }
    }

    override fun toString(): String = "SessionToken(***)"
}
