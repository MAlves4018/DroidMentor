package data.remote.gemini

import domain.model.Message
import domain.model.ImageAttachment
import domain.provider.MentorProvider
import domain.provider.GenerationOptions
import domain.provider.MentorResponse
import domain.provider.ProviderFailure
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import platform.connectivity.ConnectivityChecker
import java.io.IOException
import java.net.SocketTimeoutException

/** Gemini REST provider that delivers cumulative text snapshots using SSE. */
class GeminiStreamingMentorProvider(
    private val client: HttpClient,
    private val connectivityChecker: ConnectivityChecker,
    private val model: String = "gemini-3.1-flash-lite",
    private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
    private val imageReader: ((ImageAttachment) -> ByteArray)? = null,
) : MentorProvider {

    private val json = Json { ignoreUnknownKeys = true }

    // Compatibility with callers that still expect a complete String.
    override suspend fun generateReply(
        history: List<Message>, apiKey: String
    ): String = (generateResponse(history, apiKey).last() as MentorResponse.Completed).text

    override suspend fun generateReply(history: List<Message>, apiKey: String, options: GenerationOptions): String =
        (generateResponse(history, apiKey, options).last() as MentorResponse.Completed).text

    override fun generateResponse(history: List<Message>, apiKey: String): Flow<MentorResponse> =
        generateResponse(history, apiKey, GenerationOptions(model))

    override fun generateResponse(
        history: List<Message>, apiKey: String, options: GenerationOptions,
    ): Flow<MentorResponse> = flow {
        if (apiKey.isBlank()) throw ProviderFailure.Authentication
        if (!connectivityChecker.isConnected()) throw ProviderFailure.Offline

        val request = withContext(Dispatchers.IO) { GeminiMessageMapper.toRequest(history, imageReader) }
            .copy(generationConfig = options.toGeminiGenerationConfig())
        val text = StringBuilder()
        var completed = false

        client.preparePost(
            "${baseUrl.trimEnd('/')}/models/${options.modelId}:streamGenerateContent?alt=sse"
        ) {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Accept, "text/event-stream")
            header("x-goog-api-key", apiKey)
            setBody(request)
            timeout { requestTimeoutMillis = 180_000L }
        }.execute { response ->
            if (response.status.value !in 200..299) {
                throw GeminiApiErrorParser.classify(
                    statusCode = response.status.value,
                    responseBody = response.bodyAsText(),
                    retryAfter = response.headers[HttpHeaders.RetryAfter]
                )
            }
            val channel = response.bodyAsChannel()
            while (true) {
                val event = readEvent(channel) ?: break
                val payload = json.parseToJsonElement(event).jsonObject
                payload["error"]?.let { error ->
                    val code = error.jsonObject["code"]?.jsonPrimitive?.intOrNull
                        ?: throw ProviderFailure.Protocol()
                    throw GeminiApiErrorParser.classify(code, event, null)
                }
                val result = json.decodeFromString<GeminiGenerateContentResponse>(event)
                result.promptFeedback?.blockReason?.takeIf { it.isNotBlank() }?.let {
                    throw ProviderFailure.ContentBlocked(it)
                }
                val candidate = result.candidates.firstOrNull() ?: continue
                val chunk = candidate.content?.parts?.filterNot { it.thought }?.joinToString("") { it.text }.orEmpty()
                if (completed && chunk.isNotEmpty()) throw ProviderFailure.Protocol()
                text.append(chunk)
                when (val reason = candidate.finishReason) {
                    null, "FINISH_REASON_UNSPECIFIED" -> Unit
                    "STOP" -> completed = true
                    "MAX_TOKENS" -> throw ProviderFailure.ResponseTruncated(
                        text.toString().takeIf { it.isNotBlank() }
                    )
                    in BLOCKED_FINISH_REASONS -> throw ProviderFailure.ContentBlocked(reason)
                    else -> throw ProviderFailure.Protocol()
                }
                if (chunk.isNotEmpty()) emit(MentorResponse.ContentUpdated(text.toString()))
            }
        }
        if (!completed || text.isBlank()) throw ProviderFailure.Protocol()
        emit(MentorResponse.Completed(text.toString()))
    }.catch { e ->
        throw when (e) {
            is CancellationException, is ProviderFailure -> e
            is HttpRequestTimeoutException, is SocketTimeoutException ->
                if (connectivityChecker.isConnected()) ProviderFailure.Timeout else ProviderFailure.Offline
            is SerializationException -> ProviderFailure.Protocol(e)
            is IOException ->
                if (connectivityChecker.isConnected()) ProviderFailure.Transport(e) else ProviderFailure.Offline
            is Exception -> ProviderFailure.Protocol(e)
            else -> e
        }
    }

    /** Read one complete SSE event; ignore comments and other SSE fields. */
    private suspend fun readEvent(channel: ByteReadChannel): String? {
        val lines = mutableListOf<String>()
        while (true) {
            val line = channel.readUTF8Line() ?: run {
                if (lines.isNotEmpty()) throw ProviderFailure.Protocol()
                return null
            }
            when {
                line.isEmpty() && lines.isNotEmpty() -> return lines.joinToString("\n")
                line == "data" -> lines.add("")
                line.startsWith("data:") -> lines.add(line.removePrefix("data:").removePrefix(" "))
            }
        }
    }

    private companion object {
        val BLOCKED_FINISH_REASONS = setOf(
            "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT",
            "SPII", "IMAGE_SAFETY", "MODEL_ARMOR"
        )
    }
}
