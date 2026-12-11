package platform.navigation

import androidx.compose.runtime.saveable.SaverScope
import domain.model.identity.ProjectId
import domain.repository.InMemoryConversationRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import ui.navigation.NavigationAction

class DroidMentorNavigatorTest {

    private fun newNavigator(): DroidMentorNavigator =
        DroidMentorNavigator(
            repository = InMemoryConversationRepository()
        )

    private val testScope = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    private fun savedRoutes(
        navigator: DroidMentorNavigator,
        repository: InMemoryConversationRepository
    ): ArrayList<String> =
        with(DroidMentorNavigator.saver(repository)) {
            with(testScope) {
                save(navigator)!!
            }
        }

    // Existing navigation tests

    @Test
    fun startsAtTitle() = runTest {
        val navigator = newNavigator()

        assertEquals(
            DroidMentorDestination.Title,
            navigator.currentDestination
        )

        assertFalse(navigator.canGoBack)
        assertNull(navigator.currentConversationId)
    }

    @Test
    fun newChatCreatesUniqueConversationIds() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.NewChat)
        val firstId = navigator.currentConversationId

        navigator.handle(NavigationAction.NewChat)
        val secondId = navigator.currentConversationId

        assertNotNull(firstId)
        assertNotNull(secondId)
        assertNotEquals(firstId, secondId)
    }

    @Test
    fun openingHistoryKeepsCurrentChat() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.NewChat)

        val originalDestination =
            navigator.currentDestination

        navigator.handle(NavigationAction.OpenHistory)

        assertTrue(navigator.isHistoryOpen)

        assertEquals(
            originalDestination,
            navigator.currentDestination
        )
    }

    @Test
    fun backClosesHistoryBeforeLeavingChat() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.NewChat)

        val chatDestination =
            navigator.currentDestination

        navigator.handle(NavigationAction.OpenHistory)
        navigator.handle(NavigationAction.Back)

        assertFalse(navigator.isHistoryOpen)

        assertEquals(
            chatDestination,
            navigator.currentDestination
        )
    }

    @Test
    fun secondBackReturnsToTitle() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.NewChat)
        navigator.handle(NavigationAction.OpenHistory)

        navigator.back()
        navigator.back()

        assertEquals(
            DroidMentorDestination.Title,
            navigator.currentDestination
        )
    }

    @Test
    fun selectingCurrentConversationDoesNotDuplicateRoute() =
        runTest {
            val navigator = newNavigator()

            navigator.handle(NavigationAction.NewChat)

            val id = navigator.currentConversationId!!

            navigator.handle(NavigationAction.OpenHistory)

            navigator.handle(
                NavigationAction.OpenConversation(id)
            )

            assertFalse(navigator.isHistoryOpen)
            assertEquals(id, navigator.currentConversationId)

            navigator.back()

            assertEquals(
                DroidMentorDestination.Title,
                navigator.currentDestination
            )
        }

    @Test
    fun selectingExistingConversationPreservesId() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.NewChat)

        val id = navigator.currentConversationId!!

        navigator.handle(NavigationAction.OpenTitle)

        navigator.handle(
            NavigationAction.OpenConversation(id)
        )

        assertEquals(id, navigator.currentConversationId)

        navigator.handle(NavigationAction.OpenSettings)

        assertNull(navigator.currentConversationId)

        navigator.back()

        assertEquals(id, navigator.currentConversationId)
    }

    @Test
    fun selectingPreviousConversationReusesRoute() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.NewChat)

        val firstId = navigator.currentConversationId!!

        navigator.handle(NavigationAction.NewChat)

        navigator.handle(
            NavigationAction.OpenConversation(firstId)
        )

        assertEquals(firstId, navigator.currentConversationId)

        navigator.back()

        assertEquals(
            DroidMentorDestination.Title,
            navigator.currentDestination
        )
    }

    @Test
    fun titleClearsNavigationHistoryAndDrawer() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.NewChat)
        navigator.handle(NavigationAction.OpenHistory)
        navigator.handle(NavigationAction.OpenTitle)

        assertEquals(
            DroidMentorDestination.Title,
            navigator.currentDestination
        )

        assertFalse(navigator.isHistoryOpen)
        assertFalse(navigator.canGoBack)
    }

    @Test
    fun settingsAndAboutReturnToPreviousScreen() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.OpenSettings)

        assertEquals(
            DroidMentorDestination.Settings,
            navigator.currentDestination
        )

        navigator.back()

        assertEquals(
            DroidMentorDestination.Title,
            navigator.currentDestination
        )

        navigator.handle(NavigationAction.OpenAbout)

        assertEquals(
            DroidMentorDestination.About,
            navigator.currentDestination
        )

        navigator.back()

        assertEquals(
            DroidMentorDestination.Title,
            navigator.currentDestination
        )
    }

    @Test
    fun navigatingToSettingsClosesDrawer() = runTest {
        val navigator = newNavigator()

        navigator.handle(NavigationAction.OpenHistory)
        navigator.handle(NavigationAction.OpenSettings)

        assertFalse(navigator.isHistoryOpen)

        assertEquals(
            DroidMentorDestination.Settings,
            navigator.currentDestination
        )
    }

    @Test
    fun backAtTitleDoesNothing() = runTest {
        val navigator = newNavigator()

        navigator.back()

        assertEquals(
            DroidMentorDestination.Title,
            navigator.currentDestination
        )

        assertFalse(navigator.canGoBack)
    }

    // Project-specific conversation creation

    @Test
    fun newProjectChatCreatesActivatesAndOpensConversation() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val navigator = DroidMentorNavigator(
                repository = repository
            )

            val project = repository.createProject(
                "PDM Assignment"
            )

            navigator.handle(
                NavigationAction.OpenHistory
            )

            assertTrue(navigator.isHistoryOpen)

            navigator.handle(
                NavigationAction.NewChatInProject(
                    project.id
                )
            )

            val conversationId = requireNotNull(
                navigator.currentConversationId
            )

            assertFalse(navigator.isHistoryOpen)

            assertEquals(
                DroidMentorDestination.ActiveChat(
                    conversationId
                ),
                navigator.currentDestination
            )

            assertEquals(
                conversationId,
                repository.activeId
            )

            assertEquals(
                conversationId,
                repository.resumableId()
            )

            assertEquals(
                project.id,
                repository.findMetadata(
                    conversationId
                )?.projectId
            )

            assertEquals(
                1,
                repository.conversations.size
            )

            assertTrue(navigator.canGoBack)
        }

    @Test
    fun multipleProjectChatsHaveUniqueIdentities() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val navigator = DroidMentorNavigator(
                repository = repository
            )

            val project = repository.createProject(
                "Project A"
            )

            navigator.handle(
                NavigationAction.NewChatInProject(
                    project.id
                )
            )

            val first = requireNotNull(
                navigator.currentConversationId
            )

            navigator.handle(
                NavigationAction.NewChatInProject(
                    project.id
                )
            )

            val second = requireNotNull(
                navigator.currentConversationId
            )

            assertNotEquals(first, second)

            assertEquals(
                2,
                repository.conversations.size
            )

            assertEquals(
                project.id,
                repository.findMetadata(first)?.projectId
            )

            assertEquals(
                project.id,
                repository.findMetadata(second)?.projectId
            )

            assertEquals(second, repository.activeId)
        }

    @Test
    fun normalNewChatDoesNotInheritCurrentProject() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val navigator = DroidMentorNavigator(
                repository = repository
            )

            val project = repository.createProject(
                "Project A"
            )

            navigator.handle(
                NavigationAction.NewChatInProject(
                    project.id
                )
            )

            val projectChat = requireNotNull(
                navigator.currentConversationId
            )

            navigator.handle(
                NavigationAction.NewChat
            )

            val independentChat = requireNotNull(
                navigator.currentConversationId
            )

            assertNotEquals(
                projectChat,
                independentChat
            )

            assertEquals(
                project.id,
                repository.findMetadata(
                    projectChat
                )?.projectId
            )

            assertNull(
                repository.findMetadata(
                    independentChat
                )?.projectId
            )

            assertEquals(
                independentChat,
                repository.activeId
            )

            assertEquals(
                2,
                repository.conversations.size
            )
        }

    @Test
    fun newChatInMissingProjectPreservesNavigationAndSelection() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val navigator = DroidMentorNavigator(
                repository = repository
            )

            navigator.handle(
                NavigationAction.NewChat
            )

            val originalId = requireNotNull(
                navigator.currentConversationId
            )

            val originalDestination =
                navigator.currentDestination

            navigator.handle(
                NavigationAction.OpenHistory
            )

            navigator.handle(
                NavigationAction.NewChatInProject(
                    ProjectId("missing-project")
                )
            )

            assertEquals(
                originalDestination,
                navigator.currentDestination
            )

            assertEquals(
                originalId,
                repository.activeId
            )

            assertEquals(
                1,
                repository.conversations.size
            )

            // An invalid project request must not close History.
            assertTrue(navigator.isHistoryOpen)
        }

    // Project conversation navigation

    @Test
    fun backFromProjectChatRestoresPreviousConversation() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val navigator = DroidMentorNavigator(
                repository = repository
            )

            val firstProject = repository.createProject(
                "Project A"
            )

            val secondProject = repository.createProject(
                "Project B"
            )

            navigator.handle(
                NavigationAction.NewChatInProject(
                    firstProject.id
                )
            )

            val firstChat = requireNotNull(
                navigator.currentConversationId
            )

            navigator.handle(
                NavigationAction.NewChatInProject(
                    secondProject.id
                )
            )

            val secondChat = requireNotNull(
                navigator.currentConversationId
            )

            assertEquals(
                secondChat,
                repository.activeId
            )

            navigator.back()

            assertEquals(
                firstChat,
                navigator.currentConversationId
            )

            assertEquals(
                firstChat,
                repository.activeId
            )

            assertEquals(
                firstProject.id,
                repository.findMetadata(firstChat)?.projectId
            )

            assertEquals(
                secondProject.id,
                repository.findMetadata(secondChat)?.projectId
            )

            assertEquals(
                2,
                repository.conversations.size
            )

            navigator.back()

            assertEquals(
                DroidMentorDestination.Title,
                navigator.currentDestination
            )

            assertNull(repository.activeId)

            assertEquals(
                2,
                repository.conversations.size
            )
        }

    @Test
    fun openingExistingProjectChatUsesSameConversationRoute() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val navigator = DroidMentorNavigator(
                repository = repository
            )

            val project = repository.createProject(
                "Project A"
            )

            val projectChat = repository.createInProject(
                project.id
            )

            navigator.handle(
                NavigationAction.OpenHistory
            )

            navigator.handle(
                NavigationAction.OpenConversation(
                    projectChat.id
                )
            )

            assertFalse(navigator.isHistoryOpen)

            assertEquals(
                DroidMentorDestination.ActiveChat(
                    projectChat.id
                ),
                navigator.currentDestination
            )

            assertEquals(
                projectChat.id,
                repository.activeId
            )

            assertEquals(
                project.id,
                repository.findMetadata(
                    projectChat.id
                )?.projectId
            )

            assertEquals(
                1,
                repository.conversations.size
            )

            navigator.back()

            assertEquals(
                DroidMentorDestination.Title,
                navigator.currentDestination
            )
        }

    @Test
    fun movingActiveConversationDoesNotChangeNavigationRoute() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val navigator = DroidMentorNavigator(
                repository = repository
            )

            val firstProject = repository.createProject(
                "Project A"
            )

            val secondProject = repository.createProject(
                "Project B"
            )

            navigator.handle(
                NavigationAction.NewChatInProject(
                    firstProject.id
                )
            )

            val id = requireNotNull(
                navigator.currentConversationId
            )

            val originalDestination =
                navigator.currentDestination

            repository.moveToProject(
                id,
                secondProject.id
            )

            assertEquals(
                originalDestination,
                navigator.currentDestination
            )

            assertEquals(
                id,
                navigator.currentConversationId
            )

            assertEquals(
                id,
                repository.activeId
            )

            assertEquals(
                secondProject.id,
                repository.findMetadata(id)?.projectId
            )

            repository.moveToProject(id, null)

            assertEquals(
                originalDestination,
                navigator.currentDestination
            )

            assertEquals(
                id,
                repository.activeId
            )

            assertNull(
                repository.findMetadata(id)?.projectId
            )
        }

    // Saved-state restoration

    @Test
    fun restoredNavigatorPreservesProjectConversation() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val project = repository.createProject(
                "Project A"
            )

            val before = DroidMentorNavigator(
                repository = repository
            )

            before.handle(
                NavigationAction.NewChatInProject(
                    project.id
                )
            )

            val id = requireNotNull(
                before.currentConversationId
            )

            before.handle(
                NavigationAction.OpenSettings
            )

            val routes = savedRoutes(
                before,
                repository
            )

            val restored = requireNotNull(
                DroidMentorNavigator
                    .saver(repository)
                    .restore(routes)
            )

            assertEquals(
                DroidMentorDestination.Settings,
                restored.currentDestination
            )

            restored.back()

            assertEquals(
                DroidMentorDestination.ActiveChat(id),
                restored.currentDestination
            )

            assertEquals(
                id,
                repository.activeId
            )

            assertEquals(
                project.id,
                repository.findMetadata(id)?.projectId
            )

            assertEquals(
                1,
                repository.conversations.size
            )
        }

    @Test
    fun deletingProjectDoesNotInvalidateSavedConversationRoute() =
        runTest {
            val repository =
                InMemoryConversationRepository()

            val project = repository.createProject(
                "Project A"
            )

            val before = DroidMentorNavigator(
                repository = repository
            )

            before.handle(
                NavigationAction.NewChatInProject(
                    project.id
                )
            )

            val id = requireNotNull(
                before.currentConversationId
            )

            val originalConversation =
                repository.find(id)

            val routes = savedRoutes(
                before,
                repository
            )

            repository.deleteProject(project.id)

            assertTrue(repository.projects.isEmpty())

            assertNull(
                repository.findMetadata(id)?.projectId
            )

            assertEquals(
                originalConversation,
                repository.find(id)
            )

            val restored = requireNotNull(
                DroidMentorNavigator
                    .saver(repository)
                    .restore(routes)
            )

            restored.synchronizeActiveConversation()

            assertEquals(
                DroidMentorDestination.ActiveChat(id),
                restored.currentDestination
            )

            assertEquals(
                id,
                restored.currentConversationId
            )

            assertEquals(
                id,
                repository.activeId
            )

            assertEquals(
                id,
                repository.resumableId()
            )

            assertEquals(
                1,
                repository.conversations.size
            )
        }
}