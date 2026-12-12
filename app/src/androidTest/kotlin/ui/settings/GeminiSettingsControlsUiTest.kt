package ui.settings

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ui.theme.DroidMentorTheme

class GeminiSettingsControlsUiTest {
    @get:Rule val composeRule = createComposeRule()
    @Test fun saveStartsValidationAndBusyControlsAreDisabled() {
        val actions = mutableListOf<SettingsAction>()
        composeRule.setContent { DroidMentorTheme(darkTheme = false) {
            SettingsScreen(SettingsUiState(page = SettingsPage.API_KEY, apiKeyDraft = "fake"), actions::add, {})
        } }
        composeRule.onNodeWithTag(SettingsTestTags.SAVE_KEY).performScrollTo().assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(SettingsAction.SaveKeyClicked, actions.last()) }
    }
    @Test fun validatingDisablesEditorAndSave() {
        composeRule.setContent { DroidMentorTheme(darkTheme = false) {
            SettingsScreen(SettingsUiState(page = SettingsPage.API_KEY, apiKeyDraft = "fake", isSaving = true, isValidating = true), {}, {})
        } }
        composeRule.onNodeWithText("Validating…").assertExists()
        composeRule.onNodeWithTag(SettingsTestTags.SAVE_KEY).assertIsNotEnabled()
        composeRule.onNodeWithTag(SettingsTestTags.API_KEY_FIELD).assertIsNotEnabled()
    }
}
