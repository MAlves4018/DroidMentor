package domain.repository

import domain.model.Conversation
import domain.model.Message
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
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

        val before = repo.conversationMetadata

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

        val before = repo.conversationMetadata

        repo.activate(first.id)

        assertEquals(before, repo.conversationMetadata)

        repo.leaveActive()

        assertEquals(before, repo.conversationMetadata)
        assertNull(repo.activeId)
    }
}