package ui.chat

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test
import ui.chat.model.ChatMessageUi
import ui.chat.model.ChatMessageRole
import ui.chat.model.ChatRequestState
import ui.theme.DroidMentorTheme

class ActiveChatStreamingUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun temporaryResponseIsReplacedByCompletedMessage() {
        val user = ChatMessageUi("u1", ChatMessageRole.USER, "Question")
        val state = mutableStateOf(ActiveChatUiState(messages = listOf(user), requestState = ChatRequestState.Generating))
        composeRule.setContent {
            DroidMentorTheme(darkTheme = false) {
                ActiveChatScreen(state = state.value, onAction = {}, onOpenHistory = {}, onOpenSettings = {}, onCopyText = {})
            }
        }
        composeRule.onNodeWithTag("streaming-response").assertDoesNotExist()
        composeRule.runOnIdle { state.value = state.value.copy(streamingText = "Partial") }
        composeRule.onNodeWithTag("streaming-response").assertExists()
        composeRule.runOnIdle {
            state.value = state.value.copy(streamingText = "", requestState = ChatRequestState.Idle,
                messages = listOf(user, ChatMessageUi("m1", ChatMessageRole.MODEL, "Final answer", canEdit = false)))
        }
        composeRule.onNodeWithTag("streaming-response").assertDoesNotExist()
        composeRule.onNodeWithTag(ActiveChatTestTags.modelMessage("m1")).assertExists()
    }
}
