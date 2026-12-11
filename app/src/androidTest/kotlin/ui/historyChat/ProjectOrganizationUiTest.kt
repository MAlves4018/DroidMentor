package ui.historyChat

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.createComposeRule
import domain.model.Conversation
import domain.model.Message
import domain.model.Role
import domain.model.identity.MessageId
import domain.model.identity.ProjectId
import domain.repository.InMemoryConversationRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ui.navigation.NavigationAction
import ui.theme.DroidMentorTheme
import java.util.UUID

class ProjectOrganizationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val repository =
        InMemoryConversationRepository()

    private val effects =
        mutableListOf<HistoryEffect>()

    // Helpers

    private fun setScreen() {
        val model = HistoryViewModel(repository)

        composeRule.setContent {
            val state by model.uiState.collectAsState()
            val scope = rememberCoroutineScope()

            DroidMentorTheme(darkTheme = false) {
                ChatHistoryScreen(
                    groups = state.groups,
                    isLoading = state.isLoading,
                    errorMessage = state.errorMessage,
                    pendingDeletion = state.pendingDeletion,

                    searchQuery = state.searchQuery,
                    hasNoSearchResults = state.hasNoSearchResults,
                    pendingRename = state.pendingRename,

                    projects = state.projects,
                    pendingProjectName = state.pendingProjectName,
                    pendingProjectDeletion = state.pendingProjectDeletion,
                    pendingMoveConversation = state.pendingMoveConversation,

                    onAction = { action ->
                        scope.launch {
                            model.onAction(action)?.let {
                                effects.add(it)
                            }
                        }
                    },

                    onSettings = {},
                    onAbout = {},
                    showSearch = true
                )
            }
        }
    }

    private fun node(
        tag: String,
        useUnmergedTree: Boolean = false
    ) = composeRule.onNodeWithTag(
        tag,
        useUnmergedTree = useUnmergedTree
    )

    private fun scrollToProjects() {
        composeRule
            .onNode(hasScrollToKeyAction())
            .performScrollToKey("projects_section")
    }

    private fun scrollToConversation(
        conversation: Conversation
    ) {
        composeRule
            .onNode(hasScrollToKeyAction())
            .performScrollToKey(
                "conversation_${conversation.id.value}"
            )
    }

    private suspend fun createConversation(
        title: String,
        projectId: ProjectId? = null,
        answer: String? = null
    ): Conversation {

        val created = if (projectId == null) {
            repository.create()
        } else {
            repository.createInProject(projectId)
        }

        val conversation = created.append(
            Message(
                id = MessageId(UUID.randomUUID().toString()),
                role = Role.USER,
                content = title,
                sequence = 0L
            )
        )

        val updated = if (answer != null) {
            conversation.append(
                Message(
                    id = MessageId(UUID.randomUUID().toString()),
                    role = Role.MODEL,
                    content = answer,
                    sequence = 1L
                )
            )
        } else {
            conversation
        }

        repository.save(updated)

        return updated
    }

    private fun openMoveDialog(
        conversation: Conversation
    ) {
        node(
            HistoryTestTags.conversationOptions(
                conversation.id.value
            )
        ).performClick()

        node(
            HistoryTestTags.conversationMove(
                conversation.id.value
            )
        ).performClick()

        node(
            HistoryTestTags.MOVE_CONVERSATION_DIALOG
        ).assertIsDisplayed()
    }

    private fun openProjectOptions(
        projectId: ProjectId
    ) {
        node(
            HistoryTestTags.projectOptions(
                projectId.value
            )
        ).performClick()
    }

    // Empty History

    @Test
    fun newProjectButtonIsAvailableWhenHistoryIsEmpty() {
        setScreen()

        node(
            HistoryTestTags.PROJECT_LIST
        ).assertIsDisplayed()

        node(
            HistoryTestTags.NEW_PROJECT_BUTTON
        ).assertIsDisplayed()

        composeRule.onNodeWithText("PROJECTS")
            .assertIsDisplayed()
    }

    // Project creation

    @Test
    fun creatingProjectDisplaysExpandedFolder() {
        setScreen()

        node(
            HistoryTestTags.NEW_PROJECT_BUTTON
        ).performClick()

        node(
            HistoryTestTags.PROJECT_NAME_DIALOG
        ).assertIsDisplayed()

        node(
            HistoryTestTags.CONFIRM_PROJECT_NAME_BUTTON
        ).assertIsNotEnabled()

        node(
            HistoryTestTags.PROJECT_NAME_FIELD
        ).performTextInput("PDM Assignment")

        node(
            HistoryTestTags.CONFIRM_PROJECT_NAME_BUTTON
        ).performClick()

        node(
            HistoryTestTags.PROJECT_NAME_DIALOG
        ).assertDoesNotExist()

        val project = composeRule.runOnIdle {
            assertEquals(1, repository.projects.size)
            repository.projects.single()
        }

        composeRule.onNodeWithText("PDM Assignment")
            .assertIsDisplayed()

        node(
            HistoryTestTags.projectNewChat(
                project.id.value
            )
        ).assertIsDisplayed()

        composeRule.runOnIdle {
            assertTrue(repository.conversations.isEmpty())
        }
    }

    @Test
    fun blankProjectNameDisablesConfirmation() {
        setScreen()

        node(
            HistoryTestTags.NEW_PROJECT_BUTTON
        ).performClick()

        node(
            HistoryTestTags.PROJECT_NAME_FIELD
        ).performTextInput("   ")

        node(
            HistoryTestTags.CONFIRM_PROJECT_NAME_BUTTON
        ).assertIsNotEnabled()

        composeRule.runOnIdle {
            assertTrue(repository.projects.isEmpty())
        }
    }

    @Test
    fun cancellingProjectCreationDoesNotCreateProject() {
        setScreen()

        node(
            HistoryTestTags.NEW_PROJECT_BUTTON
        ).performClick()

        node(
            HistoryTestTags.PROJECT_NAME_FIELD
        ).performTextInput("Cancelled project")

        node(
            HistoryTestTags.CANCEL_PROJECT_NAME_BUTTON
        ).performClick()

        node(
            HistoryTestTags.PROJECT_NAME_DIALOG
        ).assertDoesNotExist()

        composeRule.onNodeWithText("Cancelled project")
            .assertDoesNotExist()

        composeRule.runOnIdle {
            assertTrue(repository.projects.isEmpty())
        }
    }

    // Project expansion

    @Test
    fun projectFolderCanBeExpandedAndCollapsed() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Room implementation",
                projectId = project.id
            )
        }

        setScreen()

        composeRule.onNodeWithText(project.name)
            .assertIsDisplayed()

        // Existing projects begin collapsed.

        composeRule.onNodeWithText(conversation.title)
            .assertDoesNotExist()

        node(
            HistoryTestTags.projectToggle(
                project.id.value
            )
        ).performClick()

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()

        node(
            HistoryTestTags.projectNewChat(
                project.id.value
            )
        ).assertIsDisplayed()

        node(
            HistoryTestTags.projectToggle(
                project.id.value
            )
        ).performClick()

        composeRule.onNodeWithText(conversation.title)
            .assertDoesNotExist()

        node(
            HistoryTestTags.projectNewChat(
                project.id.value
            )
        ).assertDoesNotExist()
    }

    // Project rename

    @Test
    fun renamingProjectUpdatesDisplayedName() {
        val project = runBlocking {
            repository.createProject("Original name")
        }

        setScreen()

        openProjectOptions(project.id)

        node(
            HistoryTestTags.projectRename(
                project.id.value
            )
        ).performClick()

        composeRule.onNodeWithText("Rename project")
            .assertIsDisplayed()

        node(
            HistoryTestTags.PROJECT_NAME_FIELD
        ).performTextReplacement("Updated name")

        node(
            HistoryTestTags.CONFIRM_PROJECT_NAME_BUTTON
        ).performClick()

        composeRule.onNodeWithText("Updated name")
            .assertIsDisplayed()

        composeRule.onNodeWithText("Original name")
            .assertDoesNotExist()

        composeRule.runOnIdle {
            assertEquals(
                "Updated name",
                repository.findProject(project.id)?.name
            )

            assertEquals(1, repository.projects.size)
        }
    }

    // Project deletion

    @Test
    fun deletingProjectReturnsConversationToHistory() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Important conversation",
                projectId = project.id
            )
        }

        setScreen()

        openProjectOptions(project.id)

        node(
            HistoryTestTags.projectDelete(
                project.id.value
            )
        ).performClick()

        node(
            HistoryTestTags.DELETE_PROJECT_DIALOG
        ).assertIsDisplayed()

        composeRule.onNodeWithText("Delete project?")
            .assertIsDisplayed()

        node(
            HistoryTestTags.CONFIRM_DELETE_PROJECT_BUTTON
        ).performClick()

        node(
            HistoryTestTags.DELETE_PROJECT_DIALOG
        ).assertDoesNotExist()

        composeRule.onNodeWithText(project.name)
            .assertDoesNotExist()

        scrollToConversation(conversation)

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()

        composeRule.runOnIdle {
            assertNull(
                repository.findProject(project.id)
            )

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )

            assertNull(
                repository.findMetadata(
                    conversation.id
                )?.projectId
            )

            assertTrue(effects.isEmpty())
        }
    }

    @Test
    fun cancellingProjectDeletionPreservesProject() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        setScreen()

        openProjectOptions(project.id)

        node(
            HistoryTestTags.projectDelete(
                project.id.value
            )
        ).performClick()

        node(
            HistoryTestTags.CANCEL_DELETE_PROJECT_BUTTON
        ).performClick()

        node(
            HistoryTestTags.DELETE_PROJECT_DIALOG
        ).assertDoesNotExist()

        composeRule.onNodeWithText(project.name)
            .assertIsDisplayed()

        composeRule.runOnIdle {
            assertNotNull(
                repository.findProject(project.id)
            )
        }
    }

    // Project-specific navigation

    @Test
    fun newChatInsideProjectEmitsCorrectNavigationEffect() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        setScreen()

        node(
            HistoryTestTags.projectToggle(
                project.id.value
            )
        ).performClick()

        node(
            HistoryTestTags.projectNewChat(
                project.id.value
            )
        ).performClick()

        composeRule.runOnIdle {
            assertEquals(
                listOf(
                    HistoryEffect.Navigate(
                        NavigationAction.NewChatInProject(
                            project.id
                        )
                    )
                ),
                effects
            )

            // Conversation creation belongs to the navigator.
            assertTrue(repository.conversations.isEmpty())
        }
    }

    @Test
    fun openingProjectConversationEmitsCorrectNavigationEffect() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Room implementation",
                projectId = project.id
            )
        }

        setScreen()

        node(
            HistoryTestTags.projectToggle(
                project.id.value
            )
        ).performClick()

        composeRule.onNodeWithText(conversation.title)
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                listOf(
                    HistoryEffect.Navigate(
                        NavigationAction.OpenConversation(
                            conversation.id
                        )
                    )
                ),
                effects
            )
        }
    }

    // Conversation movement

    @Test
    fun independentConversationCanBeMovedIntoProject() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation("Room implementation")
        }

        setScreen()

        scrollToConversation(conversation)

        openMoveDialog(conversation)

        node(
            HistoryTestTags.MOVE_TO_NO_PROJECT
        ).assertIsNotEnabled()

        node(
            HistoryTestTags.moveToProject(
                project.id.value
            )
        ).performClick()

        node(
            HistoryTestTags.MOVE_CONVERSATION_DIALOG
        ).assertDoesNotExist()

        scrollToProjects()

        node(
            HistoryTestTags.projectConversations(
                project.id.value
            )
        ).assertIsDisplayed()

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()

        composeRule.runOnIdle {
            assertEquals(
                project.id,
                repository.findMetadata(
                    conversation.id
                )?.projectId
            )

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )
        }
    }

    @Test
    fun conversationCanBeMovedBetweenProjects() {
        val first = runBlocking {
            repository.createProject("Project A")
        }

        val second = runBlocking {
            repository.createProject("Project B")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Room implementation",
                projectId = first.id
            )
        }

        setScreen()

        node(
            HistoryTestTags.projectToggle(
                first.id.value
            )
        ).performClick()

        openMoveDialog(conversation)

        // Moving to the current project is disabled.

        node(
            HistoryTestTags.moveToProject(
                first.id.value
            )
        ).assertIsNotEnabled()

        node(
            HistoryTestTags.moveToProject(
                second.id.value
            )
        ).performClick()

        composeRule.runOnIdle {
            assertEquals(
                second.id,
                repository.findMetadata(
                    conversation.id
                )?.projectId
            )

            assertEquals(2, repository.projects.size)

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )
        }

        scrollToProjects()

        node(
            HistoryTestTags.projectConversations(
                second.id.value
            )
        ).assertIsDisplayed()
    }

    @Test
    fun conversationCanBeRemovedFromProject() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Room implementation",
                projectId = project.id
            )
        }

        setScreen()

        node(
            HistoryTestTags.projectToggle(
                project.id.value
            )
        ).performClick()

        openMoveDialog(conversation)

        node(
            HistoryTestTags.MOVE_TO_NO_PROJECT
        ).performClick()

        node(
            HistoryTestTags.MOVE_CONVERSATION_DIALOG
        ).assertDoesNotExist()

        scrollToConversation(conversation)

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()

        composeRule.runOnIdle {
            assertNull(
                repository.findMetadata(
                    conversation.id
                )?.projectId
            )

            assertNotNull(
                repository.findProject(project.id)
            )

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )
        }
    }

    @Test
    fun cancellingConversationMovementPreservesMembership() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Room implementation",
                projectId = project.id
            )
        }

        setScreen()

        node(
            HistoryTestTags.projectToggle(
                project.id.value
            )
        ).performClick()

        openMoveDialog(conversation)

        node(
            HistoryTestTags.CANCEL_MOVE_CONVERSATION_BUTTON
        ).performClick()

        node(
            HistoryTestTags.MOVE_CONVERSATION_DIALOG
        ).assertDoesNotExist()

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()

        composeRule.runOnIdle {
            assertEquals(
                project.id,
                repository.findMetadata(
                    conversation.id
                )?.projectId
            )
        }
    }

    // Global search

    @Test
    fun searchFindsMessageContentInsideCollapsedProject() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Android development",
                projectId = project.id,
                answer = "Room provides local persistence"
            )
        }

        setScreen()

        composeRule.onNodeWithText(conversation.title)
            .assertDoesNotExist()

        node(
            HistoryTestTags.SEARCH_FIELD
        ).performTextInput("Room")

        node(
            HistoryTestTags.PROJECT_LIST
        ).assertDoesNotExist()

        composeRule.onNodeWithText("SEARCH RESULTS")
            .assertIsDisplayed()

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()

        composeRule.onNodeWithText(conversation.title)
            .performClick()

        composeRule.runOnIdle {
            assertEquals(
                listOf(
                    HistoryEffect.Navigate(
                        NavigationAction.OpenConversation(
                            conversation.id
                        )
                    )
                ),
                effects
            )
        }
    }

    @Test
    fun clearingSearchRestoresExpandedProjectFolder() {
        val project = runBlocking {
            repository.createProject("Project A")
        }

        val conversation = runBlocking {
            createConversation(
                title = "Room implementation",
                projectId = project.id
            )
        }

        setScreen()

        node(
            HistoryTestTags.projectToggle(
                project.id.value
            )
        ).performClick()

        node(
            HistoryTestTags.SEARCH_FIELD
        ).performTextInput("Room")

        node(
            HistoryTestTags.PROJECT_LIST
        ).assertDoesNotExist()

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()

        node(
            HistoryTestTags.CLEAR_SEARCH_BUTTON,
            useUnmergedTree = true
        ).performClick()

        scrollToProjects()

        node(
            HistoryTestTags.PROJECT_LIST
        ).assertIsDisplayed()

        node(
            HistoryTestTags.projectConversations(
                project.id.value
            )
        ).assertIsDisplayed()

        composeRule.onNodeWithText(conversation.title)
            .assertIsDisplayed()
    }

    @Test
    fun unmatchedSearchHidesProjectsAndDisplaysNoResults() {
        runBlocking {
            val project = repository.createProject(
                "Project A"
            )

            createConversation(
                title = "Room implementation",
                projectId = project.id
            )
        }

        setScreen()

        node(
            HistoryTestTags.SEARCH_FIELD
        ).performTextInput("Unknown topic")

        node(
            HistoryTestTags.NO_SEARCH_RESULTS
        ).assertIsDisplayed()

        node(
            HistoryTestTags.PROJECT_LIST
        ).assertDoesNotExist()

        composeRule.onNodeWithText("No conversations found.")
            .assertIsDisplayed()
    }
}