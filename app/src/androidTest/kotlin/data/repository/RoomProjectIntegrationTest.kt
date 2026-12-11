package data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import data.local.room.DroidMentorDatabase
import domain.model.Message
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.model.identity.ProjectId
import domain.usecase.SearchConversationsUseCase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RoomProjectIntegrationTest {

    private lateinit var context: Context
    private lateinit var database: DroidMentorDatabase
    private lateinit var repository: RoomConversationRepository
    private lateinit var databaseName: String

    @Before
    fun setup() {
        context = InstrumentationRegistry
            .getInstrumentation()
            .targetContext

        databaseName = "project-test-${UUID.randomUUID()}.db"

        runBlocking {
            openDatabase()
        }
    }

    @After
    fun cleanup() {
        if (::database.isInitialized) {
            database.close()
        }

        context.deleteDatabase(databaseName)
    }

    private suspend fun openDatabase() {
        database = Room.databaseBuilder(
            context,
            DroidMentorDatabase::class.java,
            databaseName
        ).build()

        repository = RoomConversationRepository(database)

        repository.initialize()
    }

    private suspend fun reopenDatabase() {
        database.close()
        openDatabase()
    }

    private fun message(
        id: String,
        sequence: Long,
        content: String,
        role: Role = Role.USER
    ): Message =
        Message(
            id = MessageId(id),
            sequence = sequence,
            content = content,
            role = role
        )

    // Project creation

    @Test
    fun projectsAreCreatedAndPersisted() = runBlocking {
        val first = repository.createProject(
            "  PDM Assignment  "
        )

        val second = repository.createProject(
            "Android Development"
        )

        assertNotEquals(first.id, second.id)

        assertEquals("PDM Assignment", first.name)
        assertEquals("Android Development", second.name)

        assertEquals(2, repository.projects.size)

        assertEquals(
            first,
            repository.findProject(first.id)
        )

        assertEquals(
            second,
            repository.findProject(second.id)
        )

        assertTrue(repository.conversations.isEmpty())
        assertNull(repository.activeId)

        assertEquals(
            2,
            database.projectDao().findAll().size
        )

        reopenDatabase()

        assertEquals(
            setOf(first, second),
            repository.projects.toSet()
        )
    }

    @Test
    fun duplicateProjectNamesHaveIndependentIdentities() =
        runBlocking {

            val first = repository.createProject("University")
            val second = repository.createProject("University")

            assertNotEquals(first.id, second.id)

            assertEquals(2, repository.projects.size)

            repository.deleteProject(first.id)

            assertNull(repository.findProject(first.id))

            assertEquals(
                second,
                repository.findProject(second.id)
            )
        }

    // Project rename

    @Test
    fun renamingProjectPreservesIdentityAndConversations() =
        runBlocking {

            val project = repository.createProject(
                "Old project name"
            )

            val conversation = repository.createInProject(
                project.id
            )

            val originalMetadata = repository.findMetadata(
                conversation.id
            )

            repository.renameProject(
                project.id,
                "  New project name  "
            )

            val renamed = requireNotNull(
                repository.findProject(project.id)
            )

            assertEquals(project.id, renamed.id)
            assertEquals("New project name", renamed.name)

            assertEquals(
                project.createdAtMillis,
                renamed.createdAtMillis
            )

            assertEquals(
                originalMetadata,
                repository.findMetadata(conversation.id)
            )

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )

            assertEquals(
                conversation.id,
                repository.activeId
            )

            reopenDatabase()

            assertEquals(
                renamed,
                repository.findProject(project.id)
            )

            assertEquals(
                project.id,
                repository.findMetadata(conversation.id)?.projectId
            )
        }

    // Conversation creation

    @Test
    fun creatingConversationInsideProjectPersistsAndActivatesIt() =
        runBlocking {

            val project = repository.createProject(
                "PDM Assignment"
            )

            val independent = repository.create()

            val conversation = repository.createInProject(
                project.id
            )

            assertEquals(
                project.id,
                repository.findMetadata(conversation.id)?.projectId
            )

            assertNull(
                repository.findMetadata(independent.id)?.projectId
            )

            assertEquals(
                conversation.id,
                repository.activeId
            )

            assertEquals(
                conversation.id,
                repository.resumableId()
            )

            val entity = requireNotNull(
                database.conversationDao()
                    .findById(conversation.id.value)
            )

            assertEquals(project.id.value, entity.projectId)
            assertTrue(entity.isActive)

            reopenDatabase()

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )

            assertEquals(
                project.id,
                repository.findMetadata(conversation.id)?.projectId
            )

            assertEquals(
                conversation.id,
                repository.activeId
            )
        }

    // Conversation movement

    @Test
    fun conversationsCanMoveBetweenProjectsWithoutLosingData() =
        runBlocking {

            val first = repository.createProject("Project A")
            val second = repository.createProject("Project B")

            val conversation = repository.create()
                .append(message("u1", 0L, "Explain Room"))
                .append(
                    message(
                        "m1",
                        1L,
                        "Room provides local persistence",
                        Role.MODEL
                    )
                )

            repository.save(conversation)

            repository.rename(
                conversation.id,
                "Database discussion"
            )

            repository.setPinned(
                conversation.id,
                true
            )

            val originalMetadata = requireNotNull(
                repository.findMetadata(conversation.id)
            )

            val originalMessages = database.messageDao()
                .findByConversationId(conversation.id.value)

            // Independent -> Project A

            repository.moveToProject(
                conversation.id,
                first.id
            )

            assertEquals(
                originalMetadata.copy(projectId = first.id),
                repository.findMetadata(conversation.id)
            )

            // Project A -> Project B

            repository.moveToProject(
                conversation.id,
                second.id
            )

            assertEquals(
                originalMetadata.copy(projectId = second.id),
                repository.findMetadata(conversation.id)
            )

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )

            assertEquals(
                conversation.id,
                repository.activeId
            )

            reopenDatabase()

            assertEquals(
                second.id,
                repository.findMetadata(conversation.id)?.projectId
            )

            // Project B -> Independent History

            repository.moveToProject(
                conversation.id,
                null
            )

            assertEquals(
                originalMetadata,
                repository.findMetadata(conversation.id)
            )

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )

            assertEquals(
                originalMessages,
                database.messageDao()
                    .findByConversationId(conversation.id.value)
            )

            reopenDatabase()

            assertEquals(
                originalMetadata,
                repository.findMetadata(conversation.id)
            )

            assertEquals(
                conversation,
                repository.find(conversation.id)
            )
        }

    @Test
    fun movingToCurrentProjectDoesNotChangeMetadata() =
        runBlocking {

            val project = repository.createProject("Project A")

            val conversation = repository.createInProject(
                project.id
            )

            val originalMetadata = repository.findMetadata(
                conversation.id
            )

            val originalProject = repository.findProject(
                project.id
            )

            repository.moveToProject(
                conversation.id,
                project.id
            )

            assertEquals(
                originalMetadata,
                repository.findMetadata(conversation.id)
            )

            assertEquals(
                originalProject,
                repository.findProject(project.id)
            )

            assertEquals(
                conversation.id,
                repository.activeId
            )
        }

    // Project deletion

    @Test
    fun deletingProjectPreservesConversationsMessagesAndMetadata() =
        runBlocking {

            val project = repository.createProject("Project A")

            val unrelatedProject = repository.createProject(
                "Project B"
            )

            val first = repository.createInProject(project.id)
                .append(message("u1", 0L, "First conversation"))

            repository.save(first)

            val unrelated = repository.createInProject(
                unrelatedProject.id
            ).append(
                message("u2", 0L, "Unrelated conversation")
            )

            repository.save(unrelated)

            val second = repository.createInProject(project.id)
                .append(message("u3", 0L, "Second conversation"))

            repository.save(second)

            repository.rename(
                first.id,
                "Renamed conversation"
            )

            repository.setPinned(first.id, true)

            val originalMetadata = repository.conversationMetadata
                .toMap()

            val originalMessages = database.messageDao()
                .findAll()
                .associateBy { it.id }

            repository.deleteProject(project.id)

            assertNull(repository.findProject(project.id))

            assertNotNull(
                repository.findProject(unrelatedProject.id)
            )

            assertEquals(3, repository.conversations.size)

            assertEquals(first, repository.find(first.id))
            assertEquals(second, repository.find(second.id))
            assertEquals(unrelated, repository.find(unrelated.id))

            assertEquals(
                originalMetadata.getValue(first.id)
                    .copy(projectId = null),
                repository.findMetadata(first.id)
            )

            assertEquals(
                originalMetadata.getValue(second.id)
                    .copy(projectId = null),
                repository.findMetadata(second.id)
            )

            assertEquals(
                originalMetadata.getValue(unrelated.id),
                repository.findMetadata(unrelated.id)
            )

            assertEquals(second.id, repository.activeId)

            assertEquals(
                originalMessages,
                database.messageDao()
                    .findAll()
                    .associateBy { it.id }
            )

            reopenDatabase()

            assertNull(repository.findProject(project.id))

            assertNull(
                repository.findMetadata(first.id)?.projectId
            )

            assertNull(
                repository.findMetadata(second.id)?.projectId
            )

            assertEquals(
                unrelatedProject.id,
                repository.findMetadata(unrelated.id)?.projectId
            )

            assertEquals(3, repository.conversations.size)
            assertEquals(second.id, repository.activeId)

            assertEquals(
                originalMessages,
                database.messageDao()
                    .findAll()
                    .associateBy { it.id }
            )
        }

    @Test
    fun deletingConversationDoesNotDeleteItsProject() =
        runBlocking {

            val project = repository.createProject("Project A")

            val first = repository.createInProject(project.id)

            val second = repository.createInProject(project.id)
                .append(message("u1", 0L, "Keep this message"))

            repository.save(second)

            repository.delete(first.id)

            assertNull(repository.find(first.id))

            assertNull(
                repository.findMetadata(first.id)
            )

            assertNotNull(
                repository.findProject(project.id)
            )

            assertEquals(
                project.id,
                repository.findMetadata(second.id)?.projectId
            )

            assertEquals(
                second,
                repository.find(second.id)
            )

            assertEquals(second.id, repository.activeId)

            reopenDatabase()

            assertNotNull(
                repository.findProject(project.id)
            )

            assertEquals(
                second,
                repository.find(second.id)
            )
        }

    // Saving and rewriting messages

    @Test
    fun savingAndRewritingPreserveProjectMembership() =
        runBlocking {

            val project = repository.createProject("Project A")

            val conversation = repository.createInProject(
                project.id
            )

            repository.rename(
                conversation.id,
                "Database discussion"
            )

            repository.setPinned(conversation.id, true)

            val updated = conversation
                .append(message("u1", 0L, "Explain SQL"))
                .append(
                    message(
                        "m1",
                        1L,
                        "SQL is a query language",
                        Role.MODEL
                    )
                )

            repository.save(updated)

            val savedMetadata = requireNotNull(
                repository.findMetadata(conversation.id)
            )

            assertEquals(project.id, savedMetadata.projectId)

            assertEquals(
                "Database discussion",
                savedMetadata.customTitle
            )

            assertTrue(savedMetadata.isPinned)

            val rewritten = repository.rewriteUserMessage(
                conversation.id,
                MessageId("u1"),
                "Explain Room instead"
            )

            assertEquals(1, rewritten.messages.size)

            assertEquals(
                "Explain Room instead",
                rewritten.messages.single().content
            )

            val rewrittenMetadata = requireNotNull(
                repository.findMetadata(conversation.id)
            )

            assertEquals(
                project.id,
                rewrittenMetadata.projectId
            )

            assertEquals(
                "Database discussion",
                rewrittenMetadata.customTitle
            )

            assertTrue(rewrittenMetadata.isPinned)

            reopenDatabase()

            assertEquals(
                rewritten,
                repository.find(conversation.id)
            )

            assertEquals(
                rewrittenMetadata,
                repository.findMetadata(conversation.id)
            )
        }

    // Branching

    @Test
    fun branchingInProjectInheritsProjectMembership() =
        runBlocking {

            val project = repository.createProject("Project A")

            val source = repository.createInProject(project.id)
                .append(message("u1", 0L, "Explain databases"))
                .append(
                    message(
                        "m1",
                        1L,
                        "Database explanation",
                        Role.MODEL
                    )
                )
                .append(
                    message(
                        "u2",
                        2L,
                        "Explain SQLite"
                    )
                )

            repository.save(source)

            repository.rename(source.id, "Custom source title")
            repository.setPinned(source.id, true)

            val branch = repository.branchFrom(
                source,
                MessageId("m1")
            )

            assertNotEquals(source.id, branch.id)

            assertEquals(
                source.messages.take(2),
                branch.messages
            )

            val branchMetadata = requireNotNull(
                repository.findMetadata(branch.id)
            )

            assertEquals(project.id, branchMetadata.projectId)

            // A new branch does not inherit rename or pin state.

            assertNull(branchMetadata.customTitle)
            assertFalse(branchMetadata.isPinned)

            assertEquals(source.id, repository.activeId)

            val updatedBranch = branch.append(
                message(
                    "branch-u1",
                    repository.nextSequence(branch),
                    "Explain PostgreSQL"
                )
            )

            repository.save(updatedBranch)

            assertEquals(
                source,
                repository.find(source.id)
            )

            assertEquals(
                updatedBranch,
                repository.find(branch.id)
            )

            reopenDatabase()

            assertEquals(
                project.id,
                repository.findMetadata(source.id)?.projectId
            )

            assertEquals(
                project.id,
                repository.findMetadata(branch.id)?.projectId
            )

            assertEquals(
                updatedBranch,
                repository.find(branch.id)
            )

            assertEquals(source.id, repository.activeId)
        }

    @Test
    fun movingSourceDoesNotMoveExistingBranch() =
        runBlocking {

            val first = repository.createProject("Project A")
            val second = repository.createProject("Project B")

            val source = repository.createInProject(first.id)
                .append(message("u1", 0L, "Shared question"))
                .append(
                    message(
                        "m1",
                        1L,
                        "Shared answer",
                        Role.MODEL
                    )
                )

            repository.save(source)

            val branch = repository.branchFrom(
                source,
                MessageId("m1")
            )

            repository.moveToProject(
                source.id,
                second.id
            )

            assertEquals(
                second.id,
                repository.findMetadata(source.id)?.projectId
            )

            assertEquals(
                first.id,
                repository.findMetadata(branch.id)?.projectId
            )

            assertEquals(
                source,
                repository.find(source.id)
            )

            assertEquals(
                branch,
                repository.find(branch.id)
            )

            reopenDatabase()

            assertEquals(
                second.id,
                repository.findMetadata(source.id)?.projectId
            )

            assertEquals(
                first.id,
                repository.findMetadata(branch.id)?.projectId
            )
        }

    @Test
    fun branchingIndependentConversationRemainsIndependent() =
        runBlocking {

            val source = repository.create()
                .append(message("u1", 0L, "Independent question"))

            repository.save(source)

            val branch = repository.branchFrom(
                source,
                MessageId("u1")
            )

            assertNull(
                repository.findMetadata(source.id)?.projectId
            )

            assertNull(
                repository.findMetadata(branch.id)?.projectId
            )

            assertEquals(
                source.messages,
                branch.messages
            )

            assertEquals(source.id, repository.activeId)
        }

    @Test
    fun deletingProjectPreservesSharedBranchPaths() =
        runBlocking {

            val project = repository.createProject("Project A")

            val source = repository.createInProject(project.id)
                .append(message("u1", 0L, "Shared question"))
                .append(
                    message(
                        "m1",
                        1L,
                        "Shared answer",
                        Role.MODEL
                    )
                )
                .append(message("u2", 2L, "Source follow-up"))

            repository.save(source)

            val branch = repository.branchFrom(
                source,
                MessageId("m1")
            ).append(
                message("branch-u1", 2L, "Branch follow-up")
            )

            repository.save(branch)

            val originalMessages = database.messageDao()
                .findAll()
                .associateBy { it.id }

            repository.deleteProject(project.id)

            assertNull(
                repository.findMetadata(source.id)?.projectId
            )

            assertNull(
                repository.findMetadata(branch.id)?.projectId
            )

            assertEquals(source, repository.find(source.id))
            assertEquals(branch, repository.find(branch.id))

            assertEquals(
                originalMessages,
                database.messageDao()
                    .findAll()
                    .associateBy { it.id }
            )

            reopenDatabase()

            assertTrue(repository.projects.isEmpty())

            assertEquals(source, repository.find(source.id))
            assertEquals(branch, repository.find(branch.id))

            assertEquals(
                originalMessages,
                database.messageDao()
                    .findAll()
                    .associateBy { it.id }
            )
        }

    // Global search

    @Test
    fun searchIncludesIndependentAndProjectConversations() =
        runBlocking {

            val first = repository.createProject("Project A")
            val second = repository.createProject("Project B")

            val independent = repository.create()
                .append(message("u1", 0L, "Explain Room"))

            repository.save(independent)

            val firstChat = repository.createInProject(first.id)
                .append(message("u2", 0L, "Room database"))

            repository.save(firstChat)

            val secondChat = repository.createInProject(second.id)
                .append(message("u3", 0L, "Android development"))
                .append(
                    message(
                        "m3",
                        1L,
                        "We can use Room for persistence",
                        Role.MODEL
                    )
                )

            repository.save(secondChat)

            val unrelated = repository.createInProject(first.id)
                .append(message("u4", 0L, "Explain networking"))

            repository.save(unrelated)

            repository.setPinned(firstChat.id, true)

            val search = SearchConversationsUseCase(repository)

            val results = search("room")

            assertEquals(3, results.size)

            assertEquals(
                setOf(
                    independent.id,
                    firstChat.id,
                    secondChat.id
                ),
                results.map { it.id }.toSet()
            )

            assertEquals(firstChat.id, results.first().id)

            assertFalse(
                results.any { it.id == unrelated.id }
            )

            reopenDatabase()

            val reopenedResults =
                SearchConversationsUseCase(repository)("room")

            assertEquals(
                results.map { it.id },
                reopenedResults.map { it.id }
            )
        }

    // Input validation

    @Test
    fun blankProjectNamesAreRejected() = runBlocking {
        val creation = runCatching {
            repository.createProject("   ")
        }

        assertTrue(
            creation.exceptionOrNull() is IllegalArgumentException
        )

        assertTrue(repository.projects.isEmpty())

        val project = repository.createProject("Valid project")

        val rename = runCatching {
            repository.renameProject(project.id, "   ")
        }

        assertTrue(
            rename.exceptionOrNull() is IllegalArgumentException
        )

        assertEquals(
            project,
            repository.findProject(project.id)
        )
    }

    @Test
    fun creatingChatInUnknownProjectPreservesActiveConversation() =
        runBlocking {

            val existing = repository.create()

            val result = runCatching {
                repository.createInProject(
                    ProjectId("missing-project")
                )
            }

            assertTrue(result.isFailure)

            assertEquals(
                listOf(existing),
                repository.conversations
            )

            assertEquals(existing.id, repository.activeId)

            assertEquals(
                1,
                database.conversationDao()
                    .findAllIncludingDeleted()
                    .size
            )
        }

    @Test
    fun movingToUnknownProjectPreservesOriginalMembership() =
        runBlocking {

            val project = repository.createProject("Project A")

            val conversation = repository.createInProject(
                project.id
            )

            val originalMetadata = repository.findMetadata(
                conversation.id
            )

            val originalProjects = repository.projects.toList()

            val result = runCatching {
                repository.moveToProject(
                    conversation.id,
                    ProjectId("missing-project")
                )
            }

            assertTrue(result.isFailure)

            assertEquals(
                originalMetadata,
                repository.findMetadata(conversation.id)
            )

            assertEquals(
                originalProjects,
                repository.projects
            )

            assertEquals(
                conversation.id,
                repository.activeId
            )

            reopenDatabase()

            assertEquals(
                originalMetadata,
                repository.findMetadata(conversation.id)
            )
        }

    @Test
    fun movingUnknownConversationDoesNotModifyProjects() =
        runBlocking {

            val project = repository.createProject("Project A")

            val result = runCatching {
                repository.moveToProject(
                    ConversationId("missing-conversation"),
                    project.id
                )
            }

            assertTrue(result.isFailure)

            assertEquals(
                project,
                repository.findProject(project.id)
            )

            assertTrue(repository.conversations.isEmpty())
            assertNull(repository.activeId)
        }

    // Database foreign key enforcement

    @Test
    fun databaseRejectsInvalidProjectForeignKey() =
        runBlocking {

            val conversation = repository.create()

            val result = runCatching {
                database.conversationDao().moveToProject(
                    id = conversation.id.value,
                    projectId = "missing-project"
                )
            }

            assertTrue(result.isFailure)

            val entity = requireNotNull(
                database.conversationDao()
                    .findById(conversation.id.value)
            )

            assertNull(entity.projectId)

            reopenDatabase()

            assertNull(
                repository.findMetadata(conversation.id)?.projectId
            )
        }
}