package ui.historyChat

import domain.model.Project
import domain.model.identity.ConversationId
import domain.model.identity.ProjectId
import domain.repository.ConversationRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import test.fakes.FakeConversationRepository
import test.fixtures.ConversationFixtures
import ui.navigation.NavigationAction

class HistoryProjectViewModelTest {

    // Helpers

    private fun summaries(
        vm: HistoryViewModel
    ): List<ConversationSummary> =
        vm.uiState.value.groups.flatMap {
            it.conversations
        }

    private fun projectSummary(
        vm: HistoryViewModel,
        id: ProjectId
    ): ProjectSummary =
        vm.uiState.value.projects.single {
            it.id == id.value
        }

    private suspend fun createProject(
        vm: HistoryViewModel,
        name: String
    ) {
        vm.onAction(
            ChatHistoryAction.RequestCreateProject
        )

        vm.onAction(
            ChatHistoryAction.ProjectNameChanged(name)
        )

        vm.onAction(
            ChatHistoryAction.ConfirmProjectName
        )
    }

    private suspend fun moveConversation(
        vm: HistoryViewModel,
        conversationId: ConversationId,
        projectId: ProjectId?
    ) {
        vm.onAction(
            ChatHistoryAction.RequestMoveConversation(
                conversationId.value
            )
        )

        vm.onAction(
            ChatHistoryAction.ConfirmMoveConversation(
                projectId?.value
            )
        )
    }

    // Initial state

    @Test
    fun emptyRepositoryHasNoProjects() = runTest {
        val repo = FakeConversationRepository()
        val vm = HistoryViewModel(repo)

        val state = vm.uiState.value

        assertTrue(state.projects.isEmpty())
        assertTrue(state.expandedProjectIds.isEmpty())
        assertTrue(summaries(vm).isEmpty())

        assertNull(state.pendingProjectName)
        assertNull(state.pendingProjectDeletion)
        assertNull(state.pendingMoveConversation)

        assertNull(state.errorMessage)
        assertFalse(state.isLoading)
    }

    @Test
    fun existingEmptyProjectsAreDisplayed() = runTest {
        val repo = FakeConversationRepository()

        val project = repo.createProject(
            "PDM Assignment"
        )

        val vm = HistoryViewModel(repo)

        val summary = projectSummary(vm, project.id)

        assertEquals(project.id.value, summary.id)
        assertEquals("PDM Assignment", summary.name)

        assertTrue(summary.conversations.isEmpty())
        assertEquals(0, summary.conversationCount)

        assertFalse(summary.isExpanded)
        assertTrue(summaries(vm).isEmpty())
    }

    // Project grouping

    @Test
    fun conversationsAreGroupedByProjectMembership() =
        runTest {
            val repo = FakeConversationRepository()

            val first = repo.createProject("Project A")
            val second = repo.createProject("Project B")

            val independent = repo.create()

            val firstChat = repo.createInProject(first.id)
            val secondChat = repo.createInProject(first.id)
            val thirdChat = repo.createInProject(second.id)

            val vm = HistoryViewModel(repo)

            assertEquals(
                listOf(independent.id.value),
                summaries(vm).map { it.id }
            )

            val firstSummary = projectSummary(vm, first.id)
            val secondSummary = projectSummary(vm, second.id)

            assertEquals(
                setOf(
                    firstChat.id.value,
                    secondChat.id.value
                ),
                firstSummary.conversations
                    .map { it.id }
                    .toSet()
            )

            assertEquals(
                listOf(thirdChat.id.value),
                secondSummary.conversations.map { it.id }
            )

            assertEquals(2, firstSummary.conversationCount)
            assertEquals(1, secondSummary.conversationCount)
        }

    @Test
    fun projectConversationsAreNotDuplicatedInHistory() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            val vm = HistoryViewModel(repo)

            assertTrue(summaries(vm).isEmpty())

