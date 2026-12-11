package domain.usecase

import domain.model.Conversation
import domain.repository.ConversationRepository

/**
 * Searches conversations by their displayed title or active-path
 * message content, returning unique and deterministically ordered results.
 */
class SearchConversationsUseCase(
    private val repository: ConversationRepository
) {

    operator fun invoke(query: String): List<Conversation> {
        val searchQuery = query.trim()
        val metadata = repository.conversationMetadata

        return repository.conversations
            .distinctBy { it.id }
            .filter { conversation ->
                val title = metadata.getValue(conversation.id)
                    .displayTitle(conversation)

                searchQuery.isEmpty() ||
                        title.contains(searchQuery, ignoreCase = true) ||
                        conversation.messages.any { message ->
                            message.content.contains(
                                searchQuery,
                                ignoreCase = true
                            )
                        }
            }
            .sortedWith(
                compareByDescending<Conversation> {
                    metadata.getValue(it.id).isPinned
                }.thenByDescending {
                    metadata.getValue(it.id).lastActivityAt
                }.thenBy {
                    it.id.value
                }
            )
    }
}
