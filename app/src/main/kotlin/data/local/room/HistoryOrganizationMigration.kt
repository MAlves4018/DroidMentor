package data.local.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Adds persistent conversation organization metadata
 * while preserving existing conversations and messages.
 */
val HISTORY_ORGANIZATION_MIGRATION = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE conversations ADD COLUMN customTitle TEXT"
        )

        db.execSQL(
            "ALTER TABLE conversations ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0"
        )
    }
}
