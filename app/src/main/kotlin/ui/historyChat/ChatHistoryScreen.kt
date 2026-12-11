package ui.historyChat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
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
    operationError: String? = null,

    ) {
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

            // An action can fail without making the loaded conversations unavailable.
            if (operationError != null && pendingRename == null && pendingDeletion == null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(operationError, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { onAction(ChatHistoryAction.DismissOperationError) }) {
                        Text("Dismiss")
                    }
                }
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

                    errorMessage != null -> {
                        MentorError(message = errorMessage)
                    }

                    hasNoSearchResults -> {
                        MentorEmpty(
                            message = "No conversations found.",
                            modifier = Modifier.testTag(
                                HistoryTestTags.NO_SEARCH_RESULTS
                            )
                        )
                    }

                    groups.all { it.conversations.isEmpty() } -> {
                        MentorEmpty(message = "No conversations yet.")
                    }

                    else -> {
                        ConversationList(
                            groups = groups,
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
            message = "Are you sure you want to delete \"${pending.title}\"?" +
                (operationError?.let { "\n\n$it" } ?: ""),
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
            errorMessage = operationError,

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
}
