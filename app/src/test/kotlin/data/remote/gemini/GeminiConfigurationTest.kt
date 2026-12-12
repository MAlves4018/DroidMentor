package data.remote.gemini

import domain.model.Message
import domain.model.Role
import domain.model.identity.MessageId
import domain.provider.GenerationOptions
import domain.provider.GenerationPreferences
import domain.provider.GeminiModelPolicy
import domain.provider.GeminiApiErrorCategory
import domain.provider.MentorProvider
import domain.provider.MentorResponse
import domain.provider.ProviderFailure
import domain.provider.ReasoningEffort
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import platform.connectivity.ConnectivityChecker

class GeminiConfigurationTest {
    private val history = listOf(Message(MessageId("u1"), Role.USER, "Hello", 0L))
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    private val sseHeaders = headersOf(HttpHeaders.ContentType, "text/event-stream")
    private val default = GeminiModelPolicy.DEFAULT_MODEL
    private val other = "gemini-3.5-flash-lite"

    @Test fun catalogPaginatesAndFiltersWithoutSendingPrompts() = runBlocking {
        var calls = 0
        val client = GeminiHttpClientFactory.create(MockEngine { request ->
            assertEquals("GET", request.method.value)
            assertEquals("/v1beta/models", request.url.encodedPath)
            assertEquals("test-key", request.headers["x-goog-api-key"])
            assertFalse(request.url.toString().contains("test-key"))
            calls++
            if (calls == 1) {
                assertNull(request.url.parameters["pageToken"])
                respond("""{"models":[{"name":"models/$default","supportedGenerationMethods":["generateContent"],"thinking":true},{"name":"models/gemini-3.1-flash-lite-image","supportedGenerationMethods":["generateContent"]},{"name":"models/gemini-3.8-flash","supportedGenerationMethods":["embedContent"]}],"nextPageToken":"next+token"}""", headers = jsonHeaders)
            } else {
                assertEquals("next+token", request.url.parameters["pageToken"])
                respond("""{"models":[{"name":"models/$other","supportedGenerationMethods":["generateContent"]},{"name":"models/gemini-3.7-flash","supportedGenerationMethods":["generateContent"],"thinking":false}]}""", headers = jsonHeaders)
            }
        })
        try {
            assertEquals(setOf(default, other), GeminiModelCatalog(client, ConnectivityChecker { true }).listCompatibleModels("test-key"))
            assertEquals(2, calls)
        } finally { client.close() }
    }

    @Test fun invalidKeyAndOfflineAreNotSuccess() = runBlocking {
        var calls = 0
        val client = GeminiHttpClientFactory.create(MockEngine {
            calls++
            respond("""{"error":{"code":400,"message":"sensitive error","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""", HttpStatusCode.BadRequest, jsonHeaders)
        })
        try {
            val offline = runCatching { GeminiModelCatalog(client, ConnectivityChecker { false }).listCompatibleModels("test-key") }.exceptionOrNull()
            assertSame(ProviderFailure.Offline, offline)
            assertEquals(0, calls)
            val invalid = runCatching { GeminiModelCatalog(client, ConnectivityChecker { true }).listCompatibleModels("test-key") }.exceptionOrNull() as ProviderFailure.GeminiApiError
            assertEquals(GeminiApiErrorCategory.INVALID_API_KEY, invalid.category)
            assertFalse(invalid.message.orEmpty().contains("sensitive error"))
            assertEquals(1, calls)
        } finally { client.close() }
    }

    @Test fun incompleteOrMalformedCatalogIsNotAccepted() = runBlocking {
        for (body in listOf("{}", "not json", """{"models":[],"nextPageToken":"repeat"}""")) {
            val client = GeminiHttpClientFactory.create(MockEngine { respond(body, headers = jsonHeaders) })
            try {
                assertTrue(runCatching { GeminiModelCatalog(client, ConnectivityChecker { true }).listCompatibleModels("test-key") }.exceptionOrNull() is ProviderFailure.Protocol)
            } finally { client.close() }
        }
    }

    @Test fun selectedModelAndReasoningReachBothActualHttpEndpoints() = runTest {
        val cases = listOf(GenerationOptions(other, ReasoningEffort.HIGH),
            GenerationOptions("gemini-2.5-flash", ReasoningEffort.MEDIUM), GenerationOptions(default))
        for (options in cases) for (streaming in listOf(false, true)) {
            var calls = 0
            val client = GeminiHttpClientFactory.create(MockEngine { request ->
                calls++
                val suffix = if (streaming) "streamGenerateContent" else "generateContent"
                assertEquals("/v1beta/models/${options.modelId}:$suffix", request.url.encodedPath)
                assertEquals("test-key", request.headers["x-goog-api-key"])
                val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                assertTrue(body.containsKey("system_instruction"))
                assertTrue(body.containsKey("contents"))
                if (options.reasoning == ReasoningEffort.AUTO) assertFalse(body.containsKey("generationConfig"))
                else {
                    val thinking = body.getValue("generationConfig").jsonObject.getValue("thinkingConfig").jsonObject
                    if (options.modelId.startsWith("gemini-2.5")) {
                        assertEquals("4096", thinking.getValue("thinkingBudget").jsonPrimitive.content)
                        assertFalse(thinking.containsKey("thinkingLevel"))
                    } else {
                        assertEquals("HIGH", thinking.getValue("thinkingLevel").jsonPrimitive.content)
                        assertFalse(thinking.containsKey("thinkingBudget"))
                    }
                }
                val payload = """{"candidates":[{"content":{"parts":[{"text":"internal summary","thought":true},{"text":"Answer"}]},"finishReason":"STOP"}]}"""
                if (streaming) respond("data: $payload\n\n", headers = sseHeaders)
                else respond(payload, headers = jsonHeaders)
            })
            try {
                val provider: MentorProvider = if (streaming) GeminiStreamingMentorProvider(client, ConnectivityChecker { true })
                    else GeminiMentorProvider(client, ConnectivityChecker { true })
                val response = provider.generateResponse(history, "test-key", options).toList()
                assertEquals(MentorResponse.Completed("Answer"), response.last())
                assertEquals(1, calls)
            } finally { client.close() }
        }
    }

    @Test fun modelPolicyNeverSendsUnsupportedReasoning() {
        val prefs = GenerationPreferences().withCatalog(setOf(default, "gemini-3-pro-preview", "gemini-image"))
        val switched = prefs.selectReasoning(ReasoningEffort.HIGH).selectModel("gemini-3-pro-preview")
        assertEquals(ReasoningEffort.AUTO, switched.options.reasoning)
        assertFalse(ReasoningEffort.MEDIUM in switched.supportedReasoning)
        assertTrue(runCatching { switched.selectReasoning(ReasoningEffort.MEDIUM) }.isFailure)
        assertTrue(runCatching { switched.selectModel("gemini-image") }.isFailure)
        assertTrue(runCatching { GenerationOptions("gemini-3-pro-preview", ReasoningEffort.MEDIUM).toGeminiGenerationConfig() }.exceptionOrNull() is ProviderFailure.Protocol)
        assertNull(GenerationOptions().toGeminiGenerationConfig())
    }
}
