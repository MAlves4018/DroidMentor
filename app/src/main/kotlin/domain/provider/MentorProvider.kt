package domain.provider

import domain.model.Message
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Ordered local history, current BYOK key, immutable generation options. */
interface MentorProvider {
    suspend fun generateReply(history: List<Message>, apiKey: String): String

    fun generateResponse(history: List<Message>, apiKey: String): Flow<MentorResponse> = flow {
        emit(MentorResponse.Completed(text = generateReply(history, apiKey)))
    }

    // Default adapters preserve existing simple/fake providers. Gemini overrides both.
    suspend fun generateReply(history: List<Message>, apiKey: String, options: GenerationOptions): String =
        generateReply(history, apiKey)

    fun generateResponse(history: List<Message>, apiKey: String, options: GenerationOptions): Flow<MentorResponse> =
        generateResponse(history, apiKey)
}
