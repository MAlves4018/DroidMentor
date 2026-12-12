
package data.remote.gemini

import domain.model.Message
import domain.model.ImageAttachment
import domain.provider.MentorProvider
import domain.provider.GenerationOptions
import domain.provider.MentorResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import domain.provider.ProviderFailure
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.statement.bodyAsText
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.serialization.JsonConvertException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import platform.connectivity.ConnectivityChecker
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Gemini REST implementation of MentorProvider.
 *
 * Responsibilities:
 * - Check connectivity before sending requests.
 * - Convert conversation history into Gemini DTOs.
 * - Send requests through Ktor.
 * - Interpret Gemini generation results.
 * - Convert failures into ProviderFailure.
 * - Preserve coroutine cancellation.
 */
class GeminiMentorProvider(
    private val client: HttpClient,
    private val connectivityChecker: ConnectivityChecker,
    private val model: String = DEFAULT_MODEL,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val imageReader: ((ImageAttachment) -> ByteArray)? = null,
) : MentorProvider {

    companion object {
        private const val DEFAULT_MODEL = "gemini-3.1-flash-lite"

        private const val DEFAULT_BASE_URL =
            "https://generativelanguage.googleapis.com/v1beta"

        private val BLOCKED_FINISH_REASONS = setOf(
            "SAFETY",
            "RECITATION",
            "BLOCKLIST",
            "PROHIBITED_CONTENT",
            "SPII",
            "IMAGE_SAFETY",
            "MODEL_ARMOR"
        )
    }

    /**
     * Generates a mentor reply using the supplied
     * local conversation history and BYOK key.
     *
     * @throws ProviderFailure when the request fails.
     * @throws CancellationException when cancelled.
     */
    override suspend fun generateReply(history: List<Message>, apiKey: String): String =
        generateReply(history, apiKey, GenerationOptions(model))

    override fun generateResponse(history: List<Message>, apiKey: String, options: GenerationOptions): Flow<MentorResponse> = flow {
        emit(MentorResponse.Completed(generateReply(history, apiKey, options)))
    }

    override suspend fun generateReply(
        history: List<Message>,
        apiKey: String,
        options: GenerationOptions,
    ): String {

        if (apiKey.isBlank()) {
            throw ProviderFailure.Authentication
        }

        if (!connectivityChecker.isConnected()) {
            throw ProviderFailure.Offline
        }

        val request = withContext(Dispatchers.IO) { GeminiMessageMapper.toRequest(history, imageReader) }
            .copy(generationConfig = options.toGeminiGenerationConfig())

        return try {
            val response = client.post(
                "${baseUrl.trimEnd('/')}/models/${options.modelId}:generateContent"
            ) {
                contentType(ContentType.Application.Json)
                header("x-goog-api-key", apiKey)
                setBody(request)
            }

            if (response.status.value in 200..299) {
                val result = response.body<GeminiGenerateContentResponse>()
                extractText(result)
            } else {
                throw GeminiApiErrorParser.classify(
                    statusCode = response.status.value,
                    responseBody = response.bodyAsText(),
                    retryAfter = response.headers[HttpHeaders.RetryAfter],
                )
            }

        } catch (e: CancellationException) {
            throw e

        } catch (e: ProviderFailure) {
            throw e

        } catch (e: HttpRequestTimeoutException) {
            throw if (connectivityChecker.isConnected()) ProviderFailure.Timeout else ProviderFailure.Offline

        } catch (e: SocketTimeoutException) {
            throw if (connectivityChecker.isConnected()) ProviderFailure.Timeout else ProviderFailure.Offline

        } catch (e: JsonConvertException) {
            throw ProviderFailure.Protocol(e)

        } catch (e: SerializationException) {
            throw ProviderFailure.Protocol(e)

        } catch (e: IOException) {
            throw if (connectivityChecker.isConnected()) ProviderFailure.Transport(e) else ProviderFailure.Offline

        } catch (e: Exception) {
            throw ProviderFailure.Protocol(e)
        }
    }

    /**
     * Interprets Gemini's response.
     *
     * Blocked and truncated responses are valid API
     * outcomes, not malformed JSON.
     *
     * Only a completed response with usable text
     * is returned as a successful mentor reply.
     */
    private fun extractText(
        response: GeminiGenerateContentResponse
    ): String {

        // Gemini may reject the prompt before
        // generating any candidates.
        val promptBlockReason =
            response.promptFeedback?.blockReason

        if (!promptBlockReason.isNullOrBlank()) {
            throw ProviderFailure.ContentBlocked(
                reason = promptBlockReason
            )
        }

        val candidate = response.candidates.firstOrNull()
            ?: throw ProviderFailure.Protocol()

        val text = candidate.content
            ?.parts
            ?.filterNot { it.thought }
            ?.joinToString(separator = "") { it.text }
            ?.trim()

        // Check the finish reason before returning text.
        // A truncated or blocked response may still
        // contain partial generated content.
        when (val finishReason = candidate.finishReason) {
            "MAX_TOKENS" -> {
                throw ProviderFailure.ResponseTruncated(
                    partialText = text?.takeIf { it.isNotBlank() }
                )
            }

            in BLOCKED_FINISH_REASONS -> {
                throw ProviderFailure.ContentBlocked(
                    reason = finishReason
                )
            }

            "STOP", null -> {
                // Continue with normal text validation.
            }

            else -> {
                // Unknown or unsuccessful finish reason.
                // Do not silently treat it as success.
                throw ProviderFailure.Protocol()
            }
        }

        if (text.isNullOrBlank()) {
            throw ProviderFailure.Protocol()
        }

        return text
    }
}
