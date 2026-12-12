package ai.hypertask.calorie.data

import ai.hypertask.calorie.domain.SessionToken

/** Where the Better Auth session lives between launches. Only the token, never the password. */
interface SessionStore {
    suspend fun read(): SessionToken?

    suspend fun write(token: SessionToken)

    suspend fun clear()
}

/** A [SessionStore] that forgets on process death. For unit tests and UI tests. */
class InMemorySessionStore(
    initial: SessionToken? = null,
) : SessionStore {
    private var token: SessionToken? = initial

    override suspend fun read(): SessionToken? = token

    override suspend fun write(token: SessionToken) {
        this.token = token
    }

    override suspend fun clear() {
        token = null
    }
}
