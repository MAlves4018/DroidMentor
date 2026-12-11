package domain.usecase

import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.Message
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.repository.ConversationRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import test.fakes.FakeConversationRepository
import test.fixtures.ConversationFixtures

class SearchConversationsUseCaseTest {

    @Test
    fun emptyQuery_returnsAllConversations() {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val repository = FakeConversationRepository(listOf(a, b))
        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(a, b), search(""))
    }

    @Test
    fun blankQuery_returnsAllConversations() {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val repository = FakeConversationRepository(listOf(a, b))
        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(a, b), search("   "))
    }

    @Test
    fun searchMatchesAutomaticTitle() {
        val a = ConversationFixtures.conversation(
            "A", "Room database"
        )

        val b = ConversationFixtures.conversation(
            "B", "Gemini API"
        )

        val repository = FakeConversationRepository(listOf(a, b))
        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(a), search("Room"))
    }

    @Test
    fun searchMatchesCustomTitle() = runTest {
        val a = ConversationFixtures.conversation(
            "A", "Room database"
        )

        val repository = FakeConversationRepository(listOf(a))

        repository.rename(a.id, "University project")

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(a), search("University"))
    }

    @Test
    fun searchMatchesBranchTitle() {
        val branch = ConversationFixtures.conversation(
            "A", "Database question"
        ).copy(
            branchTitle = "Alternative implementation"
        )

        val repository = FakeConversationRepository(listOf(branch))
        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(branch), search("Alternative"))
    }

    @Test
    fun searchMatchesUserMessageOutsideTitle() {
        val a = ConversationFixtures.conversation(
            "A",
            "Android development",
            "Explain SQLite transactions"
        )

        val b = ConversationFixtures.conversation(
            "B",
            "Gemini streaming"
        )

        val repository = FakeConversationRepository(listOf(a, b))
        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(a), search("SQLite"))
    }

    @Test
    fun searchMatchesModelMessage() {
        val conversation = Conversation(
            id = ConversationId("A"),
            messages = listOf(
                Message(
                    id = MessageId("user-1"),
                    role = Role.USER,
                    content = "Explain persistence",
                    sequence = 0L
                ),
                Message(
                    id = MessageId("model-1"),
                    role = Role.MODEL,
                    content = "Room provides SQLite integration",
                    sequence = 1L
                )
            )
        )

        val repository =
            FakeConversationRepository(listOf(conversation))

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(conversation), search("SQLite"))
    }

    @Test
    fun searchIgnoresCaseAndSurroundingWhitespace() {
        val conversation = ConversationFixtures.conversation(
            "A", "Room database"
        )

        val repository =
            FakeConversationRepository(listOf(conversation))

        val search = SearchConversationsUseCase(repository)

        assertEquals(
            listOf(conversation),
            search("  ROOM  ")
        )
    }

    @Test
    fun searchUsesSubstringMatching() {
        val conversation = ConversationFixtures.conversation(
            "A", "Android development"
        )

        val repository =
            FakeConversationRepository(listOf(conversation))

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(conversation), search("droid"))
    }

    @Test
    fun searchWithoutMatches_returnsEmptyList() {
        val conversation = ConversationFixtures.conversation(
            "A", "Room database"
        )

        val repository =
            FakeConversationRepository(listOf(conversation))

        val search = SearchConversationsUseCase(repository)

        assertTrue(search("Python").isEmpty())
    }

    @Test
    fun multipleMatchingMessages_returnConversationOnlyOnce() {
        val conversation = ConversationFixtures.conversation(
            "A",
            "Room database",
            "Room entities",
            "Room DAOs",
            "Room migrations"
        )

        val repository =
            FakeConversationRepository(listOf(conversation))

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(conversation), search("Room"))
    }

    @Test
    fun duplicateConversations_areDeduplicatedById() {
        val conversation = ConversationFixtures.conversation(
            "A", "Room database"
        )

        val fake =
            FakeConversationRepository(listOf(conversation))

        val repository = object : ConversationRepository by fake {

            override val conversations: List<Conversation>
                get() = listOf(conversation, conversation)
        }

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(conversation), search("Room"))
    }

    @Test
    fun pinnedConversations_appearBeforeNewerUnpinnedConversations() =
        runTest {
            val a = ConversationFixtures.conversation("A", "Room")
            val b = ConversationFixtures.conversation("B", "Room DAO")

            val repository =
                FakeConversationRepository(listOf(b, a))

            repository.setPinned(a.id, true)

            val search = SearchConversationsUseCase(repository)

            assertEquals(listOf(a, b), search("Room"))
        }

    @Test
    fun pinnedConversations_areSortedByLastActivity() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Room DAO")
        val c = ConversationFixtures.conversation("C", "Room entities")

        val repository =
            FakeConversationRepository(listOf(c, b, a))

        repository.setPinned(a.id, true)
        repository.setPinned(b.id, true)

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(b, a, c), search(""))
    }

    @Test
    fun unpinnedConversations_areSortedByLastActivity() = runTest {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Gemini")

        val repository =
            FakeConversationRepository(listOf(a, b))

        repository.save(b)

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(b, a), search(""))
    }

    @Test
    fun identicalTimestamps_areSortedByConversationId() {
        val a = ConversationFixtures.conversation("A", "Room")
        val b = ConversationFixtures.conversation("B", "Room")
        val c = ConversationFixtures.conversation("C", "Room")

        val fake = FakeConversationRepository(listOf(c, b, a))

        val controlledMetadata = listOf(a, b, c).associate {
            it.id to ConversationMetadata(
                conversationId = it.id,
                lastActivityAt = 1000L,
                isPinned = false
            )
        }

        val repository = object : ConversationRepository by fake {

            override val conversationMetadata:
                    Map<ConversationId, ConversationMetadata>
                get() = controlledMetadata
        }

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(a, b, c), search(""))
    }

    @Test
    fun pinnedConversationWithoutMatchingContent_isNotReturned() =
        runTest {
            val a = ConversationFixtures.conversation("A", "Room")
            val b = ConversationFixtures.conversation("B", "Gemini")

            val repository =
                FakeConversationRepository(listOf(a, b))

            repository.setPinned(b.id, true)

            val search = SearchConversationsUseCase(repository)

            assertEquals(listOf(a), search("Room"))
        }

    @Test
    fun searchOnlyMatchesMessagesOnEachConversationPath() {
        val sharedMessage = Message(
            id = MessageId("shared-message"),
            role = Role.USER,
            content = "Explain databases",
            sequence = 0L
        )

        val a = Conversation(
            id = ConversationId("A"),
            messages = listOf(
                sharedMessage,
                Message(
                    id = MessageId("sqlite-message"),
                    role = Role.MODEL,
                    content = "SQLite implementation",
                    sequence = 1L
                )
            )
        )

        val b = Conversation(
            id = ConversationId("B"),
            messages = listOf(
                sharedMessage,
                Message(
                    id = MessageId("postgres-message"),
                    role = Role.MODEL,
                    content = "PostgreSQL implementation",
                    sequence = 1L
                )
            )
        )

        val repository = FakeConversationRepository(listOf(a, b))
        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(a), search("SQLite"))

        assertEquals(listOf(b), search("PostgreSQL"))

        assertEquals(listOf(a, b), search("databases"))
    }

    @Test
    fun rewrittenMessages_areNoLongerSearchable() = runTest {
        val conversation = ConversationFixtures.conversation(
            "A",
            "Explain databases",
            "Explain SQLite",
            "Explain PostgreSQL"
        )

        val repository =
            FakeConversationRepository(listOf(conversation))

        val search = SearchConversationsUseCase(repository)

        assertEquals(listOf(conversation), search("PostgreSQL"))

        val rewritten = repository.rewriteUserMessage(
            conversationId = conversation.id,
            messageId = conversation.messages[1].id,
            replacementText = "Explain Room"
        )

        assertTrue(search("SQLite").isEmpty())
        assertTrue(search("PostgreSQL").isEmpty())

        assertEquals(listOf(rewritten), search("Room"))
    }

    @Test
    fun emptyRepository_returnsEmptyResults() {
        val repository = FakeConversationRepository()
        val search = SearchConversationsUseCase(repository)

        assertTrue(search("").isEmpty())
        assertTrue(search("Room").isEmpty())
    }
}
