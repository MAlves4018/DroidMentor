package domain.usecase

import domain.model.Message
import domain.provider.MentorProvider
import domain.provider.MentorResponse
import domain.provider.ProviderFailure
import domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** Stateless request: snapshot BYOK, model and reasoning once per invocation/collection. */
class SendMessageUseCase(
    private val provider: MentorProvider,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(history: List<Message>, conversationId: String? = null): String {
        val config = settings.getProviderConfiguration(conversationId) ?: throw ProviderFailure.Authentication
        return provider.generateReply(history, config.apiKey, config.options)
    }

    fun generateResponse(history: List<Message>, conversationId: String? = null): Flow<MentorResponse> = flow {
        val config = settings.getProviderConfiguration(conversationId) ?: throw ProviderFailure.Authentication
        emitAll(provider.generateResponse(history, config.apiKey, config.options))
    }
}
