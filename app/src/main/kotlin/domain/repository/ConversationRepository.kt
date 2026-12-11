package domain.repository

import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.Project
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.model.identity.ProjectId

interface ConversationRepository {

    val conversations: List<Conversation>
    val activeId: ConversationId?

    val conversationMetadata: Map<ConversationId, ConversationMetadata>

    val projects: List<Project>

    suspend fun initialize()

    fun find(id: ConversationId): Conversation?

    fun findMetadata(id: ConversationId): ConversationMetadata? =
        conversationMetadata[id]

    suspend fun rename(id: ConversationId, title: String)

    suspend fun setPinned(id: ConversationId, isPinned: Boolean)

    // Project organization

    fun findProject(id: ProjectId): Project? =
        projects.firstOrNull { it.id == id }

    suspend fun createProject(name: String): Project

    suspend fun renameProject(id: ProjectId, name: String)

    suspend fun deleteProject(id: ProjectId)

    suspend fun createInProject(projectId: ProjectId): Conversation

    suspend fun moveToProject(
        conversationId: ConversationId,
        projectId: ProjectId?
    )

    // Conversation branching

    val supportsBranching: Boolean get() = false

    // A retained owned message can have a sequence beyond the visible head.
    fun nextSequence(conversation: Conversation): Long =
        conversation.nextSequence

    suspend fun branchFrom(
        expected: Conversation,
        target: MessageId
    ): Conversation =
        error("Branching is not supported by this repository")

    // Conversation management

    suspend fun create(): Conversation

    suspend fun activate(id: ConversationId): Boolean

    suspend fun save(conversation: Conversation)

    suspend fun delete(id: ConversationId)

    suspend fun leaveActive()

    fun resumableId(): ConversationId?

    /**
     * Rewrites a USER message and removes all subsequent messages.
     *
     * Default implementation for in-memory and test repositories.
     * RoomConversationRepository will override this with an
     * atomic database transaction.
     */
    suspend fun rewriteUserMessage(
        conversationId: ConversationId,
        messageId: MessageId,
        replacementText: String
    ): Conversation {
        val current = requireNotNull(find(conversationId)) {
            "Unknown conversation"
        }

        val updated = current.rewriteUserMessage(
            messageId = messageId,
            replacementText = replacementText
        )

        save(updated)

        return requireNotNull(find(conversationId)) {
            "Conversation disappeared after rewrite"
        }
    }
}