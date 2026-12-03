package ui.chat

import androidx.lifecycle.viewModelScope
import data.InMemorySettingsRepository
import domain.model.Message
import domain.provider.MentorProvider
import domain.provider.MentorResponse
import domain.usecase.SendMessageUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import test.MainDispatcherRule
import test.fakes.FakeConversationRepository
import ui.chat.model.ChatRequestState

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ActiveChatStreamingTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test fun partialResponseIsNotSavedAndCompletionIsSavedOnce() = runTest {
        val repository = FakeConversationRepository()
        val id = repository.create().id
        val settings = InMemorySettingsRepository()
        settings.saveApiKey("key")
        val gate = CompletableDeferred<Unit>()
        val provider = object : MentorProvider {
            override suspend fun generateReply(history: List<Message>, apiKey: String): String = error("Wrong operation")
            override fun generateResponse(history: List<Message>, apiKey: String) = flow {
                emit(MentorResponse.ContentUpdated("Partial"))
                gate.await()
                emit(MentorResponse.Completed("Final answer"))
            }
        }
        val vm = ActiveChatViewModel(id, repository, settings, SendMessageUseCase(provider, settings))
        try {
            runCurrent()
            vm.onAction(ActiveChatAction.DraftChanged("Question"))
            vm.onAction(ActiveChatAction.SendClicked)
            runCurrent()
            assertEquals("Partial", vm.uiState.value.streamingText)
            assertEquals(1, repository.find(id)!!.messages.size)
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf("Question", "Final answer"), repository.find(id)!!.messages.map { it.content })
            assertEquals("", vm.uiState.value.streamingText)
            assertEquals(ChatRequestState.Idle, vm.uiState.value.requestState)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun stopClearsPartialResponseAndRetryCompletes() = runTest {
        val repository = FakeConversationRepository()
        val id = repository.create().id
        val settings = InMemorySettingsRepository()
        settings.saveApiKey("key")
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        val provider = object : MentorProvider {
            override suspend fun generateReply(history: List<Message>, apiKey: String): String = error("Wrong operation")
            override fun generateResponse(history: List<Message>, apiKey: String) = flow {
                calls++
                emit(MentorResponse.ContentUpdated("Partial"))
                if (calls == 1) gate.await()
                emit(MentorResponse.Completed("Final"))
            }
        }
        val vm = ActiveChatViewModel(id, repository, settings, SendMessageUseCase(provider, settings))
        try {
            runCurrent()
            vm.onAction(ActiveChatAction.DraftChanged("Question"))
            vm.onAction(ActiveChatAction.SendClicked)
            runCurrent()
            assertEquals("Partial", vm.uiState.value.streamingText)
            vm.onAction(ActiveChatAction.StopClicked)
            runCurrent()
            assertEquals("", vm.uiState.value.streamingText)
            assertEquals(ChatRequestState.Stopped, vm.uiState.value.requestState)
            assertEquals(1, repository.find(id)!!.messages.size)
            vm.onAction(ActiveChatAction.RetryClicked)
            runCurrent()
            assertEquals(2, calls)
            assertEquals(listOf("Question", "Final"), repository.find(id)!!.messages.map { it.content })
        } finally { vm.viewModelScope.cancel() }
    }
}
