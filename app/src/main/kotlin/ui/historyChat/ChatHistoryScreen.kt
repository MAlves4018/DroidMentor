package ui.historyChat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import ui.common.MentorEmpty
import ui.common.MentorError
import ui.common.MentorLoading
import ui.common.MentorConfirmationDialog
import ui.historyChat.components.*

@Composable
fun ChatHistoryScreen(
    groups: List<ConversationGroup>,
    isLoading: Boolean,
    errorMessage: String?,
    onAction: (ChatHistoryAction) -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
    pendingDeletion: ConversationSummary? = null,
    onTitleClick: () -> Unit = {},
    showSearch: Boolean = true,

    // History organization
    searchQuery: String = "",
    hasNoSearchResults: Boolean = false,
    pendingRename: ConversationRenameState? = null,

    // Project organization
    projects: List<ProjectSummary> = emptyList(),
    pendingProjectName: ProjectNameState? = null,
    pendingProjectDeletion: ProjectSummary? = null,
    pendingMoveConversation: ConversationSummary? = null,
) {
    val isSearching = searchQuery.isNotBlank()

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {

            // History header

            HistoryDrawerHeader(
                onNewChat = {
                    onAction(
                        ChatHistoryAction.NewConversation
                    )
                },
                onTitleClick = onTitleClick
            )

            // Global conversation search

            if (showSearch) {
                HistoryOrganizationArea(
                    searchQuery = searchQuery,

                    onQueryChange = { query ->
                        onAction(
                            ChatHistoryAction.SearchQueryChanged(query)
                        )
                    },

                    onClearSearch = {
                        onAction(
                            ChatHistoryAction.ClearSearch
                        )
                    }
                )
            }

            // Display errors without blocking History actions.

            if (errorMessage != null && !isLoading) {
                MentorError(message = errorMessage)
            }

            // Main History content

            Box(
                modifier = Modifier.weight(1f)
            ) {
                when {
                    isLoading -> {
                        MentorLoading(
                            message = "Loading conversations..."
                        )
                    }

                    hasNoSearchResults -> {
                        MentorEmpty(
                            message = "No conversations found.",
                            modifier = Modifier.testTag(
                                HistoryTestTags.NO_SEARCH_RESULTS
                            )
                        )
                    }

                    else -> {
                        ConversationList(
                            groups = groups,
                            projects = projects,
                            isSearching = isSearching,
                            onAction = onAction,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // History footer

            HistoryDrawerFooter(
                onSettings = onSettings,
                onAbout = onAbout
            )
        }
    }

    // Conversation deletion dialog

    pendingDeletion?.let { pending ->
        MentorConfirmationDialog(
            title = "Delete conversation?",
            message = "Are you sure you want to delete \"${pending.title}\"?",
            confirmText = "Delete",
            dismissText = "Cancel",

            onConfirm = {
                onAction(
                    ChatHistoryAction.ConfirmDeleteConversation
                )
            },

            onDismiss = {
                onAction(
                    ChatHistoryAction.CancelDeleteConversation
                )
            }
        )
    }

    // Conversation rename dialog

    pendingRename?.let { pending ->
        RenameConversationDialog(
            state = pending,

            onTitleChange = { title ->
                onAction(
                    ChatHistoryAction.RenameTitleChanged(title)
                )
            },

            onConfirm = {
                onAction(
                    ChatHistoryAction.ConfirmRename
                )
            },

            onDismiss = {
                onAction(
                    ChatHistoryAction.CancelRename
                )
            }
        )
    }

    // Project creation and rename dialog

    pendingProjectName?.let { pending ->
        ProjectNameDialog(
            state = pending,

            onNameChanged = { name ->
                onAction(
                    ChatHistoryAction.ProjectNameChanged(name)
                )
            },

            onConfirm = {
                onAction(
                    ChatHistoryAction.ConfirmProjectName
                )
            },

            onDismiss = {
                onAction(
                    ChatHistoryAction.CancelProjectName
                )
            }
        )
    }

    // Project deletion dialog

    pendingProjectDeletion?.let { pending ->
        AlertDialog(
            modifier = Modifier.testTag(
                HistoryTestTags.DELETE_PROJECT_DIALOG
            ),

            onDismissRequest = {
                onAction(
                    ChatHistoryAction.CancelDeleteProject
                )
            },

            title = {
                Text("Delete project?")
            },

            text = {
                Text(
                    "Are you sure you want to delete " +
                            "\"${pending.name}\"?\n\n" +
                            "Its conversations will not be deleted. " +
                            "They will return to your chat history."
                )
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        onAction(
                            ChatHistoryAction.ConfirmDeleteProject
                        )
                    },
                    modifier = Modifier.testTag(
                        HistoryTestTags.CONFIRM_DELETE_PROJECT_BUTTON
                    )
                ) {
                    Text("Delete")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = {
                        onAction(
                            ChatHistoryAction.CancelDeleteProject
                        )
                    },
                    modifier = Modifier.testTag(
                        HistoryTestTags.CANCEL_DELETE_PROJECT_BUTTON
                    )
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Move conversation dialog

    pendingMoveConversation?.let { pending ->
        MoveConversationDialog(
            conversation = pending,
            projects = projects,

            onMove = { projectId ->
                onAction(
                    ChatHistoryAction.ConfirmMoveConversation(
                        projectId
                    )
                )
            },

            onDismiss = {
                onAction(
                    ChatHistoryAction.CancelMoveConversation
                )
            }
        )
    }
}