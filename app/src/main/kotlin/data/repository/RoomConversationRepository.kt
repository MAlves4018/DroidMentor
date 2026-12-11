package data.repository

import androidx.compose.runtime.mutableStateOf
import data.local.image.ImageFileStore
import data.local.room.DroidMentorDatabase
import data.local.room.RoomConversationStore
import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.ImageAttachment
import domain.repository.ImageAttachmentRepository
import domain.repository.ImageSource
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.repository.ConversationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

class RoomConversationRepository(
    database: DroidMentorDatabase,
    private val imageFiles: ImageFileStore? = null,
) : ConversationRepository, ImageAttachmentRepository {

    private val store = RoomConversationStore(database)
    private val mutex = Mutex()

    private val snapshot = mutableStateOf(
        RoomConversationStore.Snapshot(
            conversations = emptyList(),
            active = null,
            nextSequences = emptyMap(),
            metadata = emptyMap()
        )
    )

    override val conversations: List<Conversation>
        get() = snapshot.value.conversations

    override val activeId: ConversationId?
        get() = snapshot.value.active

    override val conversationMetadata: Map<ConversationId, ConversationMetadata>
        get() = snapshot.value.metadata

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
            sweepImages()
        }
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
            store.change(conversation.id, consumeDraft = true) {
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
        sweepImages()
        result
    }

    private suspend fun refresh() {
        val loaded = store.load()

        withContext(Dispatchers.Main.immediate) {
            snapshot.value = loaded
        }
    }

    override val imagesEnabled: Boolean get() = imageFiles != null
    override fun draftImage(id: ConversationId): ImageAttachment? = snapshot.value.drafts[id]

    override suspend fun stageImage(id: ConversationId, expected: ImageAttachment?, source: ImageSource): ImageAttachment = mutex.withLock {
        val files = requireNotNull(imageFiles)
        try {
            val image = runInterruptible(Dispatchers.IO) { files.import(source) }
            store.setDraft(id, expected, image)
            refresh()
            image
        } finally {
            // Commit may already have completed on cancellation: use durable DB references.
            withContext(NonCancellable) { sweepImages() }
        }
    }

    override suspend fun removeImage(id: ConversationId, expected: ImageAttachment) = writeAndRefresh {
        store.setDraft(id, expected, null)
    }

    private suspend fun sweepImages() {
        val files = imageFiles ?: return
        try {
            val ids = store.retainedImageIds()
            withContext(Dispatchers.IO) { files.sweep(ids) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Do not turn a committed write into an apparent failure; retry on the next write/init.
        }
    }
}
