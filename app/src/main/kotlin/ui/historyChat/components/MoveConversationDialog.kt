package ui.historyChat.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ui.historyChat.ConversationSummary
import ui.historyChat.HistoryTestTags
import ui.historyChat.ProjectSummary

/**
 * Allows a conversation to be moved into another project
 * or returned to independent History.
 */
@Composable
fun MoveConversationDialog(
    conversation: ConversationSummary,
    projects: List<ProjectSummary>,
    onMove: (String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        modifier = modifier.testTag(
            HistoryTestTags.MOVE_CONVERSATION_DIALOG
        ),

        onDismissRequest = onDismiss,

        title = {
            Text("Move conversation")
        },

        text = {
            Column {
                Text(
                    text = "Select a destination for \"${conversation.title}\".",
                    style = MaterialTheme.typography.bodyMedium
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    TextButton(
                        onClick = {
                            onMove(null)
                        },
                        enabled = conversation.projectId != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(
                                HistoryTestTags.MOVE_TO_NO_PROJECT
                            )
                    ) {
                        Text(
                            if (conversation.projectId == null) {
                                "No project (current)"
                            } else {
                                "No project"
                            }
                        )
                    }

                    HorizontalDivider()

                    if (projects.isEmpty()) {
                        Text(
                            text = "No projects available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    projects.forEach { project ->
                        val isCurrent =
                            project.id == conversation.projectId

                        TextButton(
                            onClick = {
                                onMove(project.id)
                            },
                            enabled = !isCurrent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(
                                    HistoryTestTags.moveToProject(
                                        project.id
                                    )
                                )
                        ) {
                            Text(
                                if (isCurrent) {
                                    "${project.name} (current)"
                                } else {
                                    project.name
                                }
                            )
                        }
                    }
                }
            }
        },

        confirmButton = {},

        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(
                    HistoryTestTags.CANCEL_MOVE_CONVERSATION_BUTTON
                )
            ) {
                Text("Cancel")
            }
        }
    )
}