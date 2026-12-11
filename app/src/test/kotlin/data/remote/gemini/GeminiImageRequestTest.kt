package data.remote.gemini

import domain.model.ImageAttachment
import domain.model.Message
import domain.model.Role
import domain.model.identity.MessageId
import domain.provider.MentorResponse
import domain.provider.ProviderFailure
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import platform.connectivity.ConnectivityChecker

class GeminiImageRequestTest {
    private val image = ImageAttachment("11111111-1111-1111-1111-111111111111", "photo.png", "image/png", 3, "0".repeat(64), 1, 1)
    private val bytes = byteArrayOf(1, 2, 3)
    private val history = listOf(
        Message(MessageId("u1"), Role.USER, "Describe", 0, image),
        Message(MessageId("m1"), Role.MODEL, "First reply", 1),
        Message(MessageId("u2"), Role.USER, "", 2, image),
    )

    private fun assertRequest(body: String) {
        val contents = Json.parseToJsonElement(body).jsonObject.getValue("contents").jsonArray
        assertEquals(3, contents.size)
        assertEquals(listOf("user", "model", "user"), contents.map { it.jsonObject.getValue("role").jsonPrimitive.content })
        val parts = contents[0].jsonObject.getValue("parts").jsonArray
        assertEquals("Describe", parts[0].jsonObject.getValue("text").jsonPrimitive.content)
        val inline = parts[1].jsonObject.getValue("inline_data").jsonObject
        assertEquals("image/png", inline.getValue("mime_type").jsonPrimitive.content)
        assertEquals("AQID", inline.getValue("data").jsonPrimitive.content)
        assertFalse(parts[1].jsonObject.containsKey("text"))
        val last = contents[2].jsonObject.getValue("parts").jsonArray
        assertEquals(1, last.size)
        assertFalse(last.single().jsonObject.containsKey("text"))
        assertEquals(inline, last.single().jsonObject.getValue("inline_data"))
    }

    @Test fun streamingProviderSerializesImagesAtRequestTime() = runTest {
        val client = GeminiHttpClientFactory.create(MockEngine { request ->
            assertTrue(request.url.encodedPath.endsWith(":streamGenerateContent"))
            assertRequest(request.body.toByteArray().decodeToString())
            respond("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Answer\"}]},\"finishReason\":\"STOP\"}]}\n\n",
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val provider = GeminiStreamingMentorProvider(client, ConnectivityChecker { true }, imageReader = { bytes })
            assertEquals(listOf(MentorResponse.ContentUpdated("Answer"), MentorResponse.Completed("Answer")),
                provider.generateResponse(history, "test-key").toList())
        } finally { client.close() }
    }

    @Test fun completeProviderSerializesSameImageParts() = runTest {
        val client = GeminiHttpClientFactory.create(MockEngine { request ->
            assertTrue(request.url.encodedPath.endsWith(":generateContent"))
            assertRequest(request.body.toByteArray().decodeToString())
            respond("""{"candidates":[{"content":{"parts":[{"text":"Answer"}]},"finishReason":"STOP"}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val provider = GeminiMentorProvider(client, ConnectivityChecker { true }, imageReader = { bytes })
            assertEquals("Answer", provider.generateReply(history, "test-key"))
        } finally { client.close() }
    }

    @Test fun missingImageOrOversizedHistoryNeverContactsHttp() = runTest {
        var calls = 0
        val client = GeminiHttpClientFactory.create(MockEngine { calls++; error("Unexpected HTTP") })
        try {
            val sse = GeminiStreamingMentorProvider(client, ConnectivityChecker { true }, imageReader = { error("Missing file") })
            val complete = GeminiMentorProvider(client, ConnectivityChecker { true }, imageReader = { error("Missing file") })
            assertTrue(runCatching { sse.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.LocalAttachment)
            assertTrue(runCatching { complete.generateReply(history, "key") }.exceptionOrNull() is ProviderFailure.LocalAttachment)
            val large = image.copy(byteCount = ImageAttachment.MAX_BYTES)
            val excessive = history.filter { it.role == Role.USER }.map { it.copy(attachment = large) }
            var reads = 0
            assertTrue(runCatching { GeminiMessageMapper.toRequest(excessive) { reads++; bytes } }.exceptionOrNull() is ProviderFailure.LocalAttachment)
            assertEquals(0, reads)
            assertEquals(0, calls)
        } finally { client.close() }
    }
}
