package data.local.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val IMAGE_ATTACHMENT_MIGRATION = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE conversations SET customTitle = NULL, isPinned = 0 WHERE isDeleted = 1")
        // Both nullable embedded records are metadata only. Existing rows have no image.
        for (table in listOf("messages", "conversations")) {
            for (column in listOf("id TEXT", "displayName TEXT", "mimeType TEXT", "byteCount INTEGER",
                "sha256 TEXT", "width INTEGER", "height INTEGER")) {
                db.execSQL("ALTER TABLE $table ADD COLUMN image_$column")
            }
        }
    }
}
