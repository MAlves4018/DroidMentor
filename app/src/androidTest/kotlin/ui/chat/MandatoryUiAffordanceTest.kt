package ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test
import ui.historyChat.ChatHistoryScreen
import ui.historyChat.HistoryTestTags
import ui.historyChat.preview.HistoryPreviewFixtures
import ui.theme.DroidMentorTheme
import ui.title.TitleScreen
import ui.title.TitleUiState

/** Verifies that product surfaces expose implemented actions. */
class MandatoryUiAffordanceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun titleDoesNotExposeNonFunctionalAttachmentButton() {
        composeRule.setContent {
            DroidMentorTheme(darkTheme = false) {
                TitleScreen(
                    state = TitleUiState(),
                    onAction = {}
                )
            }
        }

        composeRule
            .onNodeWithContentDescription("Add file")
            .assertDoesNotExist()
    }

    @Test
    fun historyDisplaysImplementedSearchField() {
        val state = HistoryPreviewFixtures.empty

        composeRule.setContent {
            DroidMentorTheme(darkTheme = false) {
                ChatHistoryScreen(
                    groups = state.groups,
                    isLoading = state.isLoading,
                    errorMessage = state.errorMessage,
                    searchQuery = state.searchQuery,
                    hasNoSearchResults = state.hasNoSearchResults,
                    onAction = {},
                    onSettings = {},
                    onAbout = {},
                    showSearch = true,
                )
            }
        }

        composeRule
            .onNodeWithTag(HistoryTestTags.SEARCH_FIELD)
            .assertIsDisplayed()
    }
}
