package data.remote.gemini

import domain.model.Message
import domain.model.Role
import domain.model.identity.MessageId
import domain.provider.MentorResponse
import domain.provider.ProviderFailure
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import platform.connectivity.ConnectivityChecker

class GeminiStreamingMentorProviderTest {
    private val history = listOf(Message(MessageId("u1"), Role.USER, "What is Room?", 0L))
    private val headers = headersOf(HttpHeaders.ContentType, "text/event-stream")
    private fun chunk(text: String) = """data: {"candidates":[{"content":{"parts":[{"text":"$text"}]}}]}""" + "\n\n"
    private fun finish(reason: String = "STOP") = """data: {"candidates":[{"finishReason":"$reason"}]}""" + "\n\n"

    private suspend fun withProvider(body: String, status: HttpStatusCode = HttpStatusCode.OK,
                                     connected: Boolean = true, block: suspend (GeminiStreamingMentorProvider) -> Unit) {
        val client = GeminiHttpClientFactory.create(MockEngine { respond(body, status, headers) })
        try { block(GeminiStreamingMentorProvider(client, ConnectivityChecker { connected })) }
        finally { client.close() }
    }

    @Test fun cumulativeEvents() = runTest {
        withProvider(chunk("Room") + chunk(" is useful.") + finish()) { provider ->
            assertEquals(listOf(MentorResponse.ContentUpdated("Room"),
                MentorResponse.ContentUpdated("Room is useful."),
                MentorResponse.Completed("Room is useful.")), provider.generateResponse(history, "key").toList())
        }
    }

    @Test fun completeStringCompatibility() = runTest {
        withProvider(chunk("Hello") + chunk(" world") + finish()) {
            assertEquals("Hello world", it.generateReply(history, "key"))
        }
    }

    @Test fun requestUsesStreamingEndpointAndHistory() = runTest {
        val client = GeminiHttpClientFactory.create(MockEngine { request ->
            assertTrue(request.url.encodedPath.endsWith(":streamGenerateContent"))
            assertEquals("sse", request.url.parameters["alt"])
            assertEquals("key", request.headers["x-goog-api-key"])
            assertTrue(request.headers[HttpHeaders.Accept].orEmpty().contains("text/event-stream"))
            assertTrue(request.body.toByteArray().decodeToString().contains("What is Room?"))
            respond(chunk("Answer") + finish(), headers = headers)
        })
        try { GeminiStreamingMentorProvider(client, ConnectivityChecker { true }).generateResponse(history, "key").toList() }
        finally { client.close() }
    }

    @Test fun incompleteAndMalformedStreamsNeverComplete() = runTest {
        for (body in listOf(chunk("Partial"), "data: invalid\n\n", finish())) {
            withProvider(body) { provider ->
                val events = mutableListOf<MentorResponse>()
                val failure = runCatching { provider.generateResponse(history, "key").toList(events) }.exceptionOrNull()
                assertTrue(failure is ProviderFailure.Protocol)
                assertFalse(events.any { it is MentorResponse.Completed })
            }
        }
    }

    @Test fun truncatedAndBlockedResponsesFail() = runTest {
        withProvider(chunk("Partial") + finish("MAX_TOKENS")) {
            assertTrue(runCatching { it.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.ResponseTruncated)
        }
        withProvider(finish("SAFETY")) {
            assertTrue(runCatching { it.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.ContentBlocked)
        }
    }

    @Test fun httpErrorsAreClassified() = runTest {
        withProvider("{}", HttpStatusCode.Unauthorized) {
            assertTrue(runCatching { it.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.Authentication)
        }
        withProvider("{}", HttpStatusCode.TooManyRequests) {
            assertTrue(runCatching { it.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.RateLimited)
        }
        withProvider("{}", HttpStatusCode.InternalServerError) {
            assertTrue(runCatching { it.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.ServerError)
        }
    }

    @Test fun offlineAndMissingKeyNeverContactServer() = runTest {
        val client = GeminiHttpClientFactory.create(MockEngine { error("Unexpected HTTP request") })
        try {
            val offline = GeminiStreamingMentorProvider(client, ConnectivityChecker { false })
            val online = GeminiStreamingMentorProvider(client, ConnectivityChecker { true })
            assertTrue(runCatching { offline.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.Offline)
            assertTrue(runCatching { online.generateReply(history, "") }.exceptionOrNull() is ProviderFailure.Authentication)
        } finally { client.close() }
    }
}
