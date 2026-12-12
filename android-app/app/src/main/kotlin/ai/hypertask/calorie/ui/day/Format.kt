package ai.hypertask.calorie.ui.day

import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.LocalDateIso
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

private const val WEEKDAY_INITIALS = "MTWTFSS"

/** 2,000 with a thousands separator, the same grouping the web app uses. */
internal fun groupThousands(value: Int): String = NumberFormat.getIntegerInstance(Locale.UK).format(value)

/** Grams as the Worker sent them, already rounded to one decimal: 41.5 g, 92 g. */
internal fun formatGrams(value: Double): String {
    val whole = value.toLong()
    return if (whole.toDouble() == value) "$whole g" else "$value g"
}

/** M T W T F S S, from the date the Worker sent, never from the phone's clock. */
internal fun weekdayInitial(date: LocalDateIso): String = WEEKDAY_INITIALS[date.isoDayOfWeek - 1].toString()

/** "Thursday 11" for the strip's accessibility description. */
internal fun weekdayName(date: LocalDateIso): String =
    DayOfWeek.of(date.isoDayOfWeek).getDisplayName(TextStyle.FULL, Locale.UK) + " " + date.dayOfMonth

/** One plain sentence per failure, the same words wherever it shows. */
internal fun LoadFailure.message(): String =
    when (this) {
        LoadFailure.SignedOut -> "Your sign-in expired. Sign in again."
        LoadFailure.BadCredentials -> "That email and password did not work."
        LoadFailure.Network -> "No connection to the server. Check your internet and try again."
        LoadFailure.BadResponse -> "The server sent something this app cannot read. Update the app."
        LoadFailure.Server -> "The server had a problem. Try again in a moment."
        is LoadFailure.Rejected -> message
    }
