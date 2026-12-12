package ui.chat

import data.InMemorySettingsRepository
import domain.model.Conversation
import domain.model.Message
import domain.model.identity.ConversationId
import domain.provider.GenerationOptions
import domain.provider.GeminiModelPolicy
import domain.provider.MentorProvider
import domain.provider.MentorResponse
import domain.provider.ReasoningEffort
import domain.usecase.SendMessageUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import test.MainDispatcherRule
import test.fakes.FakeConversationRepository
import ui.chat.model.ReasoningLevelUi

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveChatGenerationOptionsTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test fun changingOneChatDoesNotChangeOtherChatAndRequestUsesOwnChoice() = runTest {
        val default = GeminiModelPolicy.DEFAULT_MODEL
        val other = "gemini-2.5-flash"
        val settings = InMemorySettingsRepository { setOf(default, other) }
        settings.saveApiKey("fake-key")
        val seen = mutableListOf<GenerationOptions>()
        val provider = object : MentorProvider {
            override suspend fun generateReply(history: List<Message>, apiKey: String) = error("Unexpected legacy path")
            override fun generateResponse(history: List<Message>, apiKey: String, options: GenerationOptions) = flow {
                assertEquals("fake-key", apiKey)
                seen.add(options); emit(MentorResponse.Completed("Answer"))
            }
        }
        fun chat(name: String): ActiveChatViewModel {
            val id = ConversationId(name)
            val repository = FakeConversationRepository(listOf(Conversation(id)), id)
            return ActiveChatViewModel(id, repository, settings, SendMessageUseCase(provider, settings))
        }
        val a = chat("chat-a"); val b = chat("chat-b")
        runCurrent()
        a.onAction(ActiveChatAction.ModelSelected(other)); runCurrent()
        a.onAction(ActiveChatAction.ReasoningSelected(ReasoningLevelUi.HIGH)); runCurrent()
        assertEquals(other, a.uiState.value.modelId)
        assertEquals(ReasoningLevelUi.HIGH, a.uiState.value.reasoningLevel)
        assertEquals(default, b.uiState.value.modelId)
        assertEquals(ReasoningLevelUi.AUTO, b.uiState.value.reasoningLevel)
        for (vm in listOf(a, b)) {
            vm.onAction(ActiveChatAction.DraftChanged("What is Room?"))
            vm.onAction(ActiveChatAction.SendClicked); runCurrent()
        }
        assertEquals(listOf(GenerationOptions(other, ReasoningEffort.HIGH), GenerationOptions()), seen)
        val reopenedA = chat("chat-a"); runCurrent()
        assertEquals(other, reopenedA.uiState.value.modelId)
        assertEquals(ReasoningLevelUi.HIGH, reopenedA.uiState.value.reasoningLevel)
    }
}