            assertEquals(
                conversation.id.value,
                projectSummary(vm, project.id)
                    .conversations.single().id
            )
        }

    @Test
    fun pinnedProjectConversationsAppearFirstWithinProject() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val first = repo.createInProject(project.id)
            val second = repo.createInProject(project.id)

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.SetConversationPinned(
                    conversationId = first.id.value,
                    isPinned = true
                )
            )

            val conversations =
                projectSummary(vm, project.id).conversations

            assertEquals(
                listOf(
                    first.id.value,
                    second.id.value
                ),
                conversations.map { it.id }
            )

            assertTrue(conversations.first().isPinned)

            // Pinned project chats remain inside their project.
            assertTrue(summaries(vm).isEmpty())
        }

    // Project creation

    @Test
    fun requestCreateProjectOpensEmptyDialog() = runTest {
        val repo = FakeConversationRepository()
        val vm = HistoryViewModel(repo)

        assertNull(
            vm.onAction(
                ChatHistoryAction.RequestCreateProject
            )
        )

        val pending = requireNotNull(
            vm.uiState.value.pendingProjectName
        )

        assertTrue(pending.isCreating)
        assertEquals("", pending.name)
        assertNull(pending.projectId)
        assertFalse(pending.canConfirm)

        assertTrue(repo.projects.isEmpty())
    }

    @Test
    fun confirmingProjectCreationPersistsAndExpandsProject() =
        runTest {
            val repo = FakeConversationRepository()
            val vm = HistoryViewModel(repo)

            createProject(vm, "  PDM Assignment  ")

            val project = repo.projects.single()

            assertEquals("PDM Assignment", project.name)

            assertNull(vm.uiState.value.pendingProjectName)

            assertEquals(
                setOf(project.id.value),
                vm.uiState.value.expandedProjectIds
            )

            val summary = projectSummary(vm, project.id)

            assertTrue(summary.isExpanded)
            assertTrue(summary.conversations.isEmpty())

            assertTrue(repo.conversations.isEmpty())
            assertNull(repo.activeId)
        }

    @Test
    fun blankProjectNameCannotBeConfirmed() = runTest {
        val repo = FakeConversationRepository()
        val vm = HistoryViewModel(repo)

        createProject(vm, "   ")

        assertTrue(repo.projects.isEmpty())

        val pending = requireNotNull(
            vm.uiState.value.pendingProjectName
        )

        assertFalse(pending.canConfirm)
        assertTrue(pending.isCreating)
    }

    @Test
    fun cancellingProjectCreationDoesNotCreateProject() =
        runTest {
            val repo = FakeConversationRepository()
            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestCreateProject
            )

            vm.onAction(
                ChatHistoryAction.ProjectNameChanged(
                    "Cancelled project"
                )
            )

            vm.onAction(
                ChatHistoryAction.CancelProjectName
            )

            vm.onAction(
                ChatHistoryAction.ConfirmProjectName
            )

            assertNull(vm.uiState.value.pendingProjectName)
            assertTrue(repo.projects.isEmpty())
        }

    @Test
    fun projectCreationClearsActiveSearch() = runTest {
        val repo = FakeConversationRepository()
        val vm = HistoryViewModel(repo)

        vm.onAction(
            ChatHistoryAction.SearchQueryChanged("Room")
        )

        assertTrue(vm.uiState.value.isSearching)

        createProject(vm, "New project")

        assertEquals("", vm.uiState.value.searchQuery)
        assertFalse(vm.uiState.value.isSearching)

        assertTrue(
            vm.uiState.value.projects.single().isExpanded
        )
    }

    // Project rename

    @Test
    fun requestRenameProjectUsesExistingProjectName() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject(
                "Original name"
            )

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestRenameProject(
                    project.id.value
                )
            )

            val pending = requireNotNull(
                vm.uiState.value.pendingProjectName
            )

            assertFalse(pending.isCreating)
            assertTrue(pending.canConfirm)

            assertEquals(
                project.id.value,
                pending.projectId
            )

            assertEquals("Original name", pending.name)
        }

    @Test
    fun confirmingRenameUpdatesProjectWithoutChangingMembership() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject(
                "Original name"
            )

            val conversation = repo.createInProject(
                project.id
            )

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestRenameProject(
                    project.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.ProjectNameChanged(
                    "  Updated name  "
                )
            )

            vm.onAction(
                ChatHistoryAction.ConfirmProjectName
            )

            assertEquals(
                "Updated name",
                repo.findProject(project.id)?.name
            )

            assertEquals(
                "Updated name",
                projectSummary(vm, project.id).name
            )

            assertEquals(
                project.id,
                repo.findMetadata(conversation.id)?.projectId
            )

            assertEquals(
                conversation.id.value,
                projectSummary(vm, project.id)
                    .conversations.single().id
            )

            assertNull(vm.uiState.value.pendingProjectName)
        }

    @Test
    fun cancellingProjectRenamePreservesOriginalName() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject(
                "Original name"
            )

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestRenameProject(
                    project.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.ProjectNameChanged(
                    "Cancelled name"
                )
            )

            vm.onAction(
                ChatHistoryAction.CancelProjectName
            )

            assertEquals(
                "Original name",
                repo.findProject(project.id)?.name
            )

            assertNull(vm.uiState.value.pendingProjectName)
        }

    // Project deletion

    @Test
    fun requestingProjectDeletionDoesNotDeleteImmediately() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestDeleteProject(
                    project.id.value
                )
            )

            assertEquals(
                project.id.value,
                vm.uiState.value.pendingProjectDeletion?.id
            )

            assertNotNull(repo.findProject(project.id))
        }

    @Test
    fun deletingProjectReturnsItsConversationsToHistory() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            repo.rename(
                conversation.id,
                "Important conversation"
            )

            repo.setPinned(conversation.id, true)

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.ToggleProjectExpanded(
                    project.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.RequestDeleteProject(
                    project.id.value
                )
            )

            val effect = vm.onAction(
                ChatHistoryAction.ConfirmDeleteProject
            )

            // No ConversationDeleted navigation effect.
            assertNull(effect)

            assertTrue(repo.projects.isEmpty())
            assertTrue(vm.uiState.value.projects.isEmpty())

            assertTrue(
                vm.uiState.value.expandedProjectIds.isEmpty()
            )

            assertNull(
                vm.uiState.value.pendingProjectDeletion
            )

            assertEquals(
                conversation,
                repo.find(conversation.id)
            )

            val summary = summaries(vm).single()

            assertEquals(conversation.id.value, summary.id)
            assertEquals("Important conversation", summary.title)
            assertTrue(summary.isPinned)
            assertNull(summary.projectId)

            assertTrue(repo.deletedIds.isEmpty())
            assertEquals(conversation.id, repo.activeId)
        }

    @Test
    fun cancellingProjectDeletionPreservesProject() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestDeleteProject(
                    project.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.CancelDeleteProject
            )

            vm.onAction(
                ChatHistoryAction.ConfirmDeleteProject
            )

            assertNull(
                vm.uiState.value.pendingProjectDeletion
            )

            assertNotNull(repo.findProject(project.id))
        }

    // Project expansion

    @Test
    fun projectCanBeExpandedAndCollapsed() = runTest {
        val repo = FakeConversationRepository()

        val project = repo.createProject("Project A")

        val vm = HistoryViewModel(repo)

        assertFalse(
            projectSummary(vm, project.id).isExpanded
        )

        vm.onAction(
            ChatHistoryAction.ToggleProjectExpanded(
                project.id.value
            )
        )

        assertTrue(
            projectSummary(vm, project.id).isExpanded
        )

        assertTrue(
            project.id.value in
                    vm.uiState.value.expandedProjectIds
        )

        vm.onAction(
            ChatHistoryAction.ToggleProjectExpanded(
                project.id.value
            )
        )

        assertFalse(
            projectSummary(vm, project.id).isExpanded
        )

        assertTrue(
            vm.uiState.value.expandedProjectIds.isEmpty()
        )
    }

    @Test
    fun multipleProjectsCanBeExpandedIndependently() =
        runTest {
            val repo = FakeConversationRepository()

            val first = repo.createProject("Project A")
            val second = repo.createProject("Project B")

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.ToggleProjectExpanded(
                    first.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.ToggleProjectExpanded(
                    second.id.value
                )
            )

            assertTrue(
                projectSummary(vm, first.id).isExpanded
            )

            assertTrue(
                projectSummary(vm, second.id).isExpanded
            )

            vm.onAction(
                ChatHistoryAction.ToggleProjectExpanded(
                    first.id.value
                )
            )

            assertFalse(
                projectSummary(vm, first.id).isExpanded
            )

            assertTrue(
                projectSummary(vm, second.id).isExpanded
            )
        }

    @Test
    fun refreshPreservesProjectExpansionState() = runTest {
        val repo = FakeConversationRepository()

        val project = repo.createProject("Project A")

        val vm = HistoryViewModel(repo)

        vm.onAction(
            ChatHistoryAction.ToggleProjectExpanded(
                project.id.value
            )
        )

        repo.createInProject(project.id)

        vm.refresh()

        val summary = projectSummary(vm, project.id)

        assertTrue(summary.isExpanded)
        assertEquals(1, summary.conversationCount)
    }

    @Test
    fun refreshRemovesExpansionStateForDeletedProject() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.ToggleProjectExpanded(
                    project.id.value
                )
            )

            repo.deleteProject(project.id)

            vm.refresh()

            assertTrue(vm.uiState.value.projects.isEmpty())

            assertTrue(
                vm.uiState.value.expandedProjectIds.isEmpty()
            )
        }

    // Project-specific navigation

    @Test
    fun newProjectConversationEmitsNavigationEffect() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val vm = HistoryViewModel(repo)

            val effect = vm.onAction(
                ChatHistoryAction.NewConversationInProject(
                    project.id.value
                )
            )

            assertEquals(
                HistoryEffect.Navigate(
                    NavigationAction.NewChatInProject(
                        project.id
                    )
                ),
                effect
            )

            // Actual conversation creation belongs to the navigator.
            assertTrue(repo.conversations.isEmpty())
            assertNull(repo.activeId)

            assertTrue(
                projectSummary(vm, project.id).isExpanded
            )
        }

    @Test
    fun newConversationInMissingProjectHasNoEffect() =
        runTest {
            val repo = FakeConversationRepository()

            val vm = HistoryViewModel(repo)

            assertNull(
                vm.onAction(
                    ChatHistoryAction.NewConversationInProject(
                        "missing-project"
                    )
                )
            )

            assertTrue(repo.conversations.isEmpty())
            assertNull(repo.activeId)
        }

    @Test
    fun openingProjectConversationUsesExistingNavigationAction() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            val independent = repo.create()

            val vm = HistoryViewModel(repo)

            val effect = vm.onAction(
                ChatHistoryAction.OpenConversation(
                    conversation.id.value
                )
            )

            assertEquals(
                HistoryEffect.Navigate(
                    NavigationAction.OpenConversation(
                        conversation.id
                    )
                ),
                effect
            )

            // The navigator remains responsible for activation.
            assertEquals(independent.id, repo.activeId)
        }

    // Conversation movement

    @Test
    fun requestMoveConversationOpensDestinationDialog() =
        runTest {
            val repo = FakeConversationRepository()

            val conversation = repo.create()

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestMoveConversation(
                    conversation.id.value
                )
            )

            assertEquals(
                conversation.id.value,
                vm.uiState.value.pendingMoveConversation?.id
            )

            assertNull(
                repo.findMetadata(conversation.id)?.projectId
            )
        }

    @Test
    fun movingIndependentConversationIntoProjectUpdatesGroups() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.create()

            val vm = HistoryViewModel(repo)

            assertEquals(
                conversation.id.value,
                summaries(vm).single().id
            )

            moveConversation(
                vm,
                conversation.id,
                project.id
            )

            assertNull(
                vm.uiState.value.pendingMoveConversation
            )

            assertTrue(summaries(vm).isEmpty())

            assertEquals(
                project.id,
                repo.findMetadata(conversation.id)?.projectId
            )

            val summary = projectSummary(vm, project.id)

            assertTrue(summary.isExpanded)

            assertEquals(
                conversation.id.value,
                summary.conversations.single().id
            )
        }

    @Test
    fun movingConversationBetweenProjectsUpdatesBothFolders() =
        runTest {
            val repo = FakeConversationRepository()

            val first = repo.createProject("Project A")
            val second = repo.createProject("Project B")

            val conversation = repo.createInProject(
                first.id
            )

            val vm = HistoryViewModel(repo)

            moveConversation(
                vm,
                conversation.id,
                second.id
            )

            assertTrue(
                projectSummary(vm, first.id)
                    .conversations.isEmpty()
            )

            val destination = projectSummary(
                vm,
                second.id
            )

            assertEquals(
                conversation.id.value,
                destination.conversations.single().id
            )

            assertTrue(destination.isExpanded)

            assertTrue(summaries(vm).isEmpty())

            assertEquals(
                second.id,
                repo.findMetadata(conversation.id)?.projectId
            )
        }

    @Test
    fun removingConversationFromProjectReturnsItToHistory() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            repo.rename(conversation.id, "Custom title")
            repo.setPinned(conversation.id, true)

            val vm = HistoryViewModel(repo)

            moveConversation(
                vm,
                conversation.id,
                null
            )

            assertTrue(
                projectSummary(vm, project.id)
                    .conversations.isEmpty()
            )

            val summary = summaries(vm).single()

            assertEquals(conversation.id.value, summary.id)
            assertEquals("Custom title", summary.title)
            assertTrue(summary.isPinned)
            assertNull(summary.projectId)

            assertNotNull(repo.findProject(project.id))
        }

    @Test
    fun cancellingConversationMovementPreservesMembership() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestMoveConversation(
                    conversation.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.CancelMoveConversation
            )

            vm.onAction(
                ChatHistoryAction.ConfirmMoveConversation(null)
            )

            assertNull(
                vm.uiState.value.pendingMoveConversation
            )

            assertEquals(
                project.id,
                repo.findMetadata(conversation.id)?.projectId
            )
        }

    // Global search

    @Test
    fun searchIncludesChatsInsideCollapsedProjects() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            repo.save(
                ConversationFixtures.conversation(
                    conversation.id.value,
                    "Android development",
                    "Room persistence"
                )
            )

            val vm = HistoryViewModel(repo)

            assertFalse(
                projectSummary(vm, project.id).isExpanded
            )

            vm.onAction(
                ChatHistoryAction.SearchQueryChanged("Room")
            )

            assertTrue(vm.uiState.value.isSearching)

            assertFalse(
                vm.uiState.value.hasNoSearchResults
            )

            assertEquals(
                conversation.id.value,
                summaries(vm).single().id
            )

            assertEquals(
                project.id.value,
                summaries(vm).single().projectId
            )

            assertFalse(
                projectSummary(vm, project.id).isExpanded
            )
        }

    @Test
    fun globalSearchReturnsPinnedMatchesFirstAcrossProjects() =
        runTest {
            val repo = FakeConversationRepository()

            val first = repo.createProject("Project A")
            val second = repo.createProject("Project B")

            val firstChat = repo.createInProject(first.id)

            repo.save(
                ConversationFixtures.conversation(
                    firstChat.id.value,
                    "Room database"
                )
            )

            val secondChat = repo.createInProject(second.id)

            repo.save(
                ConversationFixtures.conversation(
                    secondChat.id.value,
                    "Room migration"
                )
            )

            val independent = repo.create()

            repo.save(
                ConversationFixtures.conversation(
                    independent.id.value,
                    "Room queries"
                )
            )

            repo.setPinned(firstChat.id, true)

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.SearchQueryChanged("room")
            )

            val results = summaries(vm)

            assertEquals(
                listOf(
                    firstChat.id.value,
                    independent.id.value,
                    secondChat.id.value
                ),
                results.map { it.id }
            )

            assertEquals(3, results.size)

            assertEquals(
                3,
                results.map { it.id }.distinct().size
            )

            assertEquals(
                "Search results",
                vm.uiState.value.groups.single().title
            )
        }

    @Test
    fun clearingSearchRestoresProjectGroupingAndExpansion() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            repo.save(
                ConversationFixtures.conversation(
                    conversation.id.value,
                    "Room database"
                )
            )

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.ToggleProjectExpanded(
                    project.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.SearchQueryChanged("Room")
            )

            assertEquals(1, summaries(vm).size)

            vm.onAction(
                ChatHistoryAction.ClearSearch
            )

            assertFalse(vm.uiState.value.isSearching)
            assertTrue(summaries(vm).isEmpty())

            val summary = projectSummary(vm, project.id)

            assertTrue(summary.isExpanded)

            assertEquals(
                conversation.id.value,
                summary.conversations.single().id
            )
        }

    @Test
    fun unmatchedSearchReportsNoResultsEvenWhenProjectsExist() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            repo.save(
                ConversationFixtures.conversation(
                    conversation.id.value,
                    "Room database"
                )
            )

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.SearchQueryChanged(
                    "Unknown search term"
                )
            )

            assertTrue(vm.uiState.value.isSearching)

            assertTrue(
                vm.uiState.value.hasNoSearchResults
            )

            assertTrue(summaries(vm).isEmpty())

            assertEquals(
                1,
                vm.uiState.value.projects.size
            )
        }

    // External repository changes

    @Test
    fun refreshDisplaysExternallyCreatedProject() =
        runTest {
            val repo = FakeConversationRepository()
            val vm = HistoryViewModel(repo)

            val project = repo.createProject(
                "External project"
            )

            vm.refresh()

            assertEquals(
                project.id.value,
                vm.uiState.value.projects.single().id
            )
        }

    @Test
    fun refreshPreservesUnconfirmedProjectName() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject(
                "Original name"
            )

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestRenameProject(
                    project.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.ProjectNameChanged(
                    "Unconfirmed name"
                )
            )

            repo.createInProject(project.id)

            vm.refresh()

            assertEquals(
                "Unconfirmed name",
                vm.uiState.value.pendingProjectName?.name
            )

            assertEquals(
                "Original name",
                repo.findProject(project.id)?.name
            )
        }

    @Test
    fun refreshRemovesRenameDialogForDeletedProject() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestRenameProject(
                    project.id.value
                )
            )

            repo.deleteProject(project.id)

            vm.refresh()

            assertNull(
                vm.uiState.value.pendingProjectName
            )
        }

    @Test
    fun refreshRemovesDeletionDialogForDeletedProject() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestDeleteProject(
                    project.id.value
                )
            )

            repo.deleteProject(project.id)

            vm.refresh()

            assertNull(
                vm.uiState.value.pendingProjectDeletion
            )
        }

    @Test
    fun refreshRemovesMoveDialogForDeletedConversation() =
        runTest {
            val repo = FakeConversationRepository()

            val conversation = repo.create()

            val vm = HistoryViewModel(repo)

            vm.onAction(
                ChatHistoryAction.RequestMoveConversation(
                    conversation.id.value
                )
            )

            repo.delete(conversation.id)

            vm.refresh()

            assertNull(
                vm.uiState.value.pendingMoveConversation
            )
        }

    // Error handling

    @Test
    fun projectCreationFailureReportsErrorAndPreservesInput() =
        runTest {
            val repo = FakeConversationRepository()

            val failed = object : ConversationRepository by repo {

                override suspend fun createProject(
                    name: String
                ): Project {
                    error("Project creation failed")
                }
            }

            val vm = HistoryViewModel(failed)

            createProject(vm, "Project A")

            assertEquals(
                "Unable to save project.",
                vm.uiState.value.errorMessage
            )

            assertEquals(
                "Project A",
                vm.uiState.value.pendingProjectName?.name
            )

            assertTrue(repo.projects.isEmpty())
        }

    @Test
    fun projectRenameFailurePreservesOriginalProject() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject(
                "Original name"
            )

            val failed = object : ConversationRepository by repo {

                override suspend fun renameProject(
                    id: ProjectId,
                    name: String
                ) {
                    error("Project rename failed")
                }
            }

            val vm = HistoryViewModel(failed)

            vm.onAction(
                ChatHistoryAction.RequestRenameProject(
                    project.id.value
                )
            )

            vm.onAction(
                ChatHistoryAction.ProjectNameChanged(
                    "Updated name"
                )
            )

            vm.onAction(
                ChatHistoryAction.ConfirmProjectName
            )

            assertEquals(
                "Unable to save project.",
                vm.uiState.value.errorMessage
            )

            assertEquals(
                "Original name",
                repo.findProject(project.id)?.name
            )

            assertEquals(
                "Updated name",
                vm.uiState.value.pendingProjectName?.name
            )
        }

    @Test
    fun projectDeletionFailurePreservesProjectAndConversations() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            val failed = object : ConversationRepository by repo {

                override suspend fun deleteProject(
                    id: ProjectId
                ) {
                    error("Project deletion failed")
                }
            }

            val vm = HistoryViewModel(failed)

            vm.onAction(
                ChatHistoryAction.RequestDeleteProject(
                    project.id.value
                )
            )

            val effect = vm.onAction(
                ChatHistoryAction.ConfirmDeleteProject
            )

            assertNull(effect)

            assertEquals(
                "Unable to delete project.",
                vm.uiState.value.errorMessage
            )

            assertNotNull(repo.findProject(project.id))

            assertEquals(
                project.id,
                repo.findMetadata(conversation.id)?.projectId
            )

            assertNotNull(
                vm.uiState.value.pendingProjectDeletion
            )
        }

    @Test
    fun conversationMovementFailurePreservesOriginalMembership() =
        runTest {
            val repo = FakeConversationRepository()

            val first = repo.createProject("Project A")
            val second = repo.createProject("Project B")

            val conversation = repo.createInProject(
                first.id
            )

            val failed = object : ConversationRepository by repo {

                override suspend fun moveToProject(
                    conversationId: ConversationId,
                    projectId: ProjectId?
                ) {
                    error("Conversation movement failed")
                }
            }

            val vm = HistoryViewModel(failed)

            moveConversation(
                vm,
                conversation.id,
                second.id
            )

            assertEquals(
                "Unable to move conversation.",
                vm.uiState.value.errorMessage
            )

            assertEquals(
                first.id,
                repo.findMetadata(conversation.id)?.projectId
            )

            assertNotNull(
                vm.uiState.value.pendingMoveConversation
            )
        }

    @Test
    fun movingConversationToMissingProjectReportsError() =
        runTest {
            val repo = FakeConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(
                project.id
            )

            val vm = HistoryViewModel(repo)

            moveConversation(
                vm,
                conversation.id,
                ProjectId("missing-project")
            )

            assertEquals(
                "Unable to move conversation.",
                vm.uiState.value.errorMessage
            )

            assertEquals(
                project.id,
                repo.findMetadata(conversation.id)?.projectId
            )
        }
}