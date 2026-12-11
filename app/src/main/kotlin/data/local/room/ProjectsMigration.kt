package data.local.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Introduces project organization while preserving existing
 * conversations, messages, branches and history metadata.
 */
val PROJECTS_MIGRATION = object : Migration(4, 5) {

    override fun migrate(db: SupportSQLiteDatabase) {

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS projects (
                id TEXT NOT NULL,
                name TEXT NOT NULL,
                createdAtMillis INTEGER NOT NULL,
                updatedAtMillis INTEGER NOT NULL,
                PRIMARY KEY(id)
            )
        """.trimIndent())

        db.execSQL("""
            ALTER TABLE conversations
            ADD COLUMN projectId TEXT
                REFERENCES projects(id)
                ON UPDATE NO ACTION
                ON DELETE SET NULL
        """.trimIndent())

        db.execSQL("""
            CREATE INDEX IF NOT EXISTS
                index_conversations_projectId
            ON conversations(projectId)
        """.trimIndent())
    }
}