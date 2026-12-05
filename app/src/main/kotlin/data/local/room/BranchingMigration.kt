package data.local.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val BRANCHING_MIGRATION = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN parentId TEXT")
        db.execSQL("ALTER TABLE conversations ADD COLUMN activeHeadId TEXT")
        db.execSQL("""
            UPDATE messages SET parentId = (
                SELECT previous.id FROM messages AS previous
                WHERE previous.conversationId = messages.conversationId
                AND previous.sequence < messages.sequence
                ORDER BY previous.sequence DESC LIMIT 1
            )
        """.trimIndent())
        db.execSQL("""
            UPDATE conversations SET activeHeadId = (
                SELECT id FROM messages WHERE conversationId = conversations.id
                ORDER BY sequence DESC LIMIT 1
            )
        """.trimIndent())
    }
}
