package ui.historyChat

data class ConversationSummary(
    val id: String,
    val title: String,
    val lastActivity: String,
    val lastActivityAt: Long = 0,
    val isPinned: Boolean = false,
    val projectId: String? = null,
)