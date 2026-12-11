package domain.repository

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.identity.ConversationId
import java.util.UUID

class InMemoryConversationRepository : ConversationRepository {

    private val items = mutableStateListOf<Conversation>()

    private val selection =
        mutableStateOf<ConversationId?>(null)

    private val metadata =
        mutableStateMapOf<ConversationId, ConversationMetadata>()

    override val conversations: List<Conversation>
        get() = items

    override val activeId: ConversationId?
        get() = selection.value

    override val conversationMetadata: Map<ConversationId, ConversationMetadata>
        get() = metadata

    override suspend fun initialize() = Unit

    override fun find(id: ConversationId): Conversation? =
        items.firstOrNull { it.id == id }

    override suspend fun create(): Conversation {
        val conversation = Conversation(
            ConversationId(UUID.randomUUID().toString())
        )

        val now = System.currentTimeMillis()

        items.add(0, conversation)

        metadata[conversation.id] = ConversationMetadata(
            conversationId = conversation.id,
            lastActivityAt = now
        )

        selection.value = conversation.id

        return conversation
    }

    // History organization

    override suspend fun rename(
        id: ConversationId,
        title: String
    ) {
        val normalizedTitle = title.trim()

        require(normalizedTitle.isNotBlank()) {
            "Conversation title cannot be blank"
        }

        val current = checkNotNull(metadata[id]) {
            "Unknown conversation"
        }

        metadata[id] = current.copy(
            customTitle = normalizedTitle
        )
    }

    override suspend fun setPinned(
        id: ConversationId,
        isPinned: Boolean
    ) {
        val current = checkNotNull(metadata[id]) {
            "Unknown conversation"
        }

        metadata[id] = current.copy(
            isPinned = isPinned
        )
    }

    // Conversation management

    override suspend fun activate(
        id: ConversationId
    ): Boolean {
        if (find(id) == null) return false

        selection.value = id

        return true
    }

    override suspend fun save(conversation: Conversation) {
        val index = items.indexOfFirst {
            it.id == conversation.id
        }

        require(index >= 0) {
            "Unknown conversation"
        }

        val current = checkNotNull(metadata[conversation.id]) {
            "Missing conversation metadata"
        }

        items.removeAt(index)
        items.add(0, conversation)

        metadata[conversation.id] = current.copy(
            lastActivityAt = System.currentTimeMillis()
        )
    }

    override suspend fun delete(id: ConversationId) {
        items.removeAll { it.id == id }

        metadata.remove(id)

        if (selection.value == id) {
            selection.value = null
        }

    }

    override suspend fun leaveActive() {
        selection.value = null
    }

    override fun resumableId(): ConversationId? =
        activeId?.takeIf { find(it) != null }
}
