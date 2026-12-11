package ui.historyChat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import ui.historyChat.components.ConversationGroup
import ui.theme.DroidMentorTheme

/**
 * Instrumented UI tests for the Chat History drawer.
 *
 * Uses fake presentation data and verifies callbacks.
 * Does not require routing, ViewModels or persistence.
 */
class ChatHistoryScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val groups = listOf(
        ConversationGroup(
            title = "Today",
            conversations = listOf(
                ConversationSummary(
                    id = "1",
                    title = "Jetpack Compose",
                    lastActivity = "Today"
                )
            )
        ),
        ConversationGroup(
            title = "Yesterday",
            conversations = listOf(
                ConversationSummary(
                    id = "2",
                    title = "Room Database",
                    lastActivity = "Yesterday"
                )
            )
        )
    )

    private fun setScreen(
        groups: List<ConversationGroup> = this.groups,
        isLoading: Boolean = false,
        errorMessage: String? = null,
        operationError: String? = null,
        pendingDeletion: () -> ConversationSummary? = { null },
        pendingRename: () -> ConversationRenameState? = { null },
        searchQuery: () -> String = { "" },
        hasNoSearchResults: Boolean = false,
        onAction: (ChatHistoryAction) -> Unit = {},
        onSettings: () -> Unit = {},
        onAbout: () -> Unit = {}
    ) {
        composeRule.setContent {
            DroidMentorTheme(darkTheme = false) {
                ChatHistoryScreen(
                    groups = groups,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    operationError = operationError,
                    pendingDeletion = pendingDeletion(),
                    pendingRename = pendingRename(),
                    searchQuery = searchQuery(),
                    hasNoSearchResults = hasNoSearchResults,
                    onAction = onAction,
                    onSettings = onSettings,
                    onAbout = onAbout
                )
            }
        }
    }

    // General History tests

    @Test
    fun drawerDisplaysMainActions() {
        setScreen()

        composeRule.onNodeWithText("DroidMentor")
            .assertIsDisplayed()

        composeRule.onNodeWithText("New chat")
            .assertIsDisplayed()

        composeRule.onNodeWithTag(HistoryTestTags.SEARCH_FIELD)
            .assertIsDisplayed()

        composeRule.onNodeWithText("Settings")
            .assertIsDisplayed()

        composeRule.onNodeWithText("About")
            .assertIsDisplayed()
    }

    @Test
    fun drawerDisplaysGroupedConversations() {
        setScreen()

        composeRule.onNodeWithText("TODAY")
            .assertIsDisplayed()

        composeRule.onNodeWithText("YESTERDAY")
            .assertIsDisplayed()

        composeRule.onNodeWithText("Jetpack Compose")
            .assertIsDisplayed()

        composeRule.onNodeWithText("Room Database")
            .assertIsDisplayed()
    }

    @Test
    fun newChatEmitsAction() {
        var receivedAction: ChatHistoryAction? = null

        setScreen(
            onAction = { receivedAction = it }
        )

        composeRule.onNodeWithText("New chat")
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.NewConversation,
                receivedAction
            )
        }
    }

    @Test
    fun conversationClickEmitsCorrectId() {
        var receivedAction: ChatHistoryAction? = null

        setScreen(
            onAction = { receivedAction = it }
        )

        composeRule.onNodeWithText("Jetpack Compose")
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.OpenConversation("1"),
                receivedAction
            )
        }
    }

    @Test
    fun settingsAndAboutInvokeCallbacks() {
        var settingsClicked = false
        var aboutClicked = false

        setScreen(
            onSettings = { settingsClicked = true },
            onAbout = { aboutClicked = true }
        )

        composeRule.onNodeWithText("Settings")
            .performClick()

        composeRule.onNodeWithText("About")
            .performClick()

        composeRule.runOnIdle {
            assertTrue(settingsClicked)
            assertTrue(aboutClicked)
        }
    }

    // Search tests

    @Test
    fun typingSearchQueryEmitsSearchAction() {
        var query by mutableStateOf("")
        var receivedAction: ChatHistoryAction? = null

        setScreen(
            searchQuery = { query },
            onAction = { action ->
                receivedAction = action

                if (action is ChatHistoryAction.SearchQueryChanged) {
                    query = action.query
                }
            }
        )

        composeRule
            .onNodeWithTag(HistoryTestTags.SEARCH_FIELD)
            .performTextInput("Room")

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.SearchQueryChanged("Room"),
                receivedAction
            )
            assertEquals("Room", query)
        }
    }

    @Test
    fun clearSearchEmitsActionAndClearsQuery() {
        var query by mutableStateOf("Room")
        var receivedAction: ChatHistoryAction? = null

        setScreen(
            searchQuery = { query },
            onAction = { action ->
                receivedAction = action

                if (action == ChatHistoryAction.ClearSearch) {
                    query = ""
                }
            }
        )

        composeRule
            .onNodeWithTag(
                HistoryTestTags.CLEAR_SEARCH_BUTTON,
                useUnmergedTree = true
            )
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.ClearSearch,
                receivedAction
            )
            assertEquals("", query)
        }

        composeRule
            .onNodeWithTag(
                HistoryTestTags.CLEAR_SEARCH_BUTTON,
                useUnmergedTree = true
            )
            .assertDoesNotExist()
    }

    @Test
    fun emptySearchDisplaysNoResultsMessage() {
        setScreen(
            groups = emptyList(),
            searchQuery = { "Python" },
            hasNoSearchResults = true
        )

        composeRule
            .onNodeWithTag(HistoryTestTags.NO_SEARCH_RESULTS)
            .assertIsDisplayed()

        composeRule.onNodeWithText("No conversations found.")
            .assertIsDisplayed()

        composeRule.onNodeWithText("No conversations yet.")
            .assertDoesNotExist()
    }

    @Test
    fun clickingSearchResultEmitsCorrectConversationId() {
        var receivedAction: ChatHistoryAction? = null

        val results = listOf(
            ConversationGroup(
                title = "Search results",
                conversations = groups[1].conversations
            )
        )

        setScreen(
            groups = results,
            searchQuery = { "Room" },
            onAction = { receivedAction = it }
        )

        composeRule.onNodeWithText("Jetpack Compose")
            .assertDoesNotExist()

        composeRule.onNodeWithText("Room Database")
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.OpenConversation("2"),
                receivedAction
            )
        }
    }

    // Rename tests

    @Test
    fun renameOptionEmitsRequestAction() {
        var receivedAction: ChatHistoryAction? = null

        setScreen(
            onAction = { receivedAction = it }
        )

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationOptions("1")
            )
            .performClick()

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationRename("1")
            )
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.RequestRenameConversation("1"),
                receivedAction
            )
        }
    }

    @Test
    fun renameDialogEmitsTitleChangeAndConfirmActions() {
        var pending by mutableStateOf<ConversationRenameState?>(
            ConversationRenameState(
                conversationId = "1",
                title = "Jetpack Compose"
            )
        )

        val actions = mutableListOf<ChatHistoryAction>()

        setScreen(
            pendingRename = { pending },
            onAction = { action ->
                actions += action

                when (action) {
                    is ChatHistoryAction.RenameTitleChanged -> {
                        pending = pending?.copy(
                            title = action.title
                        )
                    }

                    ChatHistoryAction.ConfirmRename -> {
                        pending = null
                    }

                    else -> Unit
                }
            }
        )

        composeRule
            .onNodeWithTag(HistoryTestTags.RENAME_DIALOG)
            .assertIsDisplayed()

        composeRule
            .onNodeWithTag(HistoryTestTags.RENAME_TITLE_FIELD)
            .performTextReplacement("Android UI")

        composeRule
            .onNodeWithTag(HistoryTestTags.CONFIRM_RENAME_BUTTON)
            .performClick()

        composeRule.runOnIdle {
            assertTrue(
                actions.contains(
                    ChatHistoryAction.RenameTitleChanged(
                        "Android UI"
                    )
                )
            )

            assertEquals(
                ChatHistoryAction.ConfirmRename,
                actions.last()
            )
        }

        composeRule
            .onNodeWithTag(HistoryTestTags.RENAME_DIALOG)
            .assertDoesNotExist()
    }

    @Test
    fun blankRenameTitleDisablesConfirmation() {
        setScreen(
            pendingRename = {
                ConversationRenameState(
                    conversationId = "1",
                    title = "   "
                )
            }
        )

        composeRule
            .onNodeWithTag(HistoryTestTags.CONFIRM_RENAME_BUTTON)
            .assertIsNotEnabled()
    }

    @Test
    fun cancelRenameEmitsCancelAction() {
        var pending by mutableStateOf<ConversationRenameState?>(
            ConversationRenameState(
                conversationId = "1",
                title = "Jetpack Compose"
            )
        )

        val actions = mutableListOf<ChatHistoryAction>()

        setScreen(
            pendingRename = { pending },
            onAction = { action ->
                actions += action

                if (action == ChatHistoryAction.CancelRename) {
                    pending = null
                }
            }
        )

        composeRule
            .onNodeWithTag(HistoryTestTags.CANCEL_RENAME_BUTTON)
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                listOf(ChatHistoryAction.CancelRename),
                actions
            )
        }

        composeRule
            .onNodeWithTag(HistoryTestTags.RENAME_DIALOG)
            .assertDoesNotExist()
    }

    // Pin tests

    @Test
    fun pinOptionEmitsCorrectAction() {
        var receivedAction: ChatHistoryAction? = null

        setScreen(
            onAction = { receivedAction = it }
        )

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationOptions("1")
            )
            .performClick()

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationPin("1")
            )
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.SetConversationPinned(
                    conversationId = "1",
                    isPinned = true
                ),
                receivedAction
            )
        }
    }

    @Test
    fun pinnedConversationDisplaysMarkerAndUnpinOption() {
        var receivedAction: ChatHistoryAction? = null

        val pinnedConversation =
            groups.first().conversations.first().copy(
                isPinned = true
            )

        setScreen(
            groups = listOf(
                ConversationGroup(
                    title = "Pinned",
                    conversations = listOf(pinnedConversation)
                )
            ),
            onAction = { receivedAction = it }
        )

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationPinnedMarker("1"),
                useUnmergedTree = true
            )
            .assertIsDisplayed()

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationOptions("1")
            )
            .performClick()

        composeRule.onNodeWithText("Unpin")
            .assertIsDisplayed()

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationPin("1")
            )
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.SetConversationPinned(
                    conversationId = "1",
                    isPinned = false
                ),
                receivedAction
            )
        }
    }

    // Delete tests

    @Test
    fun deleteRequestDoesNotDeleteUntilStateDisplaysConfirmation() {
        var pending by mutableStateOf<ConversationSummary?>(null)

        val actions = mutableListOf<ChatHistoryAction>()
        val summary = groups.first().conversations.first()

        setScreen(
            groups = listOf(groups.first()),
            pendingDeletion = { pending },
            onAction = { action ->
                actions += action

                if (action is ChatHistoryAction.RequestDeleteConversation) {
                    pending = summary
                }
            }
        )

        composeRule
            .onNodeWithTag(
                HistoryTestTags.conversationOptions("1")
            )
            .performClick()

        composeRule.onNodeWithText("Delete")
            .performClick()

        composeRule.onNodeWithText("Delete conversation?")
            .assertIsDisplayed()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.RequestDeleteConversation("1"),
                actions.first()
            )

            assertEquals(1, actions.size)
        }

        composeRule.onNodeWithText("Delete")
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                ChatHistoryAction.ConfirmDeleteConversation,
                actions.last()
            )
        }
    }

    @Test
    fun cancelDeleteOnlyEmitsCancelIntent() {
        val actions = mutableListOf<ChatHistoryAction>()

        var pending by mutableStateOf<ConversationSummary?>(
            groups.first().conversations.first()
        )

        setScreen(
            groups = listOf(groups.first()),
            pendingDeletion = { pending },
            onAction = { action ->
                actions += action

                if (action == ChatHistoryAction.CancelDeleteConversation) {
                    pending = null
                }
            }
        )

        composeRule.onNodeWithText("Cancel")
            .performClick()

        composeRule.onNodeWithText("Delete conversation?")
            .assertDoesNotExist()

        composeRule.runOnIdle {
            assertEquals(
                listOf(ChatHistoryAction.CancelDeleteConversation),
                actions
            )
        }
    }

    // Feedback state tests

    @Test
    fun emptyStateDisplaysMessage() {
        setScreen(groups = emptyList())

        composeRule.onNodeWithText("No conversations yet.")
            .assertIsDisplayed()

        composeRule
            .onNodeWithTag(HistoryTestTags.NO_SEARCH_RESULTS)
            .assertDoesNotExist()
    }

    @Test
    fun loadingStateDisplaysMessage() {
        setScreen(isLoading = true)

        composeRule.onNodeWithText("Loading conversations...")
            .assertIsDisplayed()
    }

    @Test
    fun errorStateDisplaysMessage() {
        setScreen(
            errorMessage = "Unable to load conversations."
        )

        composeRule.onNodeWithText("Unable to load conversations.")
            .assertIsDisplayed()
    }

    @Test
    fun actionErrorKeepsHistoryVisible() {
        val actions = mutableListOf<ChatHistoryAction>()
        setScreen(operationError = "Unable to update pin status.", onAction = { actions += it })
        composeRule.onNodeWithText("Unable to update pin status.").assertIsDisplayed()
        composeRule.onNodeWithText("Jetpack Compose").assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.runOnIdle { assertEquals(ChatHistoryAction.DismissOperationError, actions.last()) }
    }
}