package ui.historyChat.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ui.historyChat.ChatHistoryAction
import ui.historyChat.ProjectSummary

@Composable
fun ConversationList(
    groups: List<ConversationGroup>,
    onAction: (ChatHistoryAction) -> Unit,
    modifier: Modifier = Modifier,
    projects: List<ProjectSummary> = emptyList(),
    isSearching: Boolean = false,
) {
    LazyColumn(modifier = modifier) {

        // Project organization

        if (!isSearching) {
            item(key = "projects_section") {
                ProjectList(
                    projects = projects,
                    onAction = onAction
                )
            }
        }

        // Conversation section

        item(key = "chats_section") {
            Text(
                text = "CHATS",
                modifier = Modifier.padding(
                    start = 16.dp,
                    top = 16.dp,
                    bottom = 8.dp
                ),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Empty independent History

        if (!isSearching &&
            groups.all { it.conversations.isEmpty() }
        ) {
            item(key = "empty_chats") {
                Text(
                    text = if (projects.isEmpty()) {
                        "No conversations yet."
                    } else {
                        "No independent conversations yet."
                    },
                    modifier = Modifier.padding(
                        horizontal = 16.dp,
                        vertical = 12.dp
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Conversation groups

        groups.filter {
            it.conversations.isNotEmpty()
        }.forEach { group ->

            item(key = "header_${group.title}") {
                Text(
                    text = group.title.uppercase(),
                    modifier = Modifier.padding(
                        start = 16.dp,
                        top = 12.dp,
                        bottom = 4.dp
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(
                items = group.conversations,
                key = { "conversation_${it.id}" }
            ) { conversation ->

                ConversationItem(
                    conversation = conversation,

                    onOpen = {
                        onAction(
                            ChatHistoryAction.OpenConversation(
                                conversation.id
                            )
                        )
                    },

                    onDelete = {
                        onAction(
                            ChatHistoryAction.RequestDeleteConversation(
                                conversation.id
                            )
                        )
                    },

                    onRename = {
                        onAction(
                            ChatHistoryAction.RequestRenameConversation(
                                conversation.id
                            )
                        )
                    },

                    onSetPinned = { isPinned ->
                        onAction(
                            ChatHistoryAction.SetConversationPinned(
                                conversationId = conversation.id,
                                isPinned = isPinned
                            )
                        )
                    },

                    onMove = {
                        onAction(
                            ChatHistoryAction.RequestMoveConversation(
                                conversation.id
                            )
                        )
                    }
                )
            }
        }
    }
}