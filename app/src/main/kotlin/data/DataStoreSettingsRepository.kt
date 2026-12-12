package data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import domain.provider.*
import domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Key and model catalog are global; generation choices are keyed by conversation ID. */
class DataStoreSettingsRepository(
    private val store: DataStore<Preferences>,
    private val discoverModels: (suspend (String) -> Set<String>)? = null,
) : SettingsRepository {
    private companion object {
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val CATALOG = stringSetPreferencesKey("gemini_model_catalog")
        fun modelKey(id: String) = stringPreferencesKey("gemini_model_$id")
        fun reasoningKey(id: String) = stringPreferencesKey("gemini_reasoning_$id")
    }
    // Serialize key replacement, removal and refresh, including the remote check.
    private val keyMutex = Mutex()
    override val hasApiKey: Flow<Boolean> = store.data
        .map { !it[GEMINI_API_KEY].isNullOrBlank() }.distinctUntilChanged()
    override val availableModels: Flow<Set<String>?> = store.data.map { it[CATALOG] }.distinctUntilChanged()
    override fun generationPreferences(conversationId: String) = store.data
        .map { readGeneration(it, conversationId) }.distinctUntilChanged()
    override suspend fun getApiKey(): String? = store.data.first()[GEMINI_API_KEY]
    override suspend fun getProviderConfiguration(conversationId: String?): ProviderConfiguration? {
        val snapshot = store.data.first()
        val key = snapshot[GEMINI_API_KEY]?.takeIf { it.isNotBlank() } ?: return null
        val prefs = readGeneration(snapshot, conversationId)
        if (!prefs.canGenerate) throw ProviderFailure.ModelUnavailable
        return ProviderConfiguration(key, prefs.options)
    }
    override suspend fun saveApiKey(value: String) {
        val key = value.trim()
        require(key.isNotBlank()) { "API key must not be blank" }
        keyMutex.withLock {
            // Production supplies GeminiModelCatalog. Null is for legacy local-storage tests only.
            val ids = discoverModels?.let { checkedCatalog(it(key)) }
            // No write before the remote call succeeds. Commit key and catalog atomically.
            store.edit { p ->
                p[GEMINI_API_KEY] = key
                if (ids == null) p.remove(CATALOG) else p[CATALOG] = ids
            }
        }
    }
    override suspend fun removeApiKey() {
        keyMutex.withLock { store.edit { p -> p.remove(GEMINI_API_KEY); p.remove(CATALOG) } }
    }
    override suspend fun refreshModelCatalog(): Set<String> = keyMutex.withLock {
        val key = getApiKey()?.takeIf { it.isNotBlank() } ?: throw ProviderFailure.Authentication
        val ids = checkedCatalog(checkNotNull(discoverModels)(key))
        store.edit { p -> p[CATALOG] = ids }
        ids
    }
    override suspend fun selectModel(conversationId: String, id: String) {
        store.edit { p ->
            check(!p[GEMINI_API_KEY].isNullOrBlank())
            writeOptions(p, conversationId, readGeneration(p, conversationId).selectModel(id).options)
        }
    }
    override suspend fun selectReasoning(conversationId: String, effort: ReasoningEffort) {
        store.edit { p ->
            check(!p[GEMINI_API_KEY].isNullOrBlank())
            writeOptions(p, conversationId, readGeneration(p, conversationId).selectReasoning(effort).options)
        }
    }
    override suspend fun copyGenerationOptions(sourceId: String, targetId: String) {
        require(sourceId != targetId)
        store.edit { p -> writeOptions(p, targetId, readGeneration(p, sourceId).options) }
    }
    override suspend fun removeGenerationOptions(conversationId: String) {
        store.edit { p -> p.remove(modelKey(conversationId)); p.remove(reasoningKey(conversationId)) }
    }
    private fun readGeneration(p: Preferences, id: String?): GenerationPreferences {
        val model = id?.let { p[modelKey(it)] }?.takeIf { it in GeminiModelPolicy.modelIds }
        val effort = ReasoningEffort.entries.firstOrNull { it.name == id?.let { key -> p[reasoningKey(key)] } }
            ?: ReasoningEffort.AUTO
        return conversationPreferences(model?.let { GenerationOptions(it, effort) }, p[CATALOG])
    }
    private fun writeOptions(p: MutablePreferences, id: String, options: GenerationOptions) {
        require(id.isNotBlank()); p[modelKey(id)] = options.modelId; p[reasoningKey(id)] = options.reasoning.name
    }
    private fun checkedCatalog(ids: Set<String>): Set<String> = ids.intersect(GeminiModelPolicy.modelIds)
        .also { if (it.isEmpty()) throw NoCompatibleModels() }
}
