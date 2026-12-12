package data.remote.gemini

import domain.provider.GenerationOptions
import domain.provider.GeminiModelPolicy
import domain.provider.ReasoningEffort
import domain.provider.ProviderFailure
import kotlinx.serialization.Serializable

@Serializable
data class GeminiGenerationConfig(val thinkingConfig: GeminiThinkingConfig)

@Serializable
data class GeminiThinkingConfig(
    val thinkingLevel: String? = null,
    val thinkingBudget: Int? = null,
)

internal fun GenerationOptions.toGeminiGenerationConfig(): GeminiGenerationConfig? {
    // Auto preserves the original request body and the model's own default.
    if (reasoning == ReasoningEffort.AUTO) return null
    if (reasoning !in GeminiModelPolicy.reasoningLevels(modelId)) throw ProviderFailure.Protocol()
    val thinking = if (GeminiModelPolicy.usesThinkingBudget(modelId)) {
        val budget = when (reasoning) {
            ReasoningEffort.LOW -> 1024
            ReasoningEffort.MEDIUM -> 4096
            ReasoningEffort.HIGH -> 8192
            ReasoningEffort.AUTO -> error("Auto must omit the config")
        }
        GeminiThinkingConfig(thinkingBudget = budget)
    } else GeminiThinkingConfig(thinkingLevel = reasoning.name)
    return GeminiGenerationConfig(thinking)
}
