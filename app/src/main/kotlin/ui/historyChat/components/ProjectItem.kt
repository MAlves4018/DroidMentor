package ui.historyChat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ui.common.MentorIconButton
import ui.historyChat.ChatHistoryAction
import ui.historyChat.HistoryTestTags
import ui.historyChat.ProjectSummary

/**
 * Displays an expandable project folder and its conversations.
 *
 * Project state is owned by the HistoryViewModel.
 */
@Composable
fun ProjectItem(
    project: ProjectSummary,
    onAction: (ChatHistoryAction) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember {
        mutableStateOf(false)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(
                HistoryTestTags.projectItem(project.id)
            )
    ) {
        // Project header

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .testTag(
                        HistoryTestTags.projectToggle(project.id)
                    )
                    .clickable {
                        onAction(
                            ChatHistoryAction.ToggleProjectExpanded(
                                project.id
                            )
                        )
                    }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (project.isExpanded) {
                        Icons.Filled.ExpandMore
                    } else {
                        Icons.Filled.ChevronRight
                    },
                    contentDescription = if (project.isExpanded) {
                        "Collapse project"
                    } else {
                        "Expand project"
                    },
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Icon(
                    imageVector = if (project.isExpanded) {
                        Icons.Filled.FolderOpen
                    } else {
                        Icons.Filled.Folder
                    },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = project.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Project options

            Box {
                MentorIconButton(
                    onClick = {
                        menuExpanded = true
                    },
                    modifier = Modifier.testTag(
                        HistoryTestTags.projectOptions(project.id)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Project options",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = {
                        menuExpanded = false
                    }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text("Rename")
                        },
                        modifier = Modifier.testTag(
                            HistoryTestTags.projectRename(project.id)
                        ),
                        onClick = {
                            menuExpanded = false

                            onAction(
                                ChatHistoryAction.RequestRenameProject(
                                    project.id
                                )
                            )
                        }
                    )

                    DropdownMenuItem(
                        text = {
                            Text("Delete project")
                        },
                        modifier = Modifier.testTag(
                            HistoryTestTags.projectDelete(project.id)
                        ),
                        onClick = {
                            menuExpanded = false

                            onAction(
                                ChatHistoryAction.RequestDeleteProject(
                                    project.id
                                )
                            )
                        }
                    )
                }
            }
        }

        // Expanded project content

        if (project.isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp)
                    .testTag(
                        HistoryTestTags.projectConversations(project.id)
                    )
            ) {
                // Create a conversation inside this project.

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(
                            HistoryTestTags.projectNewChat(project.id)
                        )
                        .clickable {
                            onAction(
                                ChatHistoryAction.NewConversationInProject(
                                    project.id
                                )
                            )
                        }
                        .padding(
                            horizontal = 16.dp,
                            vertical = 12.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "New chat",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (project.conversations.isEmpty()) {
                    Text(
                        text = "No conversations yet.",
                        modifier = Modifier.padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = 12.dp
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                project.conversations.forEach { conversation ->
                    key(conversation.id) {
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
    }
}