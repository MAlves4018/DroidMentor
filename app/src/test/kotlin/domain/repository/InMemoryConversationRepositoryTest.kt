package domain.repository

import domain.model.Conversation
import domain.model.Message
import domain.model.Role
import domain.model.Project
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.model.identity.ProjectId
import domain.usecase.SearchConversationsUseCase
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest

class InMemoryConversationRepositoryTest {

    private fun message(text: String, sequence: Long = 0) = Message(
        MessageId("message-$sequence"),
        Role.USER,
        text,
        sequence
    )

    // Existing repository tests

    @Test
    fun emptyRepositoryHasNoActiveOrResumableConversation() {
        val repo = InMemoryConversationRepository()

        assertTrue(repo.conversations.isEmpty())
        assertTrue(repo.conversationMetadata.isEmpty())
        assertTrue(repo.projects.isEmpty())
        assertNull(repo.activeId)
        assertNull(repo.resumableId())
    }

    @Test
    fun createAddsUniqueConversationsNewestFirstAndActivatesNewest() =
        runTest {
            val repo = InMemoryConversationRepository()
            val first = repo.create()
            val second = repo.create()

            assertNotEquals(first.id, second.id)
            assertEquals(listOf(second, first), repo.conversations)
            assertEquals(second.id, repo.activeId)
            assertEquals(second.id, repo.resumableId())
        }

    @Test
    fun selectingHistoryConversationMakesItActiveWithoutDuplicatingIt() =
        runTest {
            val repo = InMemoryConversationRepository()
            val first = repo.create()
            repo.create()

            assertTrue(repo.activate(first.id))
            assertEquals(first.id, repo.activeId)
            assertEquals(2, repo.conversations.size)
            assertEquals(first, repo.find(first.id))
        }

    @Test
    fun unknownConversationCannotBeActivated() = runTest {
        val repo = InMemoryConversationRepository()
        val existing = repo.create()

        assertFalse(repo.activate(ConversationId("missing")))
        assertEquals(existing.id, repo.activeId)
        assertNull(repo.find(ConversationId("missing")))
    }

    @Test
    fun saveUpdatesConversationWithoutChangingItsIdentity() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()
        val second = repo.create()

        val updated = first.append(message("Hello"))

        repo.save(updated)

