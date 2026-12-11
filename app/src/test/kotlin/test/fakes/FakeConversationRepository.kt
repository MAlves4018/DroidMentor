package test.fakes

import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.identity.ConversationId
import domain.repository.ConversationRepository

/** Deterministic, dependency-free fake shared by presentation tests. */
class FakeConversationRepository(
    initialConversations: List<Conversation> = emptyList(),
    initialActiveId: ConversationId? = null,
) : ConversationRepository {

    private val entries = initialConversations.toMutableList()
    private var selection = initialActiveId

    private var nextId = 0
    private var timestamp = initialConversations.size.toLong()

    private val metadata = initialConversations
        .mapIndexed { index, conversation ->
            conversation.id to ConversationMetadata(
                conversationId = conversation.id,
                lastActivityAt = (initialConversations.size - index).toLong()
            )
        }
        .toMap()
        .toMutableMap()

    init {
        require(entries.map { it.id }.distinct().size == entries.size)
        require(initialActiveId == null || entries.any { it.id == initialActiveId })
    }

    val savedIds = mutableListOf<ConversationId>()
    val deletedIds = mutableListOf<ConversationId>()

    override val conversations: List<Conversation>
        get() = entries.toList()

    override val activeId: ConversationId?
        get() = selection

    override val conversationMetadata: Map<ConversationId, ConversationMetadata>
        get() = metadata.toMap()

    override suspend fun initialize() = Unit

    override fun find(id: ConversationId): Conversation? =
        entries.firstOrNull { it.id == id }

    private fun nextTimestamp(): Long = ++timestamp

    override suspend fun create(): Conversation {
        val id = generateSequence {
            ConversationId("fake-conversation-${++nextId}")
        }.first { candidate ->
            find(candidate) == null
        }

        val conversation = Conversation(id)
        val now = nextTimestamp()

        entries.add(0, conversation)

        metadata[id] = ConversationMetadata(
            conversationId = id,
            lastActivityAt = now
        )

        selection = id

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

    override suspend fun activate(id: ConversationId): Boolean {
        if (find(id) == null) return false

        selection = id

        return true
    }

    override suspend fun save(conversation: Conversation) {
        val index = entries.indexOfFirst {
            it.id == conversation.id
        }

        require(index >= 0) {
            "Unknown conversation"
        }

        val current = checkNotNull(metadata[conversation.id]) {
            "Missing conversation metadata"
        }

        entries.removeAt(index)
        entries.add(0, conversation)

        metadata[conversation.id] = current.copy(
            lastActivityAt = nextTimestamp()
        )

        savedIds.add(conversation.id)
    }

    override suspend fun delete(id: ConversationId) {
        entries.removeAll { it.id == id }

        metadata.remove(id)

        if (selection == id) {
            selection = null
        }

        deletedIds.add(id)

    }

    override suspend fun leaveActive() {
        selection = null
    }

    override fun resumableId(): ConversationId? =
        selection?.takeIf { find(it) != null }
}