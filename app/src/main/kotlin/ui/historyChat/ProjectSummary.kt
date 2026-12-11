package ui.historyChat

/**
 * Presentation model for a project displayed in History.
 */
data class ProjectSummary(
    val id: String,
    val name: String,
    val conversations: List<ConversationSummary> = emptyList(),
    val isExpanded: Boolean = false,
) {
    val conversationCount: Int
        get() = conversations.size
}