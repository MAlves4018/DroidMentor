package data.remote.gemini

import domain.model.Message
import domain.model.Role
import domain.model.identity.MessageId
import domain.provider.MentorResponse
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.junit.Assert.*
import org.junit.Test
import platform.connectivity.ConnectivityChecker
import java.net.ServerSocket
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class GeminiStreamingTransportTest {
    private val history = listOf(Message(MessageId("u1"), Role.USER, "Question", 0L))

    // Real HTTP/1.1 chunked response; the final chunk is gated by the test.
    private class Server : AutoCloseable {
        private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}"
        val release = CountDownLatch(1)
        val disconnected = CompletableDeferred<Unit>()
        val failure = CompletableDeferred<Throwable>()
        @Volatile private var socket: java.net.Socket? = null
        private val worker = thread(isDaemon = true) {
            try {
                server.accept().use { s ->
                    socket = s
                    s.soTimeout = 10000
                    val input = s.getInputStream().buffered()
                    fun line(): String {
                        val bytes = java.io.ByteArrayOutputStream()
                        while (true) {
                            val b = input.read()
                            if (b == -1) error("Unexpected EOF in request")
                            if (b == 10) return bytes.toString("UTF-8").trimEnd('\r')
                            bytes.write(b)
                        }
                    }
                    line()
                    var length = 0
                    while (true) {
                        val h = line()
                        if (h.isEmpty()) break
                        if (h.startsWith("Content-Length:", true)) length = h.substringAfter(':').trim().toInt()
                    }
                    repeat(length) { check(input.read() != -1) }
                    val output = s.getOutputStream()
                    fun write(value: String) { output.write(value.toByteArray(Charsets.UTF_8)); output.flush() }
                    fun chunk(value: String) {
                        write(value.toByteArray(Charsets.UTF_8).size.toString(16) + "\r\n" + value + "\r\n")
                    }
                    write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n")
                    chunk("""data: {"candidates":[{"content":{"parts":[{"text":"First"}]}}]}""" + "\n\n")
                    // Wait for either explicit release or client disconnect.
                    s.soTimeout = 100
                    while (release.count > 0) {
                        try {
                            if (input.read() == -1) { disconnected.complete(Unit); return@thread }
                        } catch (_: java.net.SocketTimeoutException) { }
                        catch (_: java.net.SocketException) { disconnected.complete(Unit); return@thread }
                    }
                    chunk("""data: {"candidates":[{"content":{"parts":[{"text":" second"}]},"finishReason":"STOP"}]}""" + "\n\n")
                    write("0\r\n\r\n")
                }
            } catch (t: Throwable) { failure.complete(t) }
        }
        override fun close() {
            release.countDown()
            socket?.close()
            server.close()
            worker.join(2000)
        }
    }

    @Test fun firstUpdateArrivesBeforeServerFinishes() = runBlocking {
        Server().use { server ->
            val client = GeminiHttpClientFactory.create()
            try {
                val provider = GeminiStreamingMentorProvider(client, ConnectivityChecker { true }, baseUrl = server.url)
                val first = CompletableDeferred<MentorResponse>()
                val events = mutableListOf<MentorResponse>()
                val job = launch {
                    provider.generateResponse(history, "key").collect {
                        events.add(it); first.complete(it)
                    }
                }
                try {
                    assertEquals(MentorResponse.ContentUpdated("First"), withTimeout(10000) { first.await() })
                    assertTrue(job.isActive)
                    assertEquals(1L, server.release.count)
                    server.release.countDown()
                    withTimeout(10000) { job.join() }
                    assertEquals(listOf(MentorResponse.ContentUpdated("First"), MentorResponse.ContentUpdated("First second"), MentorResponse.Completed("First second")), events)
                } finally { job.cancelAndJoin() }
            } finally { client.close() }
        }
    }

    @Test fun cancellationClosesHttpConnectionWithoutCompletion() = runBlocking {
        Server().use { server ->
            val client = GeminiHttpClientFactory.create()
            try {
                val provider = GeminiStreamingMentorProvider(client, ConnectivityChecker { true }, baseUrl = server.url)
                val first = CompletableDeferred<Unit>()
                val events = mutableListOf<MentorResponse>()
                val job = launch {
                    provider.generateResponse(history, "key").collect { events.add(it); first.complete(Unit) }
                }
                try {
                    withTimeout(10000) { first.await() }
                    withTimeout(10000) { job.cancelAndJoin(); server.disconnected.await() }
                    assertTrue(job.isCancelled)
                    assertEquals(listOf(MentorResponse.ContentUpdated("First")), events)
                } finally { job.cancelAndJoin() }
            } finally { client.close() }
        }
    }
}
