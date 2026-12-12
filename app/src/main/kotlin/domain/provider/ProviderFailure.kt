package domain.provider

/**
 * The transport layer converts HTTP errors, network exceptions,
 * and invalid responses into one of these failure types.
 *
 * CancellationException must never be converted into
 * ProviderFailure.
 */

/** Distinctions actually supported by structured Gemini errors. */
enum class GeminiApiErrorCategory {
    INVALID_API_KEY, PERMISSION_DENIED, BILLING_REQUIRED, MODEL_UNAVAILABLE,
    INVALID_REQUEST, QUOTA_EXCEEDED,
}

sealed class ProviderFailure(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {

    /** Local image cannot be read, or request would exceed the inline limit. */
    class LocalAttachment(message: String) : ProviderFailure(message)

    /** Selected conversation model is absent from the locally validated catalog. */
    data object ModelUnavailable : ProviderFailure("Select an available Gemini model.")

    /** The device has no available network connection. */
    data object Offline : ProviderFailure(
        "No network connection available."
    )

    /** A sanitized HTTP/API classification, without raw server messages or prompts. */
    data class GeminiApiError(
        val category: GeminiApiErrorCategory,
        val httpStatus: Int,
        val apiStatus: String? = null,
        val reason: String? = null,
    ) : ProviderFailure("Gemini rejected the request ($category, HTTP $httpStatus).")

    /**
     * The API key is invalid, missing, or lacks permission.
     * Typically HTTP 401 or 403.
     */
    data object Authentication : ProviderFailure(
        "Invalid API key or insufficient permissions."
    )

    /**
     * The provider rejected the request due to rate limits.
     * HTTP 429.
     *
     * retryAfter preserves the optional Retry-After header.
     * It may contain a delay in seconds (e.g. "60")
     * or an HTTP date.
     *
     * null means the server did not provide the header.
     */
    data class RateLimited(
        val retryAfter: String? = null
    ) : ProviderFailure(
        "Too many requests. Please try again later."
    )

    /**
     * The provider encountered a server-side error.
     * HTTP 500-599.
     */
    data class ServerError(
        val statusCode: Int
    ) : ProviderFailure(
        "Provider server error (HTTP $statusCode)."
    )

    /**
     * The request exceeded the configured timeout.
     */
    data object Timeout : ProviderFailure(
        "The request timed out."
    )

    /**
     * A network transport error occurred.
     * Examples: DNS failure, connection reset,
     * or inability to establish a connection.
     */
    class Transport(
        cause: Throwable
    ) : ProviderFailure(
        "Unable to communicate with the provider.",
        cause
    )

    /**
     * The provider returned an invalid or unexpected response.
     * Examples: malformed JSON, missing candidates,
     * or a response without usable text.
     */
    class Protocol(
        cause: Throwable? = null
    ) : ProviderFailure(
        "Invalid response received from the provider.",
        cause
    )

    /**
     * An HTTP error not covered by the specific categories.
     * Examples: HTTP 400, 404, or 422.
     */
    data class HttpError(
        val statusCode: Int
    ) : ProviderFailure(
        "Provider request failed (HTTP $statusCode)."
    )

    /**
     * Gemini blocked generation or rejected the prompt.
     *
     * Examples include safety filtering and other
     * provider-defined blocking reasons.
     *
     * This is not a malformed response.
     */
    data class ContentBlocked(
        val reason: String? = null
    ) : ProviderFailure(
        "The provider blocked the requested content."
    )

    /**
     * Gemini stopped generating because it reached
     * its output token limit.
     *
     * The partial response is preserved for diagnostics
     * or future application-level handling.
     *
     * A truncated response must not be treated as
     * a successfully completed answer.
     */
    data class ResponseTruncated(
        val partialText: String? = null
    ) : ProviderFailure(
        "The provider response was truncated."
    )

}
