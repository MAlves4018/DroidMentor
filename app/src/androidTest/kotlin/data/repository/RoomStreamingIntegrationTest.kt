package data.repository

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import data.InMemorySettingsRepository
import data.local.room.DroidMentorDatabase
import domain.model.Message
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.provider.MentorProvider
import domain.provider.ProviderFailure
import domain.provider.MentorResponse
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.cancelAndJoin
import domain.usecase.SendMessageUseCase
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ui.chat.ActiveChatAction
import ui.chat.ActiveChatViewModel
import ui.chat.model.ChatErrorKind
import ui.chat.model.ChatRequestState

/**
 * DB-003 integration evidence, running against a real Room SQLite file on Android.
 * The provider is deliberately controlled: this tests the entire local chain
 * without making nondeterministic network calls or requiring an actual API key.
 */
@RunWith(AndroidJUnit4::class)
class RoomStreamingIntegrationTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: DroidMentorDatabase
    private lateinit var repository: RoomConversationRepository
    private var vm: ActiveChatViewModel? = null

    private fun openDatabase() {
        database = Room.databaseBuilder(
            context, DroidMentorDatabase::class.java, databaseName
        ).build()
        repository = RoomConversationRepository(database)
        runBlocking { repository.initialize() }
    }

    @Before
    fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        databaseName = "db003-chain-${UUID.randomUUID()}.db"
        openDatabase()
    }

    @After
    fun cleanup() {
        vm?.let { model -> runBlocking { model.viewModelScope.coroutineContext[kotlinx.coroutines.Job]?.cancelAndJoin() } }
        database.close()
        context.deleteDatabase(databaseName)
    }

    private fun reopen() {
        vm?.let { model -> runBlocking { model.viewModelScope.coroutineContext[kotlinx.coroutines.Job]?.cancelAndJoin() } }
        vm = null
        database.close()
        openDatabase()
    }

    private fun msg(id: String, role: Role, text: String, sequence: Long) =
        Message(MessageId(id), role, text, sequence)

    private class ControlledProvider : MentorProvider {
        data class Request(
            val history: List<Message>,
            val response: CompletableDeferred<String> = CompletableDeferred()
        )
        val requests = CopyOnWriteArrayList<Request>()

        override suspend fun generateReply(history: List<Message>, apiKey: String): String = error("Wrong operation")
        override fun generateResponse(history: List<Message>, apiKey: String) = flow {
            check(apiKey == "local-test-key")
            val request = Request(history.toList())
            requests.add(request)
            emit(MentorResponse.ContentUpdated("Partial answer"))
            emit(MentorResponse.Completed(request.response.await()))
        }
    }

    private fun startViewModel(id: ConversationId, provider: ControlledProvider): ActiveChatViewModel {
        val settings = InMemorySettingsRepository()
        runBlocking { settings.saveApiKey("local-test-key") }
        return ActiveChatViewModel(
            conversationId = id,
            repository = repository,
            settingsRepository = settings,
            sendMessageUseCase = SendMessageUseCase(provider, settings),
        ).also { vm = it }
    }

    private fun action(action: ActiveChatAction) {
        val model = requireNotNull(vm)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            model.onAction(action)
        }
    }

    private fun awaitCondition(label: String, predicate: () -> Boolean) {
        val limit = SystemClock.uptimeMillis() + 10_000L
        while (SystemClock.uptimeMillis() < limit) {
            if (predicate()) return
            SystemClock.sleep(25L)
        }
        throw AssertionError("Timed out while waiting for: $label")
    }

    private fun seed(): ConversationId = runBlocking {
        val id = repository.create().id
        repository.save(
            requireNotNull(repository.find(id))
                .append(msg("u1", Role.USER, "First question", 0L))
                .append(msg("a1", Role.MODEL, "First answer", 1L))
                .append(msg("u2", Role.USER, "Second question", 2L))
                .append(msg("a2", Role.MODEL, "OBSOLETE answer", 3L))
        )
        id
    }

    private fun confirmEditSecondMessage() {
        action(ActiveChatAction.EditMessageClicked("u2"))
        action(ActiveChatAction.EditDraftChanged("Updated second question"))
        action(ActiveChatAction.SaveEditClicked)
        action(ActiveChatAction.ConfirmRewriteClicked)
    }

    @Test fun rewriteStreamsOnlyEditedHistoryAndPersistsFinalAnswer() {
        val id = seed()
        val provider = ControlledProvider()
        val model = startViewModel(id, provider)
        confirmEditSecondMessage()
        awaitCondition("partial rewrite") { model.uiState.value.streamingText == "Partial answer" }
        val expected = listOf("First question", "First answer", "Updated second question")
        assertEquals(expected, provider.requests.single().history.map { it.content })
        assertEquals(expected, repository.find(id)!!.messages.map { it.content })
        assertEquals(expected, runBlocking { database.messageDao().findByConversationId(id.value).map { it.content } })
        provider.requests.single().response.complete("Regenerated answer")
        awaitCondition("completion") { model.uiState.value.requestState == ChatRequestState.Idle }
        reopen()
        assertEquals(expected + "Regenerated answer", repository.find(id)!!.messages.map { it.content })
    }

    @Test fun branchStreamsItsOwnPathAndEditPreservesOtherConversation() {
        val id = seed()
        val original = requireNotNull(repository.find(id))
        val provider = ControlledProvider()
        val model = startViewModel(id, provider)
        action(ActiveChatAction.BranchMessageClicked("u2"))
        awaitCondition("branch created") { !model.uiState.value.changingBranch && repository.conversations.size == 2 }
        val branch = repository.conversations.single { it.id != id }
        assertEquals(original.messages.take(3), branch.messages)
        assertEquals(original, repository.find(id))
        assertEquals(4, runBlocking { database.messageDao().findAll().size })
        assertTrue(provider.requests.isEmpty()) // Fork is local, with no automatic generation.
        reopen()
        runBlocking { assertTrue(repository.activate(branch.id)) }
        val branchModel = startViewModel(branch.id, provider)
        awaitCondition("awaiting reply") { branchModel.uiState.value.requestState == ChatRequestState.AwaitingReply }
        action(ActiveChatAction.RetryClicked)
        awaitCondition("streaming branch") { branchModel.uiState.value.streamingText == "Partial answer" }
        assertEquals(branch.messages, provider.requests.single().history)
        assertEquals(original, repository.find(id))
        provider.requests.single().response.complete("Branch answer")
        awaitCondition("branch complete") { branchModel.uiState.value.requestState == ChatRequestState.Idle }
        val completedBranch = requireNotNull(repository.find(branch.id))
        assertEquals(listOf("Branch answer"), runBlocking { database.messageDao().findByConversationId(branch.id.value).map { it.content } })
        reopen()
        assertEquals(completedBranch, repository.find(branch.id))
        runBlocking { assertTrue(repository.activate(id)) }
        val originalModel = startViewModel(id, provider)
        confirmEditSecondMessage()
        awaitCondition("edited original") { originalModel.uiState.value.streamingText == "Partial answer" }
        assertEquals("Updated second question", provider.requests[1].history.last().content)
        assertTrue(provider.requests[1].history.last().id.value != "u2") // Shared edit copies only this message.
        provider.requests[1].response.complete("Edited answer")
        awaitCondition("edit complete") { originalModel.uiState.value.requestState == ChatRequestState.Idle }
        reopen()
        assertEquals(completedBranch, repository.find(branch.id))
        assertEquals("Edited answer", repository.find(id)!!.messages.last().content)
        assertFalse(runBlocking { database.messageDao().findByConversationId(id.value).any { it.id == "a2" } })
    }

    @Test fun stopDuringStreamingDoesNotPersistPartialAnswerAfterReopen() {
        val id = runBlocking { repository.create().id }
        val provider = ControlledProvider()
        val model = startViewModel(id, provider)
        action(ActiveChatAction.DraftChanged("Question"))
        action(ActiveChatAction.SendClicked)
        awaitCondition("partial response") { model.uiState.value.streamingText == "Partial answer" }
        assertEquals(listOf("Question"), runBlocking { database.messageDao().findByConversationId(id.value).map { it.content } })
        action(ActiveChatAction.StopClicked)
        awaitCondition("stopped") { model.uiState.value.requestState == ChatRequestState.Stopped }
        assertEquals("", model.uiState.value.streamingText)
        provider.requests.single().response.complete("Late answer")
        reopen()
        assertEquals(listOf("Question"), repository.find(id)!!.messages.map { it.content })
    }
}
