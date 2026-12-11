package data.repository

import androidx.compose.runtime.mutableStateOf
import data.local.room.DroidMentorDatabase
import data.local.room.RoomConversationStore
import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.Project
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.model.identity.ProjectId
import domain.repository.ConversationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

class RoomConversationRepository(
    database: DroidMentorDatabase
) : ConversationRepository {

    private val store = RoomConversationStore(database)
    private val mutex = Mutex()

    private val snapshot = mutableStateOf(
        RoomConversationStore.Snapshot(
            conversations = emptyList(),
            active = null,
            nextSequences = emptyMap(),
            metadata = emptyMap(),
            projects = emptyList()
        )
    )

    override val conversations: List<Conversation>
        get() = snapshot.value.conversations

    override val activeId: ConversationId?
        get() = snapshot.value.active

    override val conversationMetadata: Map<ConversationId, ConversationMetadata>
        get() = snapshot.value.metadata

    override val projects: List<Project>
        get() = snapshot.value.projects

    override val supportsBranching: Boolean
        get() = true

    override fun find(id: ConversationId): Conversation? =
        conversations.firstOrNull { it.id == id }

    override fun nextSequence(conversation: Conversation): Long =
        maxOf(
            conversation.nextSequence,
            snapshot.value.nextSequences[conversation.id] ?: 0L
        )

    override fun resumableId(): ConversationId? =
        activeId?.takeIf { find(it) != null }

    override suspend fun initialize() {
        mutex.withLock {
            refresh()
        }
    }

    // Project organization

    override suspend fun createProject(name: String): Project =
        writeAndRefresh {
            store.createProject(name)
        }

    override suspend fun renameProject(
        id: ProjectId,
        name: String
    ): Unit = writeAndRefresh {
        store.renameProject(id, name)
    }

    override suspend fun deleteProject(
        id: ProjectId
    ): Unit = writeAndRefresh {
        store.deleteProject(id)
    }

    override suspend fun createInProject(
        projectId: ProjectId
    ): Conversation = writeAndRefresh {
        store.createInProject(projectId)
    }

    override suspend fun moveToProject(
        conversationId: ConversationId,
        projectId: ProjectId?
    ): Unit = writeAndRefresh {
        store.moveToProject(conversationId, projectId)
    }

    // History organization

    override suspend fun rename(
        id: ConversationId,
        title: String
    ): Unit = writeAndRefresh {
        store.rename(id, title)
    }

    override suspend fun setPinned(
        id: ConversationId,
        isPinned: Boolean
    ): Unit = writeAndRefresh {
        store.setPinned(id, isPinned)
    }

    // Conversation management

    override suspend fun create(): Conversation =
        writeAndRefresh {
            store.create()
        }

    override suspend fun activate(
        id: ConversationId
    ): Boolean = mutex.withLock {
        store.activate(id).also {
            if (it) refresh()
        }
    }

    override suspend fun save(conversation: Conversation) {
        writeAndRefresh {
            store.change(conversation.id) {
                it.save(conversation)
            }
        }
    }

    override suspend fun rewriteUserMessage(
        conversationId: ConversationId,
        messageId: MessageId,
        replacementText: String
    ): Conversation = writeAndRefresh {
        store.change(conversationId) {
            it.rewrite(
                conversationId,
                messageId,
                replacementText
            ) {
                MessageId(UUID.randomUUID().toString())
            }
        }
    }

    override suspend fun branchFrom(
        expected: Conversation,
        target: MessageId
    ): Conversation = writeAndRefresh {
        store.fork(expected, target)
    }

    override suspend fun delete(id: ConversationId) =
        writeAndRefresh {
            store.delete(id)
        }

    override suspend fun leaveActive() =
        writeAndRefresh {
            store.leaveActive()
        }

    // Synchronization

    private suspend fun <T> writeAndRefresh(
        operation: suspend () -> T
    ): T = mutex.withLock {
        val result = operation()
        refresh()
        result
    }

    private suspend fun refresh() {
        val loaded = store.load()

        withContext(Dispatchers.Main.immediate) {
            snapshot.value = loaded
        }
    }
}