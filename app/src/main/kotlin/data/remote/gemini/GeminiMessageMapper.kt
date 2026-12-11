package data.remote.gemini

import domain.model.Message
import domain.model.ImageAttachment
import domain.provider.ProviderFailure
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CancellationException
import domain.model.Role

/**
 * Converts DroidMentor domain messages into Gemini API DTOs.
 *
 * The mapper is responsible for:
 * - Converting domain roles into Gemini roles.
 * - Preserving the chronological conversation order.
 * - Including the complete conversation history.
 * - Adding the Android mentor system instruction.
 *
 * It does not perform HTTP requests or modify domain objects.
 */
object GeminiMessageMapper {

    private const val SYSTEM_INSTRUCTION =
        "You are DroidMentor, a senior Android development " +
                "engineer and mentor. Provide accurate, clear, and " +
                "practical guidance about Android development. " +
                "Follow modern Android best practices, explain " +
                "technical concepts clearly, and provide Kotlin " +
                "examples when appropriate."

    /**
     * Converts the complete conversation history into
     * a Gemini generateContent request.
     *
     * Messages are sorted by sequence to guarantee
     * chronological order.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun toRequest(
        history: List<Message>,
        imageReader: ((ImageAttachment) -> ByteArray)? = null,
    ): GeminiGenerateContentRequest {

        // Bound the COMPLETE request, not just the new image. Conservative JSON allowance.
        if (history.any { it.attachment != null }) {
            val bytes = history.sumOf { message ->
                512L + 6L * message.content.length + (message.attachment?.let { 4L * ((it.byteCount + 2) / 3) } ?: 0L)
            } + 8192L
            if (bytes > 16_000_000L) throw ProviderFailure.LocalAttachment("Image history exceeds request limit")
        }
        val contents = history
            .sortedBy { it.sequence }
            .map { message ->
                GeminiContent(
                    role = message.role.toGeminiRole(),
                    parts = buildList {
                        if (message.content.isNotBlank()) add(GeminiPart(text = message.content))
                        message.attachment?.let { attachment ->
                            val bytes = try {
                                requireNotNull(imageReader)(attachment).also { require(it.size.toLong() == attachment.byteCount) }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { throw ProviderFailure.LocalAttachment("Image is missing or unreadable") }
                            add(GeminiPart(inlineData = GeminiInlineData(attachment.mimeType,
                                Base64.Default.encode(bytes))))
                        }
                    }
                )
            }

        return GeminiGenerateContentRequest(
            systemInstruction = GeminiContent(
                parts = listOf(
                    GeminiPart(text = SYSTEM_INSTRUCTION)
                )
            ),
            contents = contents
        )
    }

    /**
     * Maps DroidMentor roles to Gemini API roles.
     */
    private fun Role.toGeminiRole(): String =
        when (this) {
            Role.USER -> "user"
            Role.MODEL -> "model"
        }
}
