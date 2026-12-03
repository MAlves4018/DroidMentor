package ui.chat

import androidx.lifecycle.viewModelScope
import data.InMemorySettingsRepository
import domain.model.Message
import domain.provider.MentorProvider
import domain.provider.MentorResponse
import domain.provider.ProviderFailure
import ui.chat.model.ChatErrorKind
import kotlinx.coroutines.flow.Flow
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
class ActiveChatStreamingRegressionTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test fun invalidOrFailedStreamsNeverPersistModelMessage() = runTest {
        val streams: List<Flow<MentorResponse>> = listOf(
            flow { emit(MentorResponse.ContentUpdated("Partial")) },
            flow { emit(MentorResponse.Completed("Final")); emit(MentorResponse.Completed("Duplicate")) },
            flow { emit(MentorResponse.Completed("Final")); emit(MentorResponse.ContentUpdated("Late")) },
            flow { emit(MentorResponse.Completed(" ")) },
            flow { emit(MentorResponse.Completed("Final")); throw ProviderFailure.Protocol() },
            flow { emit(MentorResponse.ContentUpdated("Partial")); throw ProviderFailure.Protocol() }
        )
        for (stream in streams) {
            val repository = FakeConversationRepository()
            val id = repository.create().id
            val settings = InMemorySettingsRepository()
            settings.saveApiKey("key")
            val provider = object : MentorProvider {
                override suspend fun generateReply(history: List<Message>, apiKey: String): String = error("Wrong operation")
                override fun generateResponse(history: List<Message>, apiKey: String) = stream
            }
            val vm = ActiveChatViewModel(id, repository, settings, SendMessageUseCase(provider, settings))
            try {
                runCurrent()
                vm.onAction(ActiveChatAction.DraftChanged("Question"))
                vm.onAction(ActiveChatAction.SendClicked)
                runCurrent()
                assertEquals(listOf("Question"), repository.find(id)!!.messages.map { it.content })
                assertEquals("", vm.uiState.value.streamingText)
                assertEquals(ChatErrorKind.PROTOCOL, (vm.uiState.value.requestState as ChatRequestState.Error).kind)
            } finally { vm.viewModelScope.cancel() }
        }
    }
}
