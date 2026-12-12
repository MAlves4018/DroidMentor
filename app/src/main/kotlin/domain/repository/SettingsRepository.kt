package domain.repository

import domain.provider.GenerationPreferences
import domain.provider.ProviderConfiguration
import domain.provider.ReasoningEffort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface SettingsRepository {
    val hasApiKey: Flow<Boolean>
    suspend fun getApiKey(): String?
    suspend fun saveApiKey(value: String)
    suspend fun removeApiKey()

    // Test doubles with no Gemini discovery preserve their legacy contract.
    val availableModels: Flow<Set<String>?> get() = flowOf(null)
    fun generationPreferences(conversationId: String): Flow<GenerationPreferences> =
        flowOf(GenerationPreferences())
    suspend fun getProviderConfiguration(conversationId: String? = null): ProviderConfiguration? =
        getApiKey()?.takeIf { it.isNotBlank() }?.let { ProviderConfiguration(it, domain.provider.GenerationOptions()) }
    suspend fun refreshModelCatalog(): Set<String> = throw UnsupportedOperationException()
    suspend fun selectModel(conversationId: String, id: String): Unit = throw UnsupportedOperationException()
    suspend fun selectReasoning(conversationId: String, effort: ReasoningEffort): Unit = throw UnsupportedOperationException()
    suspend fun copyGenerationOptions(sourceId: String, targetId: String) = Unit
    suspend fun removeGenerationOptions(conversationId: String) = Unit
}
