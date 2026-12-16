package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.EntryId
import ai.hypertask.calorie.domain.LoadFailure
import ai.hypertask.calorie.domain.LocalDateIso
import ai.hypertask.calorie.domain.SessionToken
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KtorDayApiTest {
    private val seen = mutableListOf<HttpRequestData>()

    private fun api(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String = WorkerPayloads.DAY,
        extraHeaders: Map<String, String> = emptyMap(),
        session: SessionToken? = SessionToken("stored-session"),
    ): KtorDayApi {
        val engine =
            MockEngine { request ->
                seen += request
                val headers =
                    Headers.build {
                        append(HttpHeaders.ContentType, "application/json")
                        extraHeaders.forEach { (name, value) -> append(name, value) }
                    }
                respond(content = body, status = status, headers = headers)
            }
        return KtorDayApi(baseUrl = "http://10.0.2.2:8788/", sessionToken = { session }, engine = engine)
    }

    @Test
    fun `sign-in reads the set-auth-token header and sends the base URL as origin`() =
        runTest {
            val result =
                api(body = """{"token":"x","user":{}}""", extraHeaders = mapOf("set-auth-token" to "fresh-session"))
                    .signIn("a@example.com", "pw")

            assertEquals("fresh-session", result.getOrThrow().value)
            val request = seen.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/sign-in/email", request.url.encodedPath)
            assertEquals("""{"email":"a@example.com","password":"pw"}""", (request.body as TextContent).text)
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[HttpHeaders.Cookie])
            assertEquals("http://10.0.2.2:8788", request.headers[HttpHeaders.Origin])
        }

    @Test
    fun `a refused sign-in is bad credentials, and a missing header is a bad response`() =
        runTest {
            val refused =
                api(status = HttpStatusCode.Unauthorized, body = """{"code":"X","message":"no"}""")
                    .signIn("a@example.com", "pw")
            assertEquals(LoadFailure.BadCredentials, refused.exceptionOrNull()?.toLoadFailure())

            val headerless = api(body = """{"token":"x"}""").signIn("a@example.com", "pw")
            assertEquals(LoadFailure.BadResponse, headerless.exceptionOrNull()?.toLoadFailure())
        }

    @Test
    fun `day sends the bearer session and the date`() =
        runTest {
            val day = api().day(LocalDateIso.of("2026-12-11")).getOrThrow()

            assertEquals(730, day.consumedKcal)
            val request = seen.single()
            assertEquals("/api/app/day", request.url.encodedPath)
            assertEquals("2026-12-11", request.url.parameters["date"])
            assertEquals("Bearer stored-session", request.headers[HttpHeaders.Authorization])
        }

    @Test
    fun `today is a day read without a date`() =
        runTest {
            api().day(null).getOrThrow()

            assertNull(seen.single().url.parameters["date"])
        }

    @Test
    fun `days asks for seven`() =
        runTest {
            val week = api(body = WorkerPayloads.DAYS).days(7).getOrThrow()

            assertEquals(7, week.days.size)
            assertEquals("/api/app/days", seen.single().url.encodedPath)
            assertEquals("7", seen.single().url.parameters["days"])
        }

    @Test
    fun `each write goes to its route with its verb`() =
        runTest {
            val writer = api(body = WorkerPayloads.MUTATION)
            val id = EntryId(9)

            writer.addEntry(CreateEntryRequest("Toast, wholemeal", 90, "1 slice")).getOrThrow()
            writer.updateEntry(id, UpdateEntryRequest(kcal = 100)).getOrThrow()
            writer.deleteEntry(id).getOrThrow()
            writer.restoreEntry(id).getOrThrow()

            assertEquals(
                listOf(
                    HttpMethod.Post to "/api/app/entries",
                    HttpMethod.Patch to "/api/app/entries/9",
                    HttpMethod.Delete to "/api/app/entries/9",
                    HttpMethod.Post to "/api/app/entries/9/restore",
                ),
                seen.map { it.method to it.url.encodedPath },
            )
            assertEquals("""{"kcal":100}""", (seen[1].body as TextContent).text)
        }

    @Test
    fun `status codes become typed failures`() =
        runTest {
            val cases =
                mapOf(
                    HttpStatusCode.Unauthorized to LoadFailure.SignedOut,
                    HttpStatusCode.Forbidden to LoadFailure.Rejected("That date is outside your plan's range."),
                    HttpStatusCode.NotFound to LoadFailure.Rejected("That date is outside your plan's range."),
                    HttpStatusCode.InternalServerError to LoadFailure.Server,
                )
            cases.forEach { (status, failure) ->
                val body = """{"error":"That date is outside your plan's range."}"""
                val result = api(status = status, body = body).day(null)
                assertEquals("$status", failure, result.exceptionOrNull()?.toLoadFailure())
            }
        }

    @Test
    fun `an unreadable body is a bad response, not a crash`() =
        runTest {
            val result = api(body = """{"day":{"date":"2026-12-12"}}""").day(null)

            assertEquals(LoadFailure.BadResponse, result.exceptionOrNull()?.toLoadFailure())
        }
}
