package ui.historyChat

import ui.historyChat.components.ConversationGroup

/**
 * Immutable presentation state for History and Project organization.
 */
data class HistoryUiState(
    val groups: List<ConversationGroup> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val pendingDeletion: ConversationSummary? = null,

    // History organization
    val searchQuery: String = "",
    val pendingRename: ConversationRenameState? = null,

    // Project organization
    val projects: List<ProjectSummary> = emptyList(),
    val expandedProjectIds: Set<String> = emptySet(),
    val pendingProjectName: ProjectNameState? = null,
    val pendingProjectDeletion: ProjectSummary? = null,
    val pendingMoveConversation: ConversationSummary? = null,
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

/**
 * Shared state for creating and renaming projects.
 *
 * A null projectId represents project creation.
 * An existing projectId represents project renaming.
 */
data class ProjectNameState(
    val projectId: String? = null,
    val name: String = "",
) {
    val isCreating: Boolean
        get() = projectId == null

    val canConfirm: Boolean
        get() = name.isNotBlank()
}