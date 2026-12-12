package domain.provider

enum class ReasoningEffort { AUTO, LOW, MEDIUM, HIGH }

/** Immutable settings for one request; saved per conversation in Preferences DataStore. */
data class GenerationOptions(
    val modelId: String = GeminiModelPolicy.DEFAULT_MODEL,
    val reasoning: ReasoningEffort = ReasoningEffort.AUTO,
)

/** Deliberately curated text-output, image-input models. Catalog membership is checked separately. */
object GeminiModelPolicy {
    const val DEFAULT_MODEL = "gemini-3.1-flash-lite"
    private val allLevels = ReasoningEffort.entries.toSet()
    private val budgets = setOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro")
    private val levelModels = setOf(
        DEFAULT_MODEL, "gemini-3-flash-preview", "gemini-3.1-pro-preview",
        "gemini-3.5-flash-lite", "gemini-3.5-flash", "gemini-3.6-flash",
        "gemini-3.7-flash", "gemini-3.8-flash",
    )
    val modelIds: Set<String> = levelModels + budgets + "gemini-3-pro-preview"

    fun reasoningLevels(modelId: String): Set<ReasoningEffort> = when (modelId) {
        "gemini-3-pro-preview" -> setOf(ReasoningEffort.AUTO, ReasoningEffort.LOW, ReasoningEffort.HIGH)
        in modelIds -> allLevels
        else -> setOf(ReasoningEffort.AUTO)
    }

    fun usesThinkingBudget(modelId: String): Boolean = modelId in budgets
}

/** null catalog means not yet retrieved for the current saved key; empty means no match. */
data class GenerationPreferences(
    val options: GenerationOptions = GenerationOptions(),
    val availableModelIds: Set<String>? = null,
) {
    val supportedReasoning: Set<ReasoningEffort>
        get() = if (options.modelId in availableModelIds.orEmpty()) {
            GeminiModelPolicy.reasoningLevels(options.modelId)
        } else emptySet()

    val canGenerate: Boolean get() = availableModelIds == null || options.modelId in availableModelIds

    fun withCatalog(ids: Set<String>): GenerationPreferences {
        val updated = copy(availableModelIds = ids.intersect(GeminiModelPolicy.modelIds))
        // Never silently substitute a different model. Reset only an unsupported effort.
        return if (options.reasoning == ReasoningEffort.AUTO ||
            options.reasoning in updated.supportedReasoning) updated
        else updated.copy(options = options.copy(reasoning = ReasoningEffort.AUTO))
    }

    fun selectModel(id: String): GenerationPreferences {
        require(id in availableModelIds.orEmpty() && id in GeminiModelPolicy.modelIds)
        if (id == options.modelId) return this
        return copy(options = GenerationOptions(id, ReasoningEffort.AUTO))
    }

    fun selectReasoning(effort: ReasoningEffort): GenerationPreferences {
        require(effort in supportedReasoning)
        return copy(options = options.copy(reasoning = effort))
    }
}

/** A valid listing is insufficient if none of its models can be used by this client. */
class NoCompatibleModels : Exception("No compatible Gemini models are available.")

/** Resolve defaults only for conversations without an explicit model choice. */
fun conversationPreferences(saved: GenerationOptions?, ids: Set<String>?): GenerationPreferences {
    val catalog = ids?.intersect(GeminiModelPolicy.modelIds)
    val default = GeminiModelPolicy.DEFAULT_MODEL
    val model = if (catalog != null && default !in catalog) catalog.sorted().firstOrNull() ?: default else default
    val options = saved ?: GenerationOptions(model)
    val valid = if (options.reasoning in GeminiModelPolicy.reasoningLevels(options.modelId)) options
        else options.copy(reasoning = ReasoningEffort.AUTO)
    return GenerationPreferences(valid, catalog)
}

/** Not a data class: avoid putting the secret in a generated toString(). */
class ProviderConfiguration(val apiKey: String, val options: GenerationOptions)
