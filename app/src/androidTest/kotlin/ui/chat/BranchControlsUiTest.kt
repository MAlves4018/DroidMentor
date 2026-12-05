package ui.chat

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ui.chat.model.ChatMessageRole
import ui.chat.model.ChatMessageUi
import ui.theme.DroidMentorTheme

class BranchControlsUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun branchIsSeparateFromEditAndOpensIndependentConversation() {
        val actions = mutableListOf<ActiveChatAction>()
        val state = ActiveChatUiState(
            messages = listOf(ChatMessageUi("u1", ChatMessageRole.USER, "Question")),
            branchingEnabled = true,
        )
        composeRule.setContent {
            DroidMentorTheme(darkTheme = false) {
                ActiveChatScreen(state, { actions.add(it) }, {}, {}, {})
            }
        }
        composeRule.onNodeWithTag(ActiveChatTestTags.messageActions("u1")).performClick()
        composeRule.onNodeWithTag(ActiveChatTestTags.editAction("u1")).assertExists()
        composeRule.onNodeWithText("Branch").performClick()
        composeRule.runOnIdle {
            assertEquals(ActiveChatAction.BranchMessageClicked("u1"), actions.last())
        }
        composeRule.onNodeWithText("1/2").assertDoesNotExist()
    }

    @Test fun branchCanStartFromModelResponse() {
        val actions = mutableListOf<ActiveChatAction>()
        val state = ActiveChatUiState(
            messages = listOf(ChatMessageUi("m1", ChatMessageRole.MODEL, "Answer")),
            branchingEnabled = true,
        )
        composeRule.setContent {
            DroidMentorTheme(darkTheme = false) {
                ActiveChatScreen(state, { actions.add(it) }, {}, {}, {})
            }
        }
        composeRule.onNodeWithText("Copy").assertExists()
        composeRule.onNodeWithText("Branch").performClick()
        composeRule.runOnIdle {
            assertEquals(ActiveChatAction.BranchMessageClicked("m1"), actions.last())
        }
    }
}
