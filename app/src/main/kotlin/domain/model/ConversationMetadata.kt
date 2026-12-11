package domain.model

import domain.model.identity.ConversationId

/**
 * Organizational metadata associated with a conversation.
 *
 * Kept separate from Conversation to avoid affecting
 * message operations, branching and streaming.
 */
data class ConversationMetadata(
    val conversationId: ConversationId,
    val lastActivityAt: Long,
    val customTitle: String? = null,
    val isPinned: Boolean = false,
) {
    fun displayTitle(conversation: Conversation): String =
        customTitle ?: conversation.title
}
