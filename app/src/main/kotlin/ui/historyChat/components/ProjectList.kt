package ui.historyChat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ui.historyChat.ChatHistoryAction
import ui.historyChat.HistoryTestTags
import ui.historyChat.ProjectSummary

/**
 * Displays the project organization section in History.
 */
@Composable
fun ProjectList(
    projects: List<ProjectSummary>,
    onAction: (ChatHistoryAction) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(HistoryTestTags.PROJECT_LIST)
    ) {
        // Section header

        Text(
            text = "PROJECTS",
            modifier = Modifier.padding(
                start = 16.dp,
                top = 16.dp,
                bottom = 8.dp
            ),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Create project button

        TextButton(
            onClick = {
                onAction(
                    ChatHistoryAction.RequestCreateProject
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .testTag(
                    HistoryTestTags.NEW_PROJECT_BUTTON
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CreateNewFolder,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "New project",
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Existing projects

        projects.forEach { project ->
            key(project.id) {
                ProjectItem(
                    project = project,
                    onAction = onAction
                )
            }
        }
    }
}