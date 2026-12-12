package ai.hypertask.calorie.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Wire types for the Worker's app API (src/app-api.ts) and the entry columns in src/db.ts.
// They are parsed once, strictly, and never reach a composable: DayRepository maps them to the
// domain types.

/** A field the app does not know is a version skew to report, not one to shrug off. */
@OptIn(ExperimentalSerializationApi::class)
val workerJson: Json =
    Json {
        ignoreUnknownKeys = false
        explicitNulls = false
        encodeDefaults = true
    }

/** One row of `entries`, exactly the ENTRY_COLUMNS list in src/db.ts. */
@Serializable
data class EntryDto(
    val id: Long,
    @SerialName("eaten_at")
    val eatenAt: String,
    @SerialName("local_date")
    val localDate: String,
    val name: String,
    val kcal: Int,
    @SerialName("protein_g")
    val proteinG: Double? = null,
    @SerialName("carbs_g")
    val carbsG: Double? = null,
    @SerialName("fat_g")
    val fatG: Double? = null,
    @SerialName("portion_text")
    val portionText: String? = null,
    val source: String,
    @SerialName("client_name")
    val clientName: String? = null,
)

/** `dayTotals` plus the timezone and the day's entries, newest first. */
@Serializable
data class DayDto(
    val date: String,
    @SerialName("goal_kcal")
    val goalKcal: Int,
    @SerialName("consumed_kcal")
    val consumedKcal: Int,
    @SerialName("remaining_kcal")
    val remainingKcal: Int,
    @SerialName("protein_g")
    val proteinG: Double,
    @SerialName("carbs_g")
    val carbsG: Double,
    @SerialName("fat_g")
    val fatG: Double,
    val timezone: String,
    val entries: List<EntryDto>,
)

/** `GET /api/app/day` and `GET /api/app/day?date=`. */
@Serializable
data class DayDtoEnvelope(
    val day: DayDto,
)

/** Every add, edit, delete and restore answers with today's day and the row it touched. */
@Serializable
data class EntryMutationDto(
    val day: DayDto,
    val entry: EntryDto,
)

/** One day of `GET /api/app/days`. `remaining_kcal` is negative on a day over the goal. */
@Serializable
data class DayStripItemDto(
    val date: String,
    @SerialName("consumed_kcal")
    val consumedKcal: Int,
    @SerialName("remaining_kcal")
    val remainingKcal: Int,
    @SerialName("entry_count")
    val entryCount: Int,
)

/** `GET /api/app/days?days=7`: oldest first, ending today, including empty days. */
@Serializable
data class DaysStripDto(
    val timezone: String,
    @SerialName("goal_kcal")
    val goalKcal: Int,
    val days: List<DayStripItemDto>,
)

/** `POST /api/app/entries`. The Worker's schema is strict: these three fields and no others. */
@Serializable
data class CreateEntryRequest(
    val name: String,
    val kcal: Int,
    @SerialName("portion_text")
    val portionText: String? = null,
)

/** `PATCH /api/app/entries/{id}`. A null field is left out of the body and stays unchanged. */
@Serializable
data class UpdateEntryRequest(
    val name: String? = null,
    val kcal: Int? = null,
    @SerialName("portion_text")
    val portionText: String? = null,
)

/** Better Auth's `POST /sign-in/email`. The session comes back in the `set-auth-token` header. */
@Serializable
data class SignInRequest(
    val email: String,
    val password: String,
) {
    override fun toString(): String = "SignInRequest(email=$email, password=***)"
}

/** The app API's error body, for example `{"error":"Entry not found"}`. */
@Serializable
data class ApiErrorDto(
    val error: String,
)
