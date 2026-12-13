package ai.hypertask.calorie.domain

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Extracts a Better Auth session token from the `calorietracker://auth/callback#token=...` deep link. */
public object AuthCallbackParser {
    private const val SCHEME = "calorietracker"
    private const val HOST = "auth"
    private const val PATH = "/callback"
    private const val TOKEN_PREFIX = "token="

    public fun extractToken(uriString: String?): SessionToken? =
        uriString
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { URI(it) }.getOrNull() }
            ?.takeIf(::isCallbackUri)
            ?.rawFragment
            ?.let(::extractFragmentToken)
            ?.let(::decodePercentEncoded)
            ?.takeIf { it.isNotBlank() }
            ?.let(::SessionToken)

    private fun isCallbackUri(uri: URI): Boolean =
        uri.scheme == SCHEME && uri.authority == HOST && uri.path == PATH

    private fun extractFragmentToken(rawFragment: String): String? =
        rawFragment
            .split('&')
            .firstOrNull { it.startsWith(TOKEN_PREFIX) }
            ?.removePrefix(TOKEN_PREFIX)

    private fun decodePercentEncoded(raw: String): String? =
        runCatching {
            URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrNull()
}
