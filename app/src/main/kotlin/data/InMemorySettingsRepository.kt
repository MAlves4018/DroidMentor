package data

import domain.provider.*
import domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemorySettingsRepository(
    private val discoverModels: (suspend (String) -> Set<String>)? = null,
) : SettingsRepository {
    private class LocalSettings(val key: String? = null, val ids: Set<String>? = null,
        val choices: Map<String, GenerationOptions> = emptyMap())
    private val state = MutableStateFlow(LocalSettings())
    private val keyMutex = Mutex()
    private fun mutate(block: (LocalSettings) -> LocalSettings) {
        synchronized(state) { state.value = block(state.value) }
    }
    override val hasApiKey = state.map { !it.key.isNullOrBlank() }.distinctUntilChanged()
    override val availableModels = state.map { it.ids }.distinctUntilChanged()
    private fun prefs(s: LocalSettings, id: String?) = conversationPreferences(s.choices[id], s.ids)
    override fun generationPreferences(conversationId: String) = state.map { prefs(it, conversationId) }.distinctUntilChanged()
    override suspend fun getApiKey(): String? = state.value.key
    override suspend fun getProviderConfiguration(conversationId: String?): ProviderConfiguration? {
        val s = state.value
        val key = s.key ?: return null
        val p = prefs(s, conversationId)
        if (!p.canGenerate) throw ProviderFailure.ModelUnavailable
        return ProviderConfiguration(key, p.options)
    }
    private fun checked(ids: Set<String>) = ids.intersect(GeminiModelPolicy.modelIds)
        .also { if (it.isEmpty()) throw NoCompatibleModels() }
    override suspend fun saveApiKey(value: String) {
        val key = value.trim(); require(key.isNotBlank())
        keyMutex.withLock {
            val ids = discoverModels?.let { checked(it(key)) }
            mutate { LocalSettings(key, ids, it.choices) }
        }
    }
    override suspend fun removeApiKey() { keyMutex.withLock { mutate { LocalSettings(choices = it.choices) } } }
    override suspend fun refreshModelCatalog(): Set<String> = keyMutex.withLock {
        val key = state.value.key ?: throw ProviderFailure.Authentication
        val ids = checked(checkNotNull(discoverModels)(key))
        mutate { LocalSettings(key, ids, it.choices) }; ids
    }
    override suspend fun selectModel(conversationId: String, id: String) {
        mutate { s -> checkNotNull(s.key); LocalSettings(s.key, s.ids,
            s.choices + (conversationId to prefs(s, conversationId).selectModel(id).options)) }
    }
    override suspend fun selectReasoning(conversationId: String, effort: ReasoningEffort) {
        mutate { s -> checkNotNull(s.key); LocalSettings(s.key, s.ids,
            s.choices + (conversationId to prefs(s, conversationId).selectReasoning(effort).options)) }
    }
    override suspend fun copyGenerationOptions(sourceId: String, targetId: String) {
        require(sourceId != targetId)
        mutate { s -> LocalSettings(s.key, s.ids, s.choices + (targetId to prefs(s, sourceId).options)) }
    }
    override suspend fun removeGenerationOptions(conversationId: String) {
        mutate { s -> LocalSettings(s.key, s.ids, s.choices - conversationId) }
    }
}
