package domain.usecase

import domain.model.Message
import domain.provider.MentorProvider
import domain.provider.MentorResponse
import domain.provider.ProviderFailure
import domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * A single stateless provider request.
 * Conversation writes remain in the chat state holder.
 */
class SendMessageUseCase(
    private val provider: MentorProvider,
    private val settings: SettingsRepository,
) {

    // Existing complete-response operation.
    suspend operator fun invoke(
        history: List<Message>
    ): String {
        return provider.generateReply(
            history = history,
            apiKey = requireApiKey()
        )
    }

    // Provider-independent response events.
    fun generateResponse(
        history: List<Message>
    ): Flow<MentorResponse> = flow {

        val key = requireApiKey()

        emitAll(
            provider.generateResponse(
                history = history,
                apiKey = key
            )
        )
    }

    private suspend fun requireApiKey(): String {
        return settings.getApiKey()
            ?.takeIf { it.isNotBlank() }
            ?: throw ProviderFailure.Authentication
    }
}
