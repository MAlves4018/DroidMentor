package ui.chat.components.composer

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Per-chat selection; no global model setting. */
@Composable
fun ConversationModelSelector(
    modelId: String,
    availableModelIds: Set<String>,
    selectionRequired: Boolean,
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val canChoose = enabled && availableModelIds.isNotEmpty()
    Box {
        TextButton(onClick = { expanded = true }, enabled = canChoose,
            modifier = Modifier.testTag("conversation_model_selector")) {
            Text(when {
                selectionRequired -> "Select an available model"
                enabled && availableModelIds.isEmpty() -> "$modelId · Refresh models in Settings"
                else -> modelId
            },
                style = MaterialTheme.typography.labelMedium)
        }
        DropdownMenu(expanded = expanded && canChoose, onDismissRequest = { expanded = false }) {
            availableModelIds.sorted().forEach { id ->
                DropdownMenuItem(text = { Text(id + if (id == modelId) " (selected)" else "") },
                    onClick = { expanded = false; onSelected(id) })
            }
        }
    }
}
