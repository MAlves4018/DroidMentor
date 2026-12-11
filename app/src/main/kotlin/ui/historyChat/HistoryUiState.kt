package ui.historyChat

import ui.historyChat.components.ConversationGroup

/**
 * Immutable presentation state for History organization.
 */
data class HistoryUiState(
    val groups: List<ConversationGroup> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val pendingDeletion: ConversationSummary? = null,

    // History organization
    val searchQuery: String = "",
    val pendingRename: ConversationRenameState? = null,
    val operationError: String? = null,

    ) {
    val isSearching: Boolean
        get() = searchQuery.isNotBlank()

    val hasNoSearchResults: Boolean
        get() = isSearching &&
                !isLoading &&
                errorMessage == null &&
                groups.all { it.conversations.isEmpty() }
}

/**
 * State for renaming an existing conversation.
 */
data class ConversationRenameState(
    val conversationId: String,
    val title: String,
) {
    val canConfirm: Boolean
        get() = title.isNotBlank()
}
