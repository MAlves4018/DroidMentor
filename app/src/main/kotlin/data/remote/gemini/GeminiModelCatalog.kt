package data.remote.gemini

import domain.provider.GeminiModelPolicy
import domain.provider.ProviderFailure
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import platform.connectivity.ConnectivityChecker
import java.io.IOException
import java.net.SocketTimeoutException

/** A successful list call verifies catalog access, not quota or generation entitlement. */
class GeminiModelCatalog(
    private val client: HttpClient,
    private val connectivityChecker: ConnectivityChecker,
    private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
) {
    suspend fun listCompatibleModels(apiKey: String): Set<String> =
        withTimeoutOrNull(30_000L) { fetchCompatibleModels(apiKey) } ?: throw ProviderFailure.Timeout

    private suspend fun fetchCompatibleModels(apiKey: String): Set<String> {
        if (apiKey.isBlank()) throw ProviderFailure.Authentication
        if (!connectivityChecker.isConnected()) throw ProviderFailure.Offline
        try {
            val result = linkedSetOf<String>()
            val seenTokens = mutableSetOf<String>()
            var token: String? = null
            repeat(20) {
                val response = client.get("${baseUrl.trimEnd('/')}/models") {
                    header("x-goog-api-key", apiKey)
                    parameter("pageSize", 100)
                    token?.let { parameter("pageToken", it) }
                }
                if (response.status.value !in 200..299) {
                    throw GeminiApiErrorParser.classify(response.status.value,
                        response.bodyAsText(), response.headers[HttpHeaders.RetryAfter])
                }
                val page = response.body<GeminiModelPage>()
                page.models.forEach { model ->
                    val id = model.name.removePrefix("models/")
                    if (model.name.startsWith("models/") && id in GeminiModelPolicy.modelIds &&
                        "generateContent" in model.supportedGenerationMethods && model.thinking != false) {
                        result.add(id)
                    }
                }
                token = page.nextPageToken?.takeIf { it.isNotBlank() }
                val next = token ?: return result.toSet()
                if (!seenTokens.add(next)) throw ProviderFailure.Protocol()
            }
            throw ProviderFailure.Protocol() // incomplete catalog: do not publish partial results
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderFailure) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            throw if (connectivityChecker.isConnected()) ProviderFailure.Timeout else ProviderFailure.Offline
        } catch (e: SocketTimeoutException) {
            throw if (connectivityChecker.isConnected()) ProviderFailure.Timeout else ProviderFailure.Offline
        } catch (e: IOException) {
            throw if (connectivityChecker.isConnected()) ProviderFailure.Transport(e) else ProviderFailure.Offline
        } catch (e: Exception) {
            throw ProviderFailure.Protocol(e)
        }
    }
}

@Serializable
private data class GeminiModelPage(
    val models: List<GeminiModelEntry>,
    val nextPageToken: String? = null,
)

@Serializable
private data class GeminiModelEntry(
    val name: String,
    val supportedGenerationMethods: List<String> = emptyList(),
    val thinking: Boolean? = null,
)
