package ui.historyChat.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import ui.historyChat.HistoryTestTags
import ui.historyChat.ProjectNameState

/**
 * Reusable dialog for creating and renaming projects.
 *
 * The ViewModel owns the state and performs persistence operations.
 */
@Composable
fun ProjectNameDialog(
    state: ProjectNameState,
    onNameChanged: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        modifier = modifier.testTag(
            HistoryTestTags.PROJECT_NAME_DIALOG
        ),

        onDismissRequest = onDismiss,

        title = {
            Text(
                if (state.isCreating) {
                    "Create project"
                } else {
                    "Rename project"
                }
            )
        },

        text = {
            OutlinedTextField(
                value = state.name,
                onValueChange = onNameChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HistoryTestTags.PROJECT_NAME_FIELD),
                label = {
                    Text("Project name")
                },
                placeholder = {
                    Text("Enter project name")
                },
                singleLine = true
            )
        },

        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = state.canConfirm,
                modifier = Modifier.testTag(
                    HistoryTestTags.CONFIRM_PROJECT_NAME_BUTTON
                )
            ) {
                Text(
                    if (state.isCreating) {
                        "Create"
                    } else {
                        "Save"
                    }
                )
            }
        },

        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(
                    HistoryTestTags.CANCEL_PROJECT_NAME_BUTTON
                )
            ) {
                Text("Cancel")
            }
        }
    )
}