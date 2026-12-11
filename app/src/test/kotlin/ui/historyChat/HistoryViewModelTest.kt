package ui.historyChat

import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.identity.ConversationId
import domain.repository.ConversationRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import test.fakes.FakeConversationRepository
import test.fixtures.ConversationFixtures
import ui.navigation.NavigationAction
import java.util.Calendar

class HistoryViewModelTest {

    // Existing History tests

    @Test
    fun emptyRepository_showsEmptyWithoutFailure() = runTest {
        val vm = HistoryViewModel(FakeConversationRepository())

        assertTrue(summaries(vm).isEmpty())
        assertNull(vm.uiState.value.errorMessage)
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun populatedRepository_usesNewestFirstAndActiveLabel() = runTest {
        val a = ConversationFixtures.conversation("A", "First question")
        val b = ConversationFixtures.conversation("B", "Second question")

        val repo = FakeConversationRepository(listOf(b, a), a.id)
        val vm = HistoryViewModel(repo)

        assertEquals(
            listOf("B", "A"),
            summaries(vm).map { it.id }
        )

        assertEquals(
            listOf("Saved", "Active"),
            summaries(vm).map { it.lastActivity }
        )

        assertEquals(
            "Second question",
            summaries(vm).first().title
        )
    }

    @Test
    fun externalRepositoryUpdate_isProjectedAfterRefresh() = runTest {
        val repo = FakeConversationRepository()
        val vm = HistoryViewModel(repo)

        val a = repo.create()

        repo.save(
            ConversationFixtures.conversation(a.id.value, "New text")
        )

        vm.refresh()

        assertEquals("New text", summaries(vm).single().title)
        assertEquals("Active", summaries(vm).single().lastActivity)
    }

    @Test
    fun openExisting_returnsNavigationEffect_withoutMutatingSelection() = runTest {
        val a = ConversationFixtures.conversation("A")
        val b = ConversationFixtures.conversation("B")

        val repo = FakeConversationRepository(listOf(a, b), b.id)
        val vm = HistoryViewModel(repo)

        val effect = vm.onAction(
            ChatHistoryAction.OpenConversation("A")
        )

        assertEquals(
            HistoryEffect.Navigate(
                NavigationAction.OpenConversation(a.id)
            ),
            effect
        )

        assertEquals(b.id, repo.activeId)
    }

    @Test
    fun openMissing_hasNoEffect() = runTest {
        val vm = HistoryViewModel(FakeConversationRepository())

        assertNull(
            vm.onAction(
                ChatHistoryAction.OpenConversation("missing")
            )
        )
    }

    @Test
    fun deleteInactive_removesOnlyTargetAndEmitsCleanup() = runTest {
        val a = ConversationFixtures.conversation("A", "A question")
        val b = ConversationFixtures.conversation("B", "B question")

        val repo = FakeConversationRepository(listOf(a, b), b.id)
        val vm = HistoryViewModel(repo)

        assertEquals(
            HistoryEffect.ConversationDeleted(a.id),
            confirmDelete(vm, "A")
        )

        assertEquals(listOf(b), repo.conversations)
        assertEquals(b.id, repo.activeId)
        assertEquals(listOf(a.id), repo.deletedIds)
        assertEquals(listOf("B"), summaries(vm).map { it.id })
    }

    @Test
    fun deleteActive_clearsSelectionAndKeepsOtherConversation() = runTest {
        val a = ConversationFixtures.conversation("A")
        val b = ConversationFixtures.conversation("B")

        val repo = FakeConversationRepository(listOf(a, b), a.id)
        val vm = HistoryViewModel(repo)

        assertEquals(
            HistoryEffect.ConversationDeleted(a.id),
            confirmDelete(vm, "A")
        )

        assertNull(repo.activeId)
        assertEquals(listOf(b), repo.conversations)
        assertEquals("Saved", summaries(vm).single().lastActivity)
    }

    @Test
    fun invalidConversationIds_areRejectedWithoutThrowing() = runTest {
        val vm = HistoryViewModel(FakeConversationRepository())

        assertNull(
            vm.onAction(ChatHistoryAction.OpenConversation(" "))
        )

        assertEquals(
            "Unable to open conversation.",
            vm.uiState.value.operationError
        )

        assertNull(confirmDelete(vm, " "))

        assertEquals(
            "Unable to delete conversation.",
            vm.uiState.value.operationError
        )
    }

    @Test
    fun deleteMissing_doesNotCallRepositoryDelete() = runTest {
        val repo = FakeConversationRepository()
        val vm = HistoryViewModel(repo)

        assertNull(confirmDelete(vm, "absent"))
        assertTrue(repo.deletedIds.isEmpty())
    }

    @Test
    fun navigationActions_areMappedToRouterWithoutSideEffects() = runTest {
        val repo = FakeConversationRepository()
        val vm = HistoryViewModel(repo)

        assertEquals(
            HistoryEffect.Navigate(NavigationAction.NewChat),
            vm.onAction(ChatHistoryAction.NewConversation)
        )

        assertEquals(
            HistoryEffect.Navigate(NavigationAction.OpenSettings),
            vm.onAction(ChatHistoryAction.OpenSettings)
        )

        assertEquals(
            HistoryEffect.Navigate(NavigationAction.OpenAbout),
            vm.onAction(ChatHistoryAction.OpenAbout)
        )

        assertEquals(
            HistoryEffect.Navigate(NavigationAction.OpenTitle),
            vm.onAction(ChatHistoryAction.OpenTitle)
        )

        assertTrue(repo.conversations.isEmpty())
    }

    @Test
    fun refreshTracksExternalActivation() = runTest {
        val a = ConversationFixtures.conversation("A")
        val b = ConversationFixtures.conversation("B")

        val repo = FakeConversationRepository(listOf(a, b), a.id)
        val vm = HistoryViewModel(repo)

        assertTrue(repo.activate(b.id))

        vm.refresh()

        assertEquals(
            listOf("Saved", "Active"),
            summaries(vm).map { it.lastActivity }
        )
    }

    @Test
    fun repositoryReadFailure_setsExplicitErrorState() = runTest {
        val failed = object :
            ConversationRepository by FakeConversationRepository() {

            override val conversations: List<Conversation>
                get() = error("Storage unavailable")
        }

        val vm = HistoryViewModel(failed)

        assertEquals(
            "Unable to load conversations.",
            vm.uiState.value.errorMessage
        )

        assertTrue(vm.uiState.value.groups.isEmpty())
    }

    @Test
    fun deleteFailure_keepsConversationAndReportsError() = runTest {
        val a = ConversationFixtures.conversation("A")
        val repository = FakeConversationRepository(listOf(a), a.id)

        val failed = object : ConversationRepository by repository {
            override suspend fun delete(id: ConversationId) {
                error("Delete failed")
            }
        }

        val vm = HistoryViewModel(failed)

        assertNull(confirmDelete(vm, "A"))

        assertEquals(
            "Unable to delete conversation.",
            vm.uiState.value.operationError
        )

        assertEquals(listOf(a), repository.conversations)
    }

    @Test
    fun truncatesLongTitlesToFortyCharacters() = runTest {
        val a = ConversationFixtures.conversation("A", "x".repeat(50))
        val vm = HistoryViewModel(FakeConversationRepository(listOf(a)))

        assertEquals(
            "x".repeat(40),
            summaries(vm).single().title
        )
    }

    @Test
    fun requestDelete_doesNotDeleteUntilConfirmed() = runTest {
        val a = ConversationFixtures.conversation(
            "A",
            "Important conversation"
        )

        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        assertNull(
            vm.onAction(ChatHistoryAction.ConfirmDeleteConversation)
        )

        assertNull(
            vm.onAction(ChatHistoryAction.RequestDeleteConversation("A"))
        )

        assertEquals("A", vm.uiState.value.pendingDeletion?.id)

        assertEquals(
            "Important conversation",
            vm.uiState.value.pendingDeletion?.title
        )

        assertEquals(listOf(a), repo.conversations)
        assertTrue(repo.deletedIds.isEmpty())

        assertEquals(
            HistoryEffect.ConversationDeleted(a.id),
            vm.onAction(ChatHistoryAction.ConfirmDeleteConversation)
        )

        assertNull(vm.uiState.value.pendingDeletion)

        assertNull(
            vm.onAction(ChatHistoryAction.ConfirmDeleteConversation)
        )

        assertEquals(listOf(a.id), repo.deletedIds)
    }

    @Test
    fun cancelDelete_preservesConversationAndClearsPrompt() = runTest {
        val a = ConversationFixtures.conversation("A")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.RequestDeleteConversation("A"))
        vm.onAction(ChatHistoryAction.CancelDeleteConversation)

        assertNull(vm.uiState.value.pendingDeletion)

        assertNull(
            vm.onAction(ChatHistoryAction.ConfirmDeleteConversation)
        )

        assertTrue(repo.deletedIds.isEmpty())
    }

