package data.local.room

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import data.repository.RoomConversationRepository
import domain.model.identity.ConversationId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {

    private val context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private val databaseName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        DroidMentorDatabase::class.java
    )

    private fun openDatabase(): DroidMentorDatabase =
        Room.databaseBuilder(
            context,
            DroidMentorDatabase::class.java,
            databaseName
        ).addMigrations(
            BRANCHING_MIGRATION,
            INDEPENDENT_BRANCHES_MIGRATION,
            HISTORY_ORGANIZATION_MIGRATION,
            PROJECTS_MIGRATION
        ).build()

    @Test
    fun version1MigratesWithoutLosingMessages() {

        helper.createDatabase(databaseName, 1).apply {
            execSQL("INSERT INTO conversations VALUES ('chat', 1, 2, 1)")
            execSQL("INSERT INTO messages VALUES ('u', 'chat', 'USER', 'Question', 0, 1)")
            execSQL("INSERT INTO messages VALUES ('m', 'chat', 'MODEL', 'Answer', 3, 2)")
        }.close()

        val database = openDatabase()

        try {
            val sql = database.openHelper.writableDatabase

            assertEquals(
                setOf(
                    "id",
                    "createdAtMillis",
                    "updatedAtMillis",
                    "isActive",
                    "activeHeadId",
                    "branchTitle",
                    "isDeleted",
                    "customTitle",
                    "isPinned",
                    "projectId"
                ),
                getColumns(sql, "conversations")
            )

            assertEquals(
                setOf(
                    "id",
                    "conversationId",
                    "role",
                    "content",
                    "sequence",
                    "createdAtMillis",
                    "parentId"
                ),
                getColumns(sql, "messages")
            )

            assertEquals(
                setOf(
                    "id",
                    "name",
                    "createdAtMillis",
                    "updatedAtMillis"
                ),
                getColumns(sql, "projects")
            )

            sql.query(
                "SELECT parentId FROM messages WHERE id = 'm'"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("u", it.getString(0))
            }

            sql.query(
                """
                SELECT activeHeadId, customTitle, isPinned, projectId
                FROM conversations
                WHERE id = 'chat'
                """.trimIndent()
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("m", it.getString(0))
                assertTrue(it.isNull(1))
                assertEquals(0, it.getInt(2))
                assertTrue(it.isNull(3))
            }

            // Verify that the original message foreign key survives.
            sql.query("PRAGMA foreign_key_list(messages)").use { cursor ->
                var hasCascade = false

                while (cursor.moveToNext()) {
                    val table = cursor.getString(
                        cursor.getColumnIndexOrThrow("table")
                    )

                    val action = cursor.getString(
                        cursor.getColumnIndexOrThrow("on_delete")
                    )

                    if (
                        table == "conversations" &&
                        action.equals("CASCADE", ignoreCase = true)
                    ) {
                        hasCascade = true
                    }
                }

                assertTrue(hasCascade)
            }

            assertProjectForeignKey(sql)
            assertForeignKeyIntegrity(sql)

        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun version2MigratesAllLeavesToIndependentConversations() =
        runBlocking {

            helper.createDatabase(databaseName, 2).apply {
                execSQL("INSERT INTO conversations VALUES ('chat', 1, 2, 1, 'm3')")
                execSQL("INSERT INTO messages VALUES ('u1', 'chat', 'USER', 'Question', 0, 1, NULL)")
                execSQL("INSERT INTO messages VALUES ('m1', 'chat', 'MODEL', 'Answer', 1, 2, 'u1')")
                execSQL("INSERT INTO messages VALUES ('u2', 'chat', 'USER', 'Original follow-up', 2, 3, 'm1')")
                execSQL("INSERT INTO messages VALUES ('m2', 'chat', 'MODEL', 'Original answer', 3, 4, 'u2')")
                execSQL("INSERT INTO messages VALUES ('u3', 'chat', 'USER', 'Alternative follow-up', 4, 5, 'm1')")
                execSQL("INSERT INTO messages VALUES ('m3', 'chat', 'MODEL', 'Alternative answer', 5, 6, 'u3')")
            }.close()

            val database = openDatabase()

            try {
                val repo = RoomConversationRepository(database)

                repo.initialize()

                val original = requireNotNull(
                    repo.find(ConversationId("chat"))
                )

                val branch = repo.conversations.single {
                    it.id != original.id
                }

                assertEquals(
                    listOf("u1", "m1", "u2", "m2"),
                    original.messages.map { it.id.value }
                )

                assertEquals(
                    listOf("u1", "m1", "u3", "m3"),
                    branch.messages.map { it.id.value }
                )

                assertEquals(branch.id, repo.resumableId())

                assertEquals("Branch Question", branch.title)

                assertEquals(
                    6,
                    database.messageDao().findAll().size
                )

                assertEquals(
                    listOf("u3", "m3"),
                    database.messageDao()
                        .findByConversationId(branch.id.value)
                        .map { it.id }
                )

                assertEquals(
                    6L,
                    database.messageDao()
                        .findById(branch.id.value, "m3")!!
                        .createdAtMillis
                )

                // Migrated conversations receive default metadata.
                assertEquals(2, repo.conversationMetadata.size)

                repo.conversationMetadata.values.forEach { metadata ->
                    assertNull(metadata.customTitle)
                    assertFalse(metadata.isPinned)
                    assertNull(metadata.projectId)
                }

                assertTrue(repo.projects.isEmpty())

                assertForeignKeyIntegrity(
                    database.openHelper.writableDatabase
                )

            } finally {
                database.close()
                context.deleteDatabase(databaseName)
            }
        }

    @Test
    fun version3MigratesHistoryMetadataWithoutLosingBranches() =
        runBlocking {

            helper.createDatabase(databaseName, 3).apply {

                // Existing source conversation.
                execSQL(
                    """
                    INSERT INTO conversations (
                        id,
                        createdAtMillis,
                        updatedAtMillis,
                        isActive,
                        activeHeadId,
                        branchTitle,
                        isDeleted
                    ) VALUES (
                        'chat', 1, 100, 1, 'u2', NULL, 0
                    )
                    """.trimIndent()
                )

                // Existing independent branch.
                execSQL(
                    """
                    INSERT INTO conversations (
                        id,
                        createdAtMillis,
                        updatedAtMillis,
                        isActive,
                        activeHeadId,
                        branchTitle,
                        isDeleted
                    ) VALUES (
                        'branch', 2, 200, 0, 'u3',
                        'Branch Question', 0
                    )
                    """.trimIndent()
                )

                // Shared conversation prefix.
                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'u1', 'chat', 'USER',
                        'Question', 0, 1, NULL
                    )
                    """.trimIndent()
                )

                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'm1', 'chat', 'MODEL',
                        'Answer', 1, 2, 'u1'
                    )
                    """.trimIndent()
                )

                // Source-specific message.
                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'u2', 'chat', 'USER',
                        'Explain SQLite', 2, 3, 'm1'
                    )
                    """.trimIndent()
                )

                // Branch-specific message.
                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'u3', 'branch', 'USER',
                        'Explain PostgreSQL', 2, 4, 'm1'
                    )
                    """.trimIndent()
                )

            }.close()

            // Validate the original History migration independently.
            helper.runMigrationsAndValidate(
                databaseName,
                4,
                true,
                HISTORY_ORGANIZATION_MIGRATION
            ).close()

            // Opening the current database also migrates version 4 to 5.
            val database = openDatabase()

            try {
                val repo = RoomConversationRepository(database)

                repo.initialize()

                val source = requireNotNull(
                    repo.find(ConversationId("chat"))
                )

                val branch = requireNotNull(
                    repo.find(ConversationId("branch"))
                )

                assertEquals(2, repo.conversations.size)

                assertEquals(
                    listOf("u1", "m1", "u2"),
                    source.messages.map { it.id.value }
                )

                assertEquals(
                    listOf("u1", "m1", "u3"),
                    branch.messages.map { it.id.value }
                )

                assertEquals("Question", source.title)
                assertEquals("Branch Question", branch.title)

                assertEquals(source.id, repo.activeId)
                assertEquals(source.id, repo.resumableId())

                assertEquals(
                    4,
                    database.messageDao().findAll().size
                )

                val sourceMetadata = requireNotNull(
                    repo.findMetadata(source.id)
                )

                val branchMetadata = requireNotNull(
                    repo.findMetadata(branch.id)
                )

                assertNull(sourceMetadata.customTitle)
                assertNull(branchMetadata.customTitle)

                assertFalse(sourceMetadata.isPinned)
                assertFalse(branchMetadata.isPinned)

                assertNull(sourceMetadata.projectId)
                assertNull(branchMetadata.projectId)

                assertTrue(repo.projects.isEmpty())

                assertEquals(
                    100L,
                    sourceMetadata.lastActivityAt
                )

                assertEquals(
                    200L,
                    branchMetadata.lastActivityAt
                )

                // History operations still work after migration.
                repo.rename(source.id, "Database development")
                repo.setPinned(source.id, true)

                val updatedMetadata = requireNotNull(
                    repo.findMetadata(source.id)
                )

                assertEquals(
                    "Database development",
                    updatedMetadata.customTitle
                )

                assertTrue(updatedMetadata.isPinned)

                assertNull(updatedMetadata.projectId)

                assertEquals(
                    100L,
                    updatedMetadata.lastActivityAt
                )

                assertEquals(source, repo.find(source.id))
                assertEquals(branch, repo.find(branch.id))

                assertEquals(
                    branchMetadata,
                    repo.findMetadata(branch.id)
                )

                assertForeignKeyIntegrity(
                    database.openHelper.writableDatabase
                )

            } finally {
                database.close()
                context.deleteDatabase(databaseName)
            }
        }

    @Test
    fun version4MigratesProjectsWithoutLosingHistoryOrBranches() =
        runBlocking {

            helper.createDatabase(databaseName, 4).apply {

                // Renamed and pinned source conversation.
                execSQL(
                    """
                    INSERT INTO conversations (
                        id,
                        createdAtMillis,
                        updatedAtMillis,
                        isActive,
                        activeHeadId,
                        branchTitle,
                        isDeleted,
                        customTitle,
                        isPinned
                    ) VALUES (
                        'chat', 1, 100, 1, 'u2',
                        NULL, 0, 'Database development', 1
                    )
                    """.trimIndent()
                )

                // Renamed independent branch.
                execSQL(
                    """
                    INSERT INTO conversations (
                        id,
                        createdAtMillis,
                        updatedAtMillis,
                        isActive,
                        activeHeadId,
                        branchTitle,
                        isDeleted,
                        customTitle,
                        isPinned
                    ) VALUES (
                        'branch', 2, 200, 0, 'u3',
                        'Branch Question', 0,
                        'PostgreSQL discussion', 0
                    )
                    """.trimIndent()
                )

                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'u1', 'chat', 'USER',
                        'Question', 0, 1, NULL
                    )
                    """.trimIndent()
                )

                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'm1', 'chat', 'MODEL',
                        'Answer', 1, 2, 'u1'
                    )
                    """.trimIndent()
                )

                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'u2', 'chat', 'USER',
                        'Explain SQLite', 2, 3, 'm1'
                    )
                    """.trimIndent()
                )

                execSQL(
                    """
                    INSERT INTO messages VALUES (
                        'u3', 'branch', 'USER',
                        'Explain PostgreSQL', 2, 4, 'm1'
                    )
                    """.trimIndent()
                )

            }.close()

            // Validate the migration against the exported version 5 schema.
            helper.runMigrationsAndValidate(
                databaseName,
                5,
                true,
                PROJECTS_MIGRATION
            ).close()

            val database = openDatabase()

            try {
                val repo = RoomConversationRepository(database)

                repo.initialize()

                val source = requireNotNull(
                    repo.find(ConversationId("chat"))
                )

                val branch = requireNotNull(
                    repo.find(ConversationId("branch"))
                )

                // Existing conversations are preserved.
                assertEquals(2, repo.conversations.size)

                // No projects should be created automatically.
                assertTrue(repo.projects.isEmpty())

                // Shared message paths are preserved.
                assertEquals(
                    listOf("u1", "m1", "u2"),
                    source.messages.map { it.id.value }
                )

                assertEquals(
                    listOf("u1", "m1", "u3"),
                    branch.messages.map { it.id.value }
                )

                assertEquals(
                    listOf(
                        "Question",
                        "Answer",
                        "Explain SQLite"
                    ),
                    source.messages.map { it.content }
                )

                assertEquals(
                    listOf(
                        "Question",
                        "Answer",
                        "Explain PostgreSQL"
                    ),
                    branch.messages.map { it.content }
                )

                // Original active conversation is preserved.
                assertEquals(source.id, repo.activeId)
                assertEquals(source.id, repo.resumableId())

                // Original branch title is preserved.
                assertEquals("Branch Question", branch.title)

                val originalMessages = database.messageDao()
                    .findAll()
                    .associateBy { it.id }

                assertEquals(4, originalMessages.size)

                val sourceMetadata = requireNotNull(
                    repo.findMetadata(source.id)
                )

                val branchMetadata = requireNotNull(
                    repo.findMetadata(branch.id)
                )

                // Existing History metadata is preserved.
                assertEquals(
                    "Database development",
                    sourceMetadata.customTitle
                )

                assertEquals(
                    "PostgreSQL discussion",
                    branchMetadata.customTitle
                )

                assertTrue(sourceMetadata.isPinned)
                assertFalse(branchMetadata.isPinned)

                assertEquals(
                    100L,
                    sourceMetadata.lastActivityAt
                )

                assertEquals(
                    200L,
                    branchMetadata.lastActivityAt
                )

                // Existing conversations begin without a project.
                assertNull(sourceMetadata.projectId)
                assertNull(branchMetadata.projectId)

                val sql = database.openHelper.writableDatabase

                assertProjectForeignKey(sql)
                assertForeignKeyIntegrity(sql)

                // Project operations work on migrated conversations.
                val project = repo.createProject(
                    "Database Project"
                )

                assertEquals(
                    project,
                    repo.findProject(project.id)
                )

                repo.moveToProject(
                    source.id,
                    project.id
                )

                assertEquals(
                    project.id,
                    repo.findMetadata(source.id)?.projectId
                )

                // Moving the source does not move its existing branch.
                assertNull(
                    repo.findMetadata(branch.id)?.projectId
                )

                repo.moveToProject(
                    branch.id,
                    project.id
                )

                assertEquals(
                    project.id,
                    repo.findMetadata(branch.id)?.projectId
                )

                // Only project membership has changed.
                assertEquals(
                    sourceMetadata.copy(projectId = project.id),
                    repo.findMetadata(source.id)
                )

                assertEquals(
                    branchMetadata.copy(projectId = project.id),
                    repo.findMetadata(branch.id)
                )

                // Deleting the project must preserve both chats.
                repo.deleteProject(project.id)

                assertTrue(repo.projects.isEmpty())

                assertEquals(2, repo.conversations.size)

                assertEquals(
                    sourceMetadata,
                    repo.findMetadata(source.id)
                )

                assertEquals(
                    branchMetadata,
                    repo.findMetadata(branch.id)
                )

                // Conversation content and active paths remain unchanged.
                assertEquals(
                    source,
                    repo.find(source.id)
                )

                assertEquals(
                    branch,
                    repo.find(branch.id)
                )

                assertEquals(source.id, repo.activeId)

                // No physical messages were modified or deleted.
                assertEquals(
                    originalMessages,
                    database.messageDao()
                        .findAll()
                        .associateBy { it.id }
                )

                assertForeignKeyIntegrity(sql)

            } finally {
                database.close()
                context.deleteDatabase(databaseName)
            }
        }

    private fun assertProjectForeignKey(
        database: SupportSQLiteDatabase
    ) {
        database.query(
            "PRAGMA foreign_key_list(conversations)"
        ).use { cursor ->

            var hasProjectForeignKey = false

            while (cursor.moveToNext()) {
                val table = cursor.getString(
                    cursor.getColumnIndexOrThrow("table")
                )

                val from = cursor.getString(
                    cursor.getColumnIndexOrThrow("from")
                )

                val to = cursor.getString(
                    cursor.getColumnIndexOrThrow("to")
                )

                val onDelete = cursor.getString(
                    cursor.getColumnIndexOrThrow("on_delete")
                )

                if (
                    table == "projects" &&
                    from == "projectId" &&
                    to == "id" &&
                    onDelete.equals(
                        "SET NULL",
                        ignoreCase = true
                    )
                ) {
                    hasProjectForeignKey = true
                }
            }

            assertTrue(
                "Expected project foreign key with ON DELETE SET NULL",
                hasProjectForeignKey
            )
        }
    }

    private fun assertForeignKeyIntegrity(
        database: SupportSQLiteDatabase
    ) {
        database.query(
            "PRAGMA foreign_key_check"
        ).use { cursor ->
            assertFalse(
                "Database contains foreign key violations",
                cursor.moveToFirst()
            )
        }
    }

    private fun getColumns(
        database: SupportSQLiteDatabase,
        table: String
    ): Set<String> {

        val columns = mutableSetOf<String>()

        database.query("PRAGMA table_info($table)").use { cursor ->
            while (cursor.moveToNext()) {
                columns.add(
                    cursor.getString(
                        cursor.getColumnIndexOrThrow("name")
                    )
                )
            }
        }

        return columns
    }
}