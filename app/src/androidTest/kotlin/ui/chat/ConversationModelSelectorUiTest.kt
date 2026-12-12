package ui.chat

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsNotEnabled
import domain.provider.GeminiModelPolicy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ui.chat.model.ReasoningLevelUi
import ui.theme.DroidMentorTheme

class ConversationModelSelectorUiTest {
    @get:Rule val composeRule = createComposeRule()
    @Test fun modelSelectionIsAChatAction() {
        val actions = mutableListOf<ActiveChatAction>()
        val default = GeminiModelPolicy.DEFAULT_MODEL
        val model = "gemini-2.5-flash"
        composeRule.setContent { DroidMentorTheme(darkTheme = false) {
            ActiveChatScreen(ActiveChatUiState(modelId = default, availableModelIds = setOf(default, model),
                supportedReasoningLevels = setOf(ReasoningLevelUi.AUTO, ReasoningLevelUi.HIGH)),
                actions::add, {}, {}, {})
        } }
        composeRule.onNodeWithTag("conversation_model_selector").performClick()
        composeRule.onNodeWithText(model).performClick()
        composeRule.runOnIdle { assertEquals(ActiveChatAction.ModelSelected(model), actions.last()) }
    }
    @Test fun modelCannotChangeWhileGenerating() {
        composeRule.setContent { DroidMentorTheme(darkTheme = false) {
            ui.chat.components.composer.ConversationModelSelector(GeminiModelPolicy.DEFAULT_MODEL,
                setOf(GeminiModelPolicy.DEFAULT_MODEL), false, false, {})
        } }
        composeRule.onNodeWithTag("conversation_model_selector").assertIsNotEnabled()
    }
}
