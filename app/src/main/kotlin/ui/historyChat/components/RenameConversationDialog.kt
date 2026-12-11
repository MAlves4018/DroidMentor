package ui.historyChat.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import ui.historyChat.ConversationRenameState
import ui.historyChat.HistoryTestTags

/**
 * Dialog allowing the user to change a conversation's displayed title.
 */
@Composable
fun RenameConversationDialog(
    state: ConversationRenameState,
    onTitleChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    errorMessage: String? = null
) {
    AlertDialog(
        modifier = Modifier.testTag(
            HistoryTestTags.RENAME_DIALOG
        ),

        onDismissRequest = onDismiss,

        title = {
            Text("Rename conversation")
        },

        text = {
            OutlinedTextField(
                value = state.title,
                onValueChange = onTitleChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HistoryTestTags.RENAME_TITLE_FIELD),
                label = {
                    Text("Conversation title")
                },
                singleLine = true,
                isError = errorMessage != null,
                supportingText = { if (errorMessage != null) Text(errorMessage) }
            )
        },

        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = state.canConfirm,
                modifier = Modifier.testTag(
                    HistoryTestTags.CONFIRM_RENAME_BUTTON
                )
            ) {
                Text("Save")
            }
        },

        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(
                    HistoryTestTags.CANCEL_RENAME_BUTTON
                )
            ) {
                Text("Cancel")
            }
        }
    )
}
