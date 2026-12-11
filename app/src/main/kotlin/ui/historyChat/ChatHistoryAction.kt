package ui.historyChat

sealed interface ChatHistoryAction {

    // Conversation management

    data class OpenConversation(
        val conversationId: String
    ) : ChatHistoryAction

    data class RequestDeleteConversation(
        val conversationId: String
    ) : ChatHistoryAction

    data object ConfirmDeleteConversation : ChatHistoryAction

    data object CancelDeleteConversation : ChatHistoryAction

    data object NewConversation : ChatHistoryAction

    // History search

    data class SearchQueryChanged(
        val query: String
    ) : ChatHistoryAction

    data object ClearSearch : ChatHistoryAction

    // Conversation rename

    data class RequestRenameConversation(
        val conversationId: String
    ) : ChatHistoryAction

    data class RenameTitleChanged(
        val title: String
    ) : ChatHistoryAction

    data object ConfirmRename : ChatHistoryAction

    data object CancelRename : ChatHistoryAction

    // Conversation pinning

    data class SetConversationPinned(
        val conversationId: String,
        val isPinned: Boolean
    ) : ChatHistoryAction

    // Project creation and rename

    data object RequestCreateProject : ChatHistoryAction

    data class RequestRenameProject(
        val projectId: String
    ) : ChatHistoryAction

    data class ProjectNameChanged(
        val name: String
    ) : ChatHistoryAction

    data object ConfirmProjectName : ChatHistoryAction

    data object CancelProjectName : ChatHistoryAction

    // Project deletion

    data class RequestDeleteProject(
        val projectId: String
    ) : ChatHistoryAction

    data object ConfirmDeleteProject : ChatHistoryAction

    data object CancelDeleteProject : ChatHistoryAction

    // Project expansion

    data class ToggleProjectExpanded(
        val projectId: String
    ) : ChatHistoryAction

    // Conversation creation inside a project

    data class NewConversationInProject(
        val projectId: String
    ) : ChatHistoryAction

    // Conversation movement

    data class RequestMoveConversation(
        val conversationId: String
    ) : ChatHistoryAction

    data class ConfirmMoveConversation(
        val projectId: String?
    ) : ChatHistoryAction

    data object CancelMoveConversation : ChatHistoryAction

    // Navigation

    data object OpenSettings : ChatHistoryAction

    data object OpenAbout : ChatHistoryAction

    data object OpenTitle : ChatHistoryAction
}