        assertEquals(updated, repo.find(first.id))
        assertEquals(listOf(updated, second), repo.conversations)
        assertEquals(second.id, repo.activeId)
    }

    @Test
    fun savingUnknownConversationFailsWithoutCreatingIt() = runTest {
        val repo = InMemoryConversationRepository()

        try {
            repo.save(Conversation(ConversationId("unknown")))
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }

        assertTrue(repo.conversations.isEmpty())
        assertTrue(repo.conversationMetadata.isEmpty())
    }

    @Test
    fun deleteInactivePreservesActiveAndOtherConversations() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()
        val second = repo.create()

        repo.delete(first.id)

        assertEquals(listOf(second), repo.conversations)
        assertEquals(second.id, repo.resumableId())
    }

    @Test
    fun deleteActiveClearsSelectionWithoutSelectingAnother() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()
        val second = repo.create()

        repo.delete(second.id)

        assertEquals(listOf(first), repo.conversations)
        assertNull(repo.activeId)
        assertNull(repo.resumableId())
        assertFalse(repo.activate(second.id))
    }

    @Test
    fun deletingUnknownConversationIsNoOp() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()

        repo.delete(ConversationId("missing"))

        assertEquals(listOf(first), repo.conversations)
        assertEquals(first.id, repo.activeId)
    }

    @Test
    fun leaveActiveKeepsHistoryButDisablesResume() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()

        repo.leaveActive()

        assertNull(repo.activeId)
        assertNull(repo.resumableId())
        assertEquals(first, repo.find(first.id))

        assertTrue(repo.activate(first.id))
        assertEquals(first.id, repo.resumableId())
    }

    @Test
    fun newRepositoryInstanceDoesNotPersistData() = runTest {
        val original = InMemoryConversationRepository()
        val conversation = original.create()

        original.rename(conversation.id, "Custom title")
        original.setPinned(conversation.id, true)

        val restarted = InMemoryConversationRepository()

        assertTrue(restarted.conversations.isEmpty())
        assertTrue(restarted.conversationMetadata.isEmpty())
        assertTrue(restarted.projects.isEmpty())
        assertNull(restarted.resumableId())
    }

    // History organization tests

    @Test
    fun createInitializesDefaultMetadata() = runTest {
        val repo = InMemoryConversationRepository()
        val conversation = repo.create()

        val metadata = repo.findMetadata(conversation.id)!!

        assertEquals(conversation.id, metadata.conversationId)
        assertNull(metadata.customTitle)
        assertFalse(metadata.isPinned)
        assertNull(metadata.projectId)
        assertTrue(metadata.lastActivityAt > 0L)

        assertEquals(
            conversation.title,
            metadata.displayTitle(conversation)
        )
    }

    @Test
    fun eachConversationHasItsOwnMetadata() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()
        val second = repo.create()

        assertEquals(2, repo.conversationMetadata.size)

        assertEquals(
            setOf(first.id, second.id),
            repo.conversationMetadata.keys
        )
    }

    @Test
    fun renameUpdatesCustomTitleWithoutChangingConversation() =
        runTest {
            val repo = InMemoryConversationRepository()

            val conversation = repo.create()
                .append(message("Original title"))

            repo.save(conversation)

            val before = repo.findMetadata(conversation.id)!!

            repo.rename(
                conversation.id,
                "  Custom title  "
            )

            val after = repo.findMetadata(conversation.id)!!

            assertEquals("Custom title", after.customTitle)

            assertEquals(
                "Custom title",
                after.displayTitle(conversation)
            )

            assertEquals(
                before.lastActivityAt,
                after.lastActivityAt
            )

            assertEquals(before.isPinned, after.isPinned)

            assertEquals(
                conversation,
                repo.find(conversation.id)
            )

            assertEquals(conversation.id, repo.activeId)
        }

    @Test
    fun pinAndUnpinPreserveOtherMetadata() = runTest {
        val repo = InMemoryConversationRepository()
        val conversation = repo.create()

        repo.rename(conversation.id, "Custom title")

        val before = repo.findMetadata(conversation.id)!!

        repo.setPinned(conversation.id, true)

        val pinned = repo.findMetadata(conversation.id)!!

        assertTrue(pinned.isPinned)
        assertEquals(before.customTitle, pinned.customTitle)
        assertEquals(before.lastActivityAt, pinned.lastActivityAt)

        repo.setPinned(conversation.id, false)

        assertEquals(
            before,
            repo.findMetadata(conversation.id)
        )

        assertEquals(conversation, repo.find(conversation.id))
    }

    @Test
    fun savingConversationPreservesCustomTitleAndPin() = runTest {
        val repo = InMemoryConversationRepository()
        val conversation = repo.create()

        repo.rename(conversation.id, "Custom title")
        repo.setPinned(conversation.id, true)

        val before = repo.findMetadata(conversation.id)!!

        val updated = conversation.append(
            message("New message")
        )

        repo.save(updated)

        val after = repo.findMetadata(conversation.id)!!

        assertEquals("Custom title", after.customTitle)
        assertTrue(after.isPinned)

        assertTrue(
            after.lastActivityAt >= before.lastActivityAt
        )

        assertEquals(updated, repo.find(conversation.id))
    }

    @Test
    fun rewritingConversationPreservesMetadata() = runTest {
        val repo = InMemoryConversationRepository()

        val conversation = repo.create()
            .append(message("Original question", 0))
            .append(message("Follow-up question", 1))

        repo.save(conversation)

        repo.rename(conversation.id, "Custom title")
        repo.setPinned(conversation.id, true)

        val rewritten = repo.rewriteUserMessage(
            conversationId = conversation.id,
            messageId = MessageId("message-0"),
            replacementText = "Updated question"
        )

        val metadata = repo.findMetadata(conversation.id)!!

        assertEquals("Custom title", metadata.customTitle)
        assertTrue(metadata.isPinned)

        assertEquals(1, rewritten.messages.size)

        assertEquals(
            "Updated question",
            rewritten.messages.single().content
        )

        assertEquals(rewritten, repo.find(conversation.id))
    }

    @Test
    fun metadataChangesOnlyAffectTargetConversation() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()
        val second = repo.create()

        val secondBefore = repo.findMetadata(second.id)!!

        repo.rename(first.id, "First custom title")
        repo.setPinned(first.id, true)

        assertEquals(
            secondBefore,
            repo.findMetadata(second.id)
        )

        assertEquals(
            "First custom title",
            repo.findMetadata(first.id)?.customTitle
        )

        assertTrue(repo.findMetadata(first.id)!!.isPinned)

        assertEquals(second.id, repo.activeId)
        assertEquals(listOf(second, first), repo.conversations)
    }

    @Test
    fun deletingConversationRemovesItsMetadata() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()
        val second = repo.create()

        repo.rename(first.id, "To delete")
        repo.setPinned(first.id, true)

        repo.delete(first.id)

        assertNull(repo.find(first.id))
        assertNull(repo.findMetadata(first.id))

        assertEquals(
            setOf(second.id),
            repo.conversationMetadata.keys
        )
    }

    @Test
    fun blankTitleIsRejectedWithoutChangingMetadata() = runTest {
        val repo = InMemoryConversationRepository()
        val conversation = repo.create()

        val before = repo.findMetadata(conversation.id)!!

        val result = runCatching {
            repo.rename(conversation.id, "   ")
        }

        assertTrue(
            result.exceptionOrNull() is IllegalArgumentException
        )

        assertEquals(
            before,
            repo.findMetadata(conversation.id)
        )
    }

    @Test
    fun unknownConversationRejectsMetadataChanges() = runTest {
        val repo = InMemoryConversationRepository()
        val existing = repo.create()

        val before = repo.conversationMetadata.toMap()

        val missing = ConversationId("missing")

        val renameResult = runCatching {
            repo.rename(missing, "Invalid title")
        }

        val pinResult = runCatching {
            repo.setPinned(missing, true)
        }

        assertTrue(renameResult.isFailure)
        assertTrue(pinResult.isFailure)

        assertEquals(before, repo.conversationMetadata)
        assertNull(repo.findMetadata(missing))
        assertEquals(existing.id, repo.activeId)
    }

    @Test
    fun activationAndLeavingDoNotChangeMetadata() = runTest {
        val repo = InMemoryConversationRepository()
        val first = repo.create()
        repo.create()

        val before = repo.conversationMetadata.toMap()

        repo.activate(first.id)

        assertEquals(before, repo.conversationMetadata)

        repo.leaveActive()

        assertEquals(before, repo.conversationMetadata)
        assertNull(repo.activeId)
    }

    // Project creation

    @Test
    fun creatingProjectsAssignsUniqueIdentifiers() = runTest {
        val repo = InMemoryConversationRepository()

        val first = repo.createProject(
            "  PDM Assignment  "
        )

        val second = repo.createProject(
            "Android Development"
        )

        assertNotEquals(first.id, second.id)

        assertEquals("PDM Assignment", first.name)
        assertEquals("Android Development", second.name)

        assertTrue(first.createdAtMillis > 0L)

        assertEquals(
            first.createdAtMillis,
            first.updatedAtMillis
        )

        assertEquals(
            setOf(first, second),
            repo.projects.toSet()
        )

        assertEquals(first, repo.findProject(first.id))
        assertEquals(second, repo.findProject(second.id))

        assertTrue(repo.conversations.isEmpty())
        assertNull(repo.activeId)
    }

    @Test
    fun creatingProjectDoesNotChangeActiveConversation() =
        runTest {
            val repo = InMemoryConversationRepository()

            val conversation = repo.create()

            val before = repo.findMetadata(conversation.id)

            repo.createProject("PDM Assignment")

            assertEquals(conversation.id, repo.activeId)
            assertEquals(conversation.id, repo.resumableId())

            assertEquals(
                before,
                repo.findMetadata(conversation.id)
            )

            assertEquals(
                listOf(conversation),
                repo.conversations
            )
        }

    @Test
    fun duplicateProjectNamesHaveIndependentIdentities() =
        runTest {
            val repo = InMemoryConversationRepository()

            val first = repo.createProject("University")
            val second = repo.createProject("University")

            assertNotEquals(first.id, second.id)
            assertEquals(2, repo.projects.size)

            repo.deleteProject(first.id)

            assertNull(repo.findProject(first.id))

            assertEquals(
                second,
                repo.findProject(second.id)
            )
        }

    @Test
    fun projectsUseDeterministicOrdering() = runTest {
        val repo = InMemoryConversationRepository()

        repo.createProject("Project A")
        repo.createProject("Project B")
        repo.createProject("Project C")

        val expected = repo.projects.sortedWith(
            compareByDescending<Project> {
                it.updatedAtMillis
            }.thenBy {
                it.id.value
            }
        )

        assertEquals(expected, repo.projects)
    }

    // Project rename

    @Test
    fun renamingProjectPreservesIdentityAndCreationTimestamp() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Old name")

            repo.renameProject(
                project.id,
                "  New name  "
            )

            val renamed = requireNotNull(
                repo.findProject(project.id)
            )

            assertEquals(project.id, renamed.id)
            assertEquals("New name", renamed.name)

            assertEquals(
                project.createdAtMillis,
                renamed.createdAtMillis
            )

            assertTrue(
                renamed.updatedAtMillis >= project.updatedAtMillis
            )

            assertEquals(1, repo.projects.size)
        }

    @Test
    fun renamingProjectPreservesAssociatedConversations() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Old name")

            val conversation = repo.createInProject(project.id)
                .append(message("Explain Room"))

            repo.save(conversation)

            val before = repo.findMetadata(conversation.id)

            repo.renameProject(project.id, "New name")

            assertEquals(
                conversation,
                repo.find(conversation.id)
            )

            assertEquals(
                before,
                repo.findMetadata(conversation.id)
            )

            assertEquals(
                project.id,
                repo.findMetadata(conversation.id)?.projectId
            )

            assertEquals(conversation.id, repo.activeId)
        }

    // Conversation creation inside projects

    @Test
    fun creatingConversationInsideProjectAssociatesAndActivatesIt() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("PDM Assignment")

            val independent = repo.create()

            val conversation = repo.createInProject(
                project.id
            )

            val metadata = requireNotNull(
                repo.findMetadata(conversation.id)
            )

            assertEquals(project.id, metadata.projectId)

            assertNull(metadata.customTitle)
            assertFalse(metadata.isPinned)

            assertNull(
                repo.findMetadata(independent.id)?.projectId
            )

            assertEquals(
                conversation.id,
                repo.activeId
            )

            assertEquals(
                conversation.id,
                repo.resumableId()
            )

            assertEquals(
                listOf(conversation, independent),
                repo.conversations
            )
        }

    @Test
    fun normalConversationCreationDoesNotInheritActiveProject() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val projectConversation =
                repo.createInProject(project.id)

            val independent = repo.create()

            assertEquals(
                project.id,
                repo.findMetadata(projectConversation.id)?.projectId
            )

            assertNull(
                repo.findMetadata(independent.id)?.projectId
            )

            assertEquals(independent.id, repo.activeId)
        }

    // Conversation movement

    @Test
    fun movingConversationIntoProjectPreservesMetadataAndMessages() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.create()
                .append(message("Explain databases", 0))
                .append(message("Explain Room", 1))

            repo.save(conversation)

            repo.rename(conversation.id, "Database discussion")
            repo.setPinned(conversation.id, true)

            val before = requireNotNull(
                repo.findMetadata(conversation.id)
            )

            repo.moveToProject(
                conversation.id,
                project.id
            )

            assertEquals(
                before.copy(projectId = project.id),
                repo.findMetadata(conversation.id)
            )

            assertEquals(
                conversation,
                repo.find(conversation.id)
            )

            assertEquals(conversation.id, repo.activeId)
        }

    @Test
    fun conversationCanMoveBetweenProjects() = runTest {
        val repo = InMemoryConversationRepository()

        val first = repo.createProject("Project A")
        val second = repo.createProject("Project B")

        val conversation = repo.createInProject(first.id)

        val before = requireNotNull(
            repo.findMetadata(conversation.id)
        )

        repo.moveToProject(
            conversation.id,
            second.id
        )

        assertEquals(
            before.copy(projectId = second.id),
            repo.findMetadata(conversation.id)
        )

        assertEquals(
            conversation,
            repo.find(conversation.id)
        )

        assertEquals(2, repo.projects.size)
        assertEquals(conversation.id, repo.activeId)
    }

    @Test
    fun movingConversationToNullRemovesProjectMembership() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(project.id)

            repo.rename(conversation.id, "Custom title")
            repo.setPinned(conversation.id, true)

            val before = requireNotNull(
                repo.findMetadata(conversation.id)
            )

            repo.moveToProject(
                conversation.id,
                null
            )

            assertEquals(
                before.copy(projectId = null),
                repo.findMetadata(conversation.id)
            )

            assertNotNull(repo.findProject(project.id))

            assertEquals(
                conversation,
                repo.find(conversation.id)
            )

            assertEquals(conversation.id, repo.activeId)
        }

    @Test
    fun movingConversationToCurrentProjectIsNoOp() = runTest {
        val repo = InMemoryConversationRepository()

        val project = repo.createProject("Project A")

        val conversation = repo.createInProject(project.id)

        val before = repo.findMetadata(conversation.id)

        val originalProject = repo.findProject(project.id)

        repo.moveToProject(
            conversation.id,
            project.id
        )

        assertEquals(
            before,
            repo.findMetadata(conversation.id)
        )

        assertEquals(
            originalProject,
            repo.findProject(project.id)
        )
    }

    @Test
    fun movingConversationDoesNotAffectOtherConversations() =
        runTest {
            val repo = InMemoryConversationRepository()

            val firstProject = repo.createProject("Project A")
            val secondProject = repo.createProject("Project B")

            val first = repo.createInProject(firstProject.id)
            val second = repo.createInProject(firstProject.id)

            val secondBefore = repo.findMetadata(second.id)

            repo.moveToProject(
                first.id,
                secondProject.id
            )

            assertEquals(
                secondProject.id,
                repo.findMetadata(first.id)?.projectId
            )

            assertEquals(
                secondBefore,
                repo.findMetadata(second.id)
            )

            assertEquals(second.id, repo.activeId)
        }

    // Project deletion

    @Test
    fun deletingProjectPreservesItsConversationsAndMetadata() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val first = repo.createInProject(project.id)
                .append(message("First conversation"))

            repo.save(first)

            val second = repo.createInProject(project.id)
                .append(message("Second conversation"))

            repo.save(second)

            repo.rename(first.id, "Renamed conversation")
            repo.setPinned(first.id, true)

            val before = repo.conversationMetadata.toMap()

            repo.deleteProject(project.id)

            assertTrue(repo.projects.isEmpty())
            assertNull(repo.findProject(project.id))

            assertEquals(2, repo.conversations.size)

            assertEquals(first, repo.find(first.id))
            assertEquals(second, repo.find(second.id))

            assertEquals(
                before.getValue(first.id)
                    .copy(projectId = null),
                repo.findMetadata(first.id)
            )

            assertEquals(
                before.getValue(second.id)
                    .copy(projectId = null),
                repo.findMetadata(second.id)
            )

            assertEquals(second.id, repo.activeId)
            assertEquals(second.id, repo.resumableId())
        }

    @Test
    fun deletingProjectDoesNotAffectOtherProjects() = runTest {
        val repo = InMemoryConversationRepository()

        val firstProject = repo.createProject("Project A")
        val secondProject = repo.createProject("Project B")

        val first = repo.createInProject(firstProject.id)
        val second = repo.createInProject(secondProject.id)

        val independent = repo.create()

        val secondBefore = repo.findMetadata(second.id)

        val independentBefore = repo.findMetadata(
            independent.id
        )

        val secondProjectBefore = repo.findProject(
            secondProject.id
        )

        repo.deleteProject(firstProject.id)

        assertNull(repo.findProject(firstProject.id))

        assertEquals(
            secondProjectBefore,
            repo.findProject(secondProject.id)
        )

        assertNull(
            repo.findMetadata(first.id)?.projectId
        )

        assertEquals(
            secondBefore,
            repo.findMetadata(second.id)
        )

        assertEquals(
            independentBefore,
            repo.findMetadata(independent.id)
        )

        assertEquals(3, repo.conversations.size)

        assertEquals(independent.id, repo.activeId)
    }

    @Test
    fun deletingConversationDoesNotDeleteItsProject() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val first = repo.createInProject(project.id)
            val second = repo.createInProject(project.id)

            repo.delete(first.id)

            assertNull(repo.find(first.id))
            assertNull(repo.findMetadata(first.id))

            assertNotNull(repo.findProject(project.id))

            assertEquals(
                project.id,
                repo.findMetadata(second.id)?.projectId
            )

            assertEquals(second.id, repo.activeId)

            repo.delete(second.id)

            // Empty projects must remain available.
            assertNotNull(repo.findProject(project.id))
            assertTrue(repo.conversations.isEmpty())
            assertNull(repo.activeId)
        }

    // Metadata preservation

    @Test
    fun savingConversationPreservesProjectMembership() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(project.id)

            repo.rename(conversation.id, "Custom title")
            repo.setPinned(conversation.id, true)

            val updated = conversation.append(
                message("New message")
            )

            repo.save(updated)

            val metadata = requireNotNull(
                repo.findMetadata(conversation.id)
            )

            assertEquals(project.id, metadata.projectId)
            assertEquals("Custom title", metadata.customTitle)
            assertTrue(metadata.isPinned)

            assertEquals(
                updated,
                repo.find(conversation.id)
            )
        }

    @Test
    fun rewritingConversationPreservesProjectMembership() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(project.id)
                .append(message("Original question", 0))
                .append(message("Follow-up question", 1))

            repo.save(conversation)

            repo.rename(conversation.id, "Custom title")
            repo.setPinned(conversation.id, true)

            val rewritten = repo.rewriteUserMessage(
                conversationId = conversation.id,
                messageId = MessageId("message-0"),
                replacementText = "Updated question"
            )

            val metadata = requireNotNull(
                repo.findMetadata(conversation.id)
            )

            assertEquals(project.id, metadata.projectId)
            assertEquals("Custom title", metadata.customTitle)
            assertTrue(metadata.isPinned)

            assertEquals(1, rewritten.messages.size)

            assertEquals(
                "Updated question",
                rewritten.messages.single().content
            )

            assertEquals(
                rewritten,
                repo.find(conversation.id)
            )
        }

    @Test
    fun renamingAndPinningConversationPreserveProjectMembership() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(project.id)

            repo.rename(conversation.id, "Custom title")
            repo.setPinned(conversation.id, true)

            val pinned = requireNotNull(
                repo.findMetadata(conversation.id)
            )

            assertEquals(project.id, pinned.projectId)
            assertEquals("Custom title", pinned.customTitle)
            assertTrue(pinned.isPinned)

            repo.setPinned(conversation.id, false)

            assertEquals(
                pinned.copy(isPinned = false),
                repo.findMetadata(conversation.id)
            )
        }

    // Global search

    @Test
    fun globalSearchIncludesConversationsFromDifferentProjects() =
        runTest {
            val repo = InMemoryConversationRepository()

            val firstProject = repo.createProject("Project A")
            val secondProject = repo.createProject("Project B")

            val independent = repo.create()
                .append(message("Explain Room"))

            repo.save(independent)

            val first = repo.createInProject(firstProject.id)
                .append(message("Room database"))

            repo.save(first)

            val second = repo.createInProject(secondProject.id)
                .append(message("Android development", 0))
                .append(message("Using Room persistence", 1))

            repo.save(second)

            val unrelated = repo.createInProject(firstProject.id)
                .append(message("Explain networking"))

            repo.save(unrelated)

            repo.setPinned(first.id, true)

            val search = SearchConversationsUseCase(repo)

            val results = search("room")

            assertEquals(3, results.size)

            assertEquals(
                setOf(independent.id, first.id, second.id),
                results.map { it.id }.toSet()
            )

            assertEquals(first.id, results.first().id)

            assertFalse(
                results.any { it.id == unrelated.id }
            )
        }

    // Input validation

    @Test
    fun blankProjectNameIsRejected() = runTest {
        val repo = InMemoryConversationRepository()

        val result = runCatching {
            repo.createProject("   ")
        }

        assertTrue(
            result.exceptionOrNull() is IllegalArgumentException
        )

        assertTrue(repo.projects.isEmpty())
        assertTrue(repo.conversations.isEmpty())
    }

    @Test
    fun blankProjectRenameIsRejectedWithoutChangingProject() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Valid name")

            val result = runCatching {
                repo.renameProject(project.id, "   ")
            }

            assertTrue(
                result.exceptionOrNull() is IllegalArgumentException
            )

            assertEquals(
                project,
                repo.findProject(project.id)
            )
        }

    @Test
    fun unknownProjectCannotBeRenamedOrDeleted() = runTest {
        val repo = InMemoryConversationRepository()

        val project = repo.createProject("Valid project")

        val missing = ProjectId("missing-project")

        val renameResult = runCatching {
            repo.renameProject(missing, "New name")
        }

        val deleteResult = runCatching {
            repo.deleteProject(missing)
        }

        assertTrue(renameResult.isFailure)
        assertTrue(deleteResult.isFailure)

        assertEquals(
            listOf(project),
            repo.projects
        )
    }

    @Test
    fun creatingConversationInUnknownProjectPreservesActiveState() =
        runTest {
            val repo = InMemoryConversationRepository()

            val existing = repo.create()

            val before = repo.conversationMetadata.toMap()

            val result = runCatching {
                repo.createInProject(
                    ProjectId("missing-project")
                )
            }

            assertTrue(result.isFailure)

            assertEquals(
                listOf(existing),
                repo.conversations
            )

            assertEquals(
                before,
                repo.conversationMetadata
            )

            assertEquals(existing.id, repo.activeId)
        }

    @Test
    fun movingToUnknownProjectPreservesOriginalMembership() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val conversation = repo.createInProject(project.id)

            val before = repo.findMetadata(conversation.id)

            val projectsBefore = repo.projects.toList()

            val result = runCatching {
                repo.moveToProject(
                    conversation.id,
                    ProjectId("missing-project")
                )
            }

            assertTrue(result.isFailure)

            assertEquals(
                before,
                repo.findMetadata(conversation.id)
            )

            assertEquals(
                projectsBefore,
                repo.projects
            )

            assertEquals(conversation.id, repo.activeId)
        }

    @Test
    fun movingUnknownConversationDoesNotModifyProjects() =
        runTest {
            val repo = InMemoryConversationRepository()

            val project = repo.createProject("Project A")

            val result = runCatching {
                repo.moveToProject(
                    ConversationId("missing-conversation"),
                    project.id
                )
            }

            assertTrue(result.isFailure)

            assertEquals(
                project,
                repo.findProject(project.id)
            )

            assertTrue(repo.conversations.isEmpty())
            assertTrue(repo.conversationMetadata.isEmpty())
            assertNull(repo.activeId)
        }

    // In-memory repository lifecycle

    @Test
    fun newRepositoryInstanceDoesNotPersistProjects() =
        runTest {
            val original = InMemoryConversationRepository()

            val project = original.createProject("Project A")

            original.createInProject(project.id)

            val restarted = InMemoryConversationRepository()

            assertTrue(restarted.projects.isEmpty())
            assertTrue(restarted.conversations.isEmpty())
            assertTrue(restarted.conversationMetadata.isEmpty())
            assertNull(restarted.activeId)
        }
}