package domain.usecase

import data.InMemorySettingsRepository
import domain.model.Message
import domain.model.Role
import domain.model.identity.MessageId
import domain.provider.*
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class GenerationOptionsUseCaseTest {
    @Test fun conversationsAndBranchAreIndependentAndBothPathsUseSelectedOptions() = runTest {
        val firstModel = GeminiModelPolicy.DEFAULT_MODEL
        val secondModel = "gemini-2.5-flash"
        val repo = InMemorySettingsRepository { setOf(firstModel, secondModel) }
        repo.saveApiKey("fake-key")
        repo.selectReasoning("A", ReasoningEffort.HIGH)
        repo.selectModel("B", secondModel); repo.selectReasoning("B", ReasoningEffort.MEDIUM)
        repo.copyGenerationOptions("A", "branch"); repo.selectReasoning("branch", ReasoningEffort.LOW)
        val seen = mutableListOf<GenerationOptions>()
        val provider = object : MentorProvider {
            override suspend fun generateReply(history: List<Message>, apiKey: String): String = error("Old path")
            override suspend fun generateReply(history: List<Message>, apiKey: String, options: GenerationOptions): String {
                assertEquals("fake-key", apiKey); seen.add(options); return "Answer"
            }
            override fun generateResponse(history: List<Message>, apiKey: String, options: GenerationOptions) = flow {
                emit(MentorResponse.Completed(generateReply(history, apiKey, options)))
            }
        }
        val useCase = SendMessageUseCase(provider, repo)
        val history = listOf(Message(MessageId("u1"), Role.USER, "Hello", 0L))
        assertEquals("Answer", useCase(history, "A"))
        assertEquals(listOf(MentorResponse.Completed("Answer")), useCase.generateResponse(history, "B").toList())
        assertEquals("Answer", useCase(history, "branch"))
        assertEquals(listOf(GenerationOptions(firstModel, ReasoningEffort.HIGH),
            GenerationOptions(secondModel, ReasoningEffort.MEDIUM), GenerationOptions(firstModel, ReasoningEffort.LOW)), seen)
        repo.removeGenerationOptions("A"); assertEquals(GenerationOptions(), repo.getProviderConfiguration("A")!!.options)
        assertEquals(GenerationOptions(secondModel, ReasoningEffort.MEDIUM), repo.getProviderConfiguration("B")!!.options)
    }
}
