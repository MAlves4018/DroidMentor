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

    fun conversationMove(conversationId: String) =
        "history_conversation_move_$conversationId"

    // Project organization

    const val PROJECT_LIST = "history_project_list"
    const val NEW_PROJECT_BUTTON = "history_new_project_button"

    fun projectItem(projectId: String) =
        "history_project_item_$projectId"

    fun projectToggle(projectId: String) =
        "history_project_toggle_$projectId"

    fun projectOptions(projectId: String) =
        "history_project_options_$projectId"

    fun projectRename(projectId: String) =
        "history_project_rename_$projectId"

    fun projectDelete(projectId: String) =
        "history_project_delete_$projectId"

    fun projectNewChat(projectId: String) =
        "history_project_new_chat_$projectId"

    fun projectConversations(projectId: String) =
        "history_project_conversations_$projectId"

    // Project creation and rename dialog

    const val PROJECT_NAME_DIALOG =
        "history_project_name_dialog"

    const val PROJECT_NAME_FIELD =
        "history_project_name_field"

    const val CONFIRM_PROJECT_NAME_BUTTON =
        "history_confirm_project_name_button"

    const val CANCEL_PROJECT_NAME_BUTTON =
        "history_cancel_project_name_button"

    // Project deletion dialog

    const val DELETE_PROJECT_DIALOG =
        "history_delete_project_dialog"

    const val CONFIRM_DELETE_PROJECT_BUTTON =
        "history_confirm_delete_project_button"

    const val CANCEL_DELETE_PROJECT_BUTTON =
        "history_cancel_delete_project_button"

    // Move conversation dialog

    const val MOVE_CONVERSATION_DIALOG =
        "history_move_conversation_dialog"

    const val MOVE_TO_NO_PROJECT =
        "history_move_to_no_project"

    const val CANCEL_MOVE_CONVERSATION_BUTTON =
        "history_cancel_move_conversation_button"

    fun moveToProject(projectId: String) =
        "history_move_to_project_$projectId"
}