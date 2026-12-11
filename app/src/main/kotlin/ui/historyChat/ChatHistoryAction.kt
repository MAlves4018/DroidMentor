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

    data object DismissOperationError : ChatHistoryAction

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

    // Navigation

    data object OpenSettings : ChatHistoryAction

    data object OpenAbout : ChatHistoryAction

    data object OpenTitle : ChatHistoryAction
}
