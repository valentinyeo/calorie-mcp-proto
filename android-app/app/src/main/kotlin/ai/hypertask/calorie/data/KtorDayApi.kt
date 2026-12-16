package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.EntryId
import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.LocalDateIso
import ai.hypertask.calorie.domain.SessionToken
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import java.io.IOException

private const val TIMEOUT_MILLIS = 15_000L
private const val SERVER_ERROR = 500
private const val SESSION_HEADER = "set-auth-token"
private const val GENERIC_REFUSAL = "The server refused that. Try again."

/**
 * [DayApi] over Ktor and OkHttp. A 4xx or 5xx is a typed [LoadFailure], never an exception the UI
 * has to guess at, and the session header is attached in one place: no screen builds a request.
 *
 * Sign-in sends `Origin` equal to the base URL so HTTPS Better Auth's origin check accepts native
 * sign-in cleanly; no cookie or browser session is sent.
 */
class KtorDayApi(
    baseUrl: String,
    private val sessionToken: suspend () -> SessionToken?,
    engine: HttpClientEngine = OkHttp.create(),
) : DayApi {
    private val base = baseUrl.trimEnd('/')

    private val client =
        HttpClient(engine) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = TIMEOUT_MILLIS
                connectTimeoutMillis = TIMEOUT_MILLIS
                socketTimeoutMillis = TIMEOUT_MILLIS
            }
            install(workerSession(sessionToken))
        }

    override suspend fun signIn(email: String, password: String): Result<SessionToken> {
        val body = SignInRequest(email, password)
        val result =
            send({
                client.post("$base/sign-in/email") {
                    header(HttpHeaders.Origin, base)
                    jsonBody(SignInRequest.serializer(), body)
                }
            }) {
                SessionToken(it.headers[SESSION_HEADER].orEmpty())
            }
        val failure = result.exceptionOrNull()?.toLoadFailure()
        val refused = failure == LoadFailure.SignedOut || failure is LoadFailure.Rejected
        return if (refused) Result.failure(DayApiException(LoadFailure.BadCredentials)) else result
    }

    override suspend fun day(date: LocalDateIso?): Result<DayDto> =
        send({ client.get("$base/api/app/day") { parameter("date", date?.value) } }) {
            decode(it, DayDtoEnvelope.serializer()).day
        }

    override suspend fun days(count: Int): Result<DaysStripDto> =
        send({ client.get("$base/api/app/days") { parameter("days", count) } }) {
            decode(it, DaysStripDto.serializer())
        }

    override suspend fun addEntry(request: CreateEntryRequest): Result<EntryMutationDto> =
        send({ client.post("$base/api/app/entries") { jsonBody(CreateEntryRequest.serializer(), request) } }) {
            decode(it, EntryMutationDto.serializer())
        }

    override suspend fun updateEntry(id: EntryId, request: UpdateEntryRequest): Result<EntryMutationDto> =
        send({ client.patch(entryUrl(id)) { jsonBody(UpdateEntryRequest.serializer(), request) } }) {
            decode(it, EntryMutationDto.serializer())
        }

    override suspend fun deleteEntry(id: EntryId): Result<EntryMutationDto> =
        send({ client.delete(entryUrl(id)) }) {
            decode(it, EntryMutationDto.serializer())
        }

    override suspend fun restoreEntry(id: EntryId): Result<EntryMutationDto> =
        send({ client.post("${entryUrl(id)}/restore") }) {
            decode(it, EntryMutationDto.serializer())
        }

    private fun entryUrl(id: EntryId): String = "$base/api/app/entries/${id.value}"

    private suspend fun <T> send(
        call: suspend () -> HttpResponse,
        read: suspend (HttpResponse) -> T,
    ): Result<T> =
        try {
            val response = call()
            if (response.status.isSuccess()) {
                Result.success(read(response))
            } else {
                Result.failure(DayApiException(failureOf(response)))
            }
        } catch (error: IOException) {
            Result.failure(DayApiException(LoadFailure.Network, error))
        } catch (error: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException and the domain's require() checks.
            Result.failure(DayApiException(LoadFailure.BadResponse, error))
        }

    private suspend fun failureOf(response: HttpResponse): LoadFailure =
        when {
            response.status == HttpStatusCode.Unauthorized -> LoadFailure.SignedOut
            response.status.value >= SERVER_ERROR -> LoadFailure.Server
            else -> LoadFailure.Rejected(errorMessage(response.bodyAsText()))
        }

    private fun errorMessage(body: String): String =
        runCatching { workerJson.decodeFromString(ApiErrorDto.serializer(), body).error }
            .getOrDefault(GENERIC_REFUSAL)

    private suspend fun <T> decode(response: HttpResponse, serializer: KSerializer<T>): T =
        workerJson.decodeFromString(serializer, response.bodyAsText())

    private fun <T> HttpRequestBuilder.jsonBody(serializer: KSerializer<T>, value: T) {
        setBody(TextContent(workerJson.encodeToString(serializer, value), ContentType.Application.Json))
    }
}

/** Adds `Authorization: Bearer <session>` to every app API call, and to nothing else. */
private fun workerSession(sessionToken: suspend () -> SessionToken?) =
    createClientPlugin("WorkerSession") {
        onRequest { request, _ ->
            val token = sessionToken()
            if (token != null && request.url.encodedPath.startsWith("/api/")) {
                request.headers.append(HttpHeaders.Authorization, "Bearer ${token.value}")
            }
        }
    }