    @Test
    fun refresh_keepsValidPromptButDropsExternallyDeletedConversation() = runTest {
        val a = ConversationFixtures.conversation("A")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.RequestDeleteConversation("A"))
        vm.refresh()

        assertEquals("A", vm.uiState.value.pendingDeletion?.id)

        repo.delete(a.id)
        vm.refresh()

        assertNull(vm.uiState.value.pendingDeletion)

        assertNull(
            vm.onAction(ChatHistoryAction.ConfirmDeleteConversation)
        )
    }

    @Test
    fun requestOfUnknownChatNeverDeletesExistingChat() = runTest {
        val a = ConversationFixtures.conversation("A")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        assertNull(
            vm.onAction(
                ChatHistoryAction.RequestDeleteConversation("missing")
            )
        )

        assertNull(vm.uiState.value.pendingDeletion)

        assertNull(
            vm.onAction(ChatHistoryAction.ConfirmDeleteConversation)
        )

        assertEquals(listOf(a), repo.conversations)
    }

    // Search tests

    @Test
    fun searchMatchesTitleOrMessageContent() = runTest {
        val a = ConversationFixtures.conversation(
            "A",
            "Room database"
        )

        val b = ConversationFixtures.conversation(
            "B",
            "Android development",
            "Using Room for persistence"
        )

        val c = ConversationFixtures.conversation(
            "C",
            "Gemini streaming"
        )

        val repo = FakeConversationRepository(listOf(a, b, c))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.SearchQueryChanged("room"))

        assertTrue(vm.uiState.value.isSearching)

        assertEquals(
            "Search results",
            vm.uiState.value.groups.single().title
        )

        assertEquals(
            listOf("A", "B"),
            summaries(vm).map { it.id }
        )
    }

    @Test
    fun searchWithNoMatches_setsNoResultsState() = runTest {
        val a = ConversationFixtures.conversation("A", "Room database")
        val vm = HistoryViewModel(FakeConversationRepository(listOf(a)))

        vm.onAction(ChatHistoryAction.SearchQueryChanged("Python"))

        assertTrue(vm.uiState.value.isSearching)
        assertTrue(vm.uiState.value.hasNoSearchResults)
        assertTrue(summaries(vm).isEmpty())
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun clearSearch_restoresAllConversations() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val vm = HistoryViewModel(
            FakeConversationRepository(listOf(a, b))
        )

        vm.onAction(ChatHistoryAction.SearchQueryChanged("Room"))

        assertEquals(listOf("A"), summaries(vm).map { it.id })

        vm.onAction(ChatHistoryAction.ClearSearch)

        assertEquals("", vm.uiState.value.searchQuery)
        assertFalse(vm.uiState.value.isSearching)
        assertFalse(vm.uiState.value.hasNoSearchResults)

        assertEquals(
            listOf("A", "B"),
            summaries(vm).map { it.id }
        )
    }

    @Test
    fun whitespaceSearch_isTreatedAsEmptyQuery() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val vm = HistoryViewModel(
            FakeConversationRepository(listOf(a, b))
        )

        vm.onAction(ChatHistoryAction.SearchQueryChanged("   "))

        assertFalse(vm.uiState.value.isSearching)
        assertFalse(vm.uiState.value.hasNoSearchResults)
        assertEquals(2, summaries(vm).size)
    }

    @Test
    fun refresh_preservesSearchQuery() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.SearchQueryChanged("Room"))

        val newConversation = repo.create()

        repo.save(
            ConversationFixtures.conversation(
                newConversation.id.value,
                "Gemini"
            )
        )

        vm.refresh()

        assertEquals("Room", vm.uiState.value.searchQuery)
        assertEquals(listOf("A"), summaries(vm).map { it.id })
    }

    @Test
    fun openingSearchResult_returnsNavigationEffect() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val repo = FakeConversationRepository(listOf(a, b), b.id)
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.SearchQueryChanged("Room"))

        val effect = vm.onAction(
            ChatHistoryAction.OpenConversation("A")
        )

        assertEquals(
            HistoryEffect.Navigate(
                NavigationAction.OpenConversation(a.id)
            ),
            effect
        )

        assertEquals(b.id, repo.activeId)
    }

    // Rename tests

    @Test
    fun requestRename_initializesDialogWithCurrentTitle() = runTest {
        val a = ConversationFixtures.conversation("A", "Room database")
        val vm = HistoryViewModel(FakeConversationRepository(listOf(a)))

        vm.onAction(ChatHistoryAction.RequestRenameConversation("A"))

        assertEquals(
            ConversationRenameState(
                conversationId = "A",
                title = "Room database"
            ),
            vm.uiState.value.pendingRename
        )
    }

    @Test
    fun confirmRename_updatesTitleWithoutChangingConversation() = runTest {
        val a = ConversationFixtures.conversation("A", "Room database")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        val originalTimestamp =
            repo.findMetadata(a.id)!!.lastActivityAt

        vm.onAction(ChatHistoryAction.RequestRenameConversation("A"))

        vm.onAction(
            ChatHistoryAction.RenameTitleChanged("Android persistence")
        )

        vm.onAction(ChatHistoryAction.ConfirmRename)

        assertEquals(
            "Android persistence",
            repo.findMetadata(a.id)?.customTitle
        )

        assertEquals(
            "Android persistence",
            summaries(vm).single().title
        )

        assertEquals(a, repo.find(a.id))

        assertEquals(
            originalTimestamp,
            repo.findMetadata(a.id)?.lastActivityAt
        )

        assertNull(vm.uiState.value.pendingRename)
    }

    @Test
    fun cancelRename_preservesOriginalTitle() = runTest {
        val a = ConversationFixtures.conversation("A", "Original title")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.RequestRenameConversation("A"))

        vm.onAction(
            ChatHistoryAction.RenameTitleChanged("New title")
        )

        vm.onAction(ChatHistoryAction.CancelRename)

        assertNull(vm.uiState.value.pendingRename)
        assertNull(repo.findMetadata(a.id)?.customTitle)
        assertEquals("Original title", summaries(vm).single().title)
    }

    @Test
    fun blankRename_isNotPersisted() = runTest {
        val a = ConversationFixtures.conversation("A", "Original title")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.RequestRenameConversation("A"))
        vm.onAction(ChatHistoryAction.RenameTitleChanged("   "))

        assertFalse(vm.uiState.value.pendingRename!!.canConfirm)

        vm.onAction(ChatHistoryAction.ConfirmRename)

        assertNull(repo.findMetadata(a.id)?.customTitle)
        assertEquals("Original title", summaries(vm).single().title)
    }

    @Test
    fun renamedConversation_canBeFoundByCustomTitle() = runTest {
        val a = ConversationFixtures.conversation("A", "Room database")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        repo.rename(a.id, "University project")
        vm.refresh()

        vm.onAction(
            ChatHistoryAction.SearchQueryChanged("University")
        )

        assertEquals(listOf("A"), summaries(vm).map { it.id })

        assertEquals(
            "University project",
            summaries(vm).single().title
        )
    }

    @Test
    fun refresh_preservesUnconfirmedRenameTitle() = runTest {
        val a = ConversationFixtures.conversation("A", "Original title")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.RequestRenameConversation("A"))

        vm.onAction(
            ChatHistoryAction.RenameTitleChanged("Unconfirmed title")
        )

        repo.save(
            ConversationFixtures.conversation(
                "A",
                "Original title",
                "New message"
            )
        )

        vm.refresh()

        assertEquals(
            "Unconfirmed title",
            vm.uiState.value.pendingRename?.title
        )

        assertNull(repo.findMetadata(a.id)?.customTitle)
    }

    @Test
    fun refresh_removesRenamePromptForDeletedConversation() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        vm.onAction(ChatHistoryAction.RequestRenameConversation("A"))

        repo.delete(a.id)
        vm.refresh()

        assertNull(vm.uiState.value.pendingRename)
    }

    @Test
    fun renameFailure_reportsErrorWithoutChangingTitle() = runTest {
        val a = ConversationFixtures.conversation("A", "Original title")
        val repo = FakeConversationRepository(listOf(a))

        val failed = object : ConversationRepository by repo {
            private var renameAttempts = 0
            override suspend fun rename(
                id: ConversationId,
                title: String
            ) {
                if (renameAttempts++ == 0) error("Rename failed")
                repo.rename(id, title)
            }
        }

        val vm = HistoryViewModel(failed)

        vm.onAction(ChatHistoryAction.RequestRenameConversation("A"))
        vm.onAction(ChatHistoryAction.RenameTitleChanged("New title"))
        vm.onAction(ChatHistoryAction.ConfirmRename)

        assertEquals(
            "Unable to rename conversation.",
            vm.uiState.value.operationError
        )

        assertNull(repo.findMetadata(a.id)?.customTitle)
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(listOf("A"), summaries(vm).map { it.id })
        assertEquals("New title", vm.uiState.value.pendingRename?.title)
        vm.onAction(ChatHistoryAction.ConfirmRename)
        assertEquals("New title", repo.findMetadata(a.id)?.customTitle)
        assertNull(vm.uiState.value.pendingRename)
        assertNull(vm.uiState.value.operationError)
    }

    // Pin tests

    @Test
    fun pinConversation_movesItToPinnedGroup() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val repo = FakeConversationRepository(listOf(b, a))
        val vm = HistoryViewModel(repo)

        vm.onAction(
            ChatHistoryAction.SetConversationPinned("A", true)
        )

        assertTrue(repo.findMetadata(a.id)!!.isPinned)

        val pinnedGroup = vm.uiState.value.groups.first()

        assertEquals("Pinned", pinnedGroup.title)
        assertEquals("A", pinnedGroup.conversations.single().id)
        assertTrue(pinnedGroup.conversations.single().isPinned)

        assertEquals(
            listOf("A", "B"),
            summaries(vm).map { it.id }
        )
    }

    @Test
    fun unpinConversation_restoresNormalOrdering() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val repo = FakeConversationRepository(listOf(b, a))
        val vm = HistoryViewModel(repo)

        vm.onAction(
            ChatHistoryAction.SetConversationPinned("A", true)
        )

        vm.onAction(
            ChatHistoryAction.SetConversationPinned("A", false)
        )

        assertFalse(repo.findMetadata(a.id)!!.isPinned)

        assertTrue(
            vm.uiState.value.groups.none { it.title == "Pinned" }
        )

        assertEquals(
            listOf("B", "A"),
            summaries(vm).map { it.id }
        )
    }

    @Test
    fun pinnedSearchResults_appearBeforeUnpinnedResults() = runTest {
        val a = ConversationFixtures.conversation("A", "Room DAO")
        val b = ConversationFixtures.conversation("B", "Room database")

        val repo = FakeConversationRepository(listOf(b, a))
        val vm = HistoryViewModel(repo)

        repo.setPinned(a.id, true)

        vm.onAction(
            ChatHistoryAction.SearchQueryChanged("Room")
        )

        assertEquals(
            "Search results",
            vm.uiState.value.groups.single().title
        )

        assertEquals(
            listOf("A", "B"),
            summaries(vm).map { it.id }
        )
    }

    @Test
    fun pinningDoesNotChangeLastActivityOrMessages() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val repo = FakeConversationRepository(listOf(a))
        val vm = HistoryViewModel(repo)

        val originalMetadata = repo.findMetadata(a.id)!!

        vm.onAction(
            ChatHistoryAction.SetConversationPinned("A", true)
        )

        assertEquals(a, repo.find(a.id))

        assertEquals(
            originalMetadata.lastActivityAt,
            repo.findMetadata(a.id)?.lastActivityAt
        )
    }

    @Test
    fun pinFailure_reportsError() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val repo = FakeConversationRepository(listOf(a))

        val failed = object : ConversationRepository by repo {
            private var pinAttempts = 0
            override suspend fun setPinned(
                id: ConversationId,
                isPinned: Boolean
            ) {
                if (pinAttempts++ == 0) error("Pin failed")
                repo.setPinned(id, isPinned)
            }
        }

        val vm = HistoryViewModel(failed)

        vm.onAction(
            ChatHistoryAction.SetConversationPinned("A", true)
        )

        assertEquals(
            "Unable to update pin status.",
            vm.uiState.value.operationError
        )

        assertFalse(repo.findMetadata(a.id)!!.isPinned)
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(listOf("A"), summaries(vm).map { it.id })
        vm.onAction(ChatHistoryAction.DismissOperationError)
        assertNull(vm.uiState.value.operationError)
        vm.onAction(ChatHistoryAction.SetConversationPinned("A", true))
        assertTrue(repo.findMetadata(a.id)!!.isPinned)
        assertNull(vm.uiState.value.operationError)
    }

    // Date grouping tests

    @Test
    fun conversationsAreGroupedByPinStatusAndActivityDate() = runTest {
        val conversations = listOf(
            ConversationFixtures.conversation("A", "Today"),
            ConversationFixtures.conversation("B", "Yesterday"),
            ConversationFixtures.conversation("C", "Recent"),
            ConversationFixtures.conversation("D", "Last month"),
            ConversationFixtures.conversation("E", "Old"),
            ConversationFixtures.conversation("F", "Pinned old chat")
        )

        val repo = FakeConversationRepository(conversations)

        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val daysAgo = listOf(0, 1, 4, 15, 60, 90)

        val controlledMetadata = conversations
            .mapIndexed { index, conversation ->

                val timestamp = (today.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, -daysAgo[index])
                }.timeInMillis

                conversation.id to ConversationMetadata(
                    conversationId = conversation.id,
                    lastActivityAt = timestamp,
                    isPinned = conversation.id.value == "F"
                )
            }.toMap()

        val controlledRepository =
            object : ConversationRepository by repo {

                override val conversationMetadata:
                        Map<ConversationId, ConversationMetadata>
                    get() = controlledMetadata

                override fun findMetadata(
                    id: ConversationId
                ): ConversationMetadata? =
                    controlledMetadata[id]
            }

        val vm = HistoryViewModel(controlledRepository)

        assertEquals(
            listOf(
                "Pinned",
                "Today",
                "Yesterday",
                "Previous 7 days",
                "Previous 30 days",
                "Older"
            ),
            vm.uiState.value.groups.map { it.title }
        )

        assertEquals(
            listOf("F", "A", "B", "C", "D", "E"),
            summaries(vm).map { it.id }
        )

        assertEquals(6, summaries(vm).size)
    }

    // Helpers

    private fun summaries(
        vm: HistoryViewModel
    ): List<ConversationSummary> =
        vm.uiState.value.groups.flatMap { it.conversations }

    private suspend fun confirmDelete(
        vm: HistoryViewModel,
        conversationId: String
    ): HistoryEffect? {

        assertNull(
            vm.onAction(
                ChatHistoryAction.RequestDeleteConversation(
                    conversationId
                )
            )
        )

        return vm.onAction(
            ChatHistoryAction.ConfirmDeleteConversation
        )
    }
}
