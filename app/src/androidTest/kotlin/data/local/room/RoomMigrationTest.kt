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

    @Test
    fun version1MigratesWithoutLosingMessages() {

        // Create database using the exported version 1 schema
        helper.createDatabase(databaseName, 1).apply {
            execSQL("INSERT INTO conversations VALUES ('chat', 1, 2, 1)")
            execSQL("INSERT INTO messages VALUES ('u', 'chat', 'USER', 'Question', 0, 1)")
            execSQL("INSERT INTO messages VALUES ('m', 'chat', 'MODEL', 'Answer', 3, 2)")
        }.close()

        val database = Room.databaseBuilder(
            context,
            DroidMentorDatabase::class.java,
            databaseName
        ).addMigrations(BRANCHING_MIGRATION, INDEPENDENT_BRANCHES_MIGRATION).build()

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
                    "isDeleted"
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

            sql.query("SELECT parentId FROM messages WHERE id = 'm'").use {
                assertTrue(it.moveToFirst())
                assertEquals("u", it.getString(0))
            }
            sql.query("SELECT activeHeadId FROM conversations WHERE id = 'chat'").use {
                assertTrue(it.moveToFirst())
                assertEquals("m", it.getString(0))
            }

            // Verify cascade deletion
            sql.query("PRAGMA foreign_key_list(messages)").use {
                    cursor ->
                var hasCascade = false

                while (cursor.moveToNext()) {
                    val table = cursor.getString(
                        cursor.getColumnIndexOrThrow("table")
                    )
                    val action = cursor.getString(
                        cursor.getColumnIndexOrThrow("on_delete")
                    )

                    if (table == "conversations" &&
                        action.equals("CASCADE", ignoreCase = true)
                    ) {
                        hasCascade = true
                    }
                }

                assertTrue(hasCascade)
            }

        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun version2MigratesAllLeavesToIndependentConversations() = runBlocking {
        helper.createDatabase(databaseName, 2).apply {
            execSQL("INSERT INTO conversations VALUES ('chat', 1, 2, 1, 'm3')")
            execSQL("INSERT INTO messages VALUES ('u1', 'chat', 'USER', 'Question', 0, 1, NULL)")
            execSQL("INSERT INTO messages VALUES ('m1', 'chat', 'MODEL', 'Answer', 1, 2, 'u1')")
            execSQL("INSERT INTO messages VALUES ('u2', 'chat', 'USER', 'Original follow-up', 2, 3, 'm1')")
            execSQL("INSERT INTO messages VALUES ('m2', 'chat', 'MODEL', 'Original answer', 3, 4, 'u2')")
            execSQL("INSERT INTO messages VALUES ('u3', 'chat', 'USER', 'Alternative follow-up', 4, 5, 'm1')")
            execSQL("INSERT INTO messages VALUES ('m3', 'chat', 'MODEL', 'Alternative answer', 5, 6, 'u3')")
        }.close()
        val database = Room.databaseBuilder(context, DroidMentorDatabase::class.java, databaseName)
            .addMigrations(BRANCHING_MIGRATION, INDEPENDENT_BRANCHES_MIGRATION).build()
        try {
            val repo = RoomConversationRepository(database)
            repo.initialize()
            val original = requireNotNull(repo.find(ConversationId("chat")))
            val branch = repo.conversations.single { it.id != original.id }
            assertEquals(listOf("u1", "m1", "u2", "m2"), original.messages.map { it.id.value })
            assertEquals(listOf("u1", "m1", "u3", "m3"), branch.messages.map { it.id.value })
            assertEquals(branch.id, repo.resumableId())
            assertEquals("Branch Question", branch.title)
            assertEquals(6, database.messageDao().findAll().size)
            assertEquals(listOf("u3", "m3"), database.messageDao().findByConversationId(branch.id.value).map { it.id })
            assertEquals(6L, database.messageDao().findById(branch.id.value, "m3")!!.createdAtMillis)
        } finally { database.close(); context.deleteDatabase(databaseName) }
    }

    private fun getColumns(
        database: SupportSQLiteDatabase,
        table: String
    ): Set<String> {

        val columns = mutableSetOf<String>()

        database.query("PRAGMA table_info($table)").use {
                cursor ->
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