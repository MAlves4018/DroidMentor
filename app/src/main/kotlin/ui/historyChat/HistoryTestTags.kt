package ui.historyChat

object HistoryTestTags {

    // History navigation

    const val TITLE_BUTTON = "history_title_button"
    const val NEW_CHAT_BUTTON = "history_new_chat_button"
    const val SETTINGS_BUTTON = "history_settings_button"
    const val ABOUT_BUTTON = "history_about_button"

    // History search

    const val SEARCH_FIELD = "history_search_field"
    const val CLEAR_SEARCH_BUTTON = "history_clear_search_button"
    const val NO_SEARCH_RESULTS = "history_no_search_results"

    // Conversation rename

    const val RENAME_DIALOG = "history_rename_dialog"
    const val RENAME_TITLE_FIELD = "history_rename_title_field"
    const val CONFIRM_RENAME_BUTTON = "history_confirm_rename_button"
    const val CANCEL_RENAME_BUTTON = "history_cancel_rename_button"

    // Conversation actions

    fun conversationOptions(conversationId: String) =
        "history_conversation_options_$conversationId"

    fun conversationRename(conversationId: String) =
        "history_conversation_rename_$conversationId"

    fun conversationPin(conversationId: String) =
        "history_conversation_pin_$conversationId"

    fun conversationPinnedMarker(conversationId: String) =
        "history_conversation_pinned_marker_$conversationId"
}
