package data.local.room

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        ProjectEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class DroidMentorDatabase : RoomDatabase() {

    abstract fun conversationDao(): ConversationDao

    abstract fun messageDao(): MessageDao

    abstract fun projectDao(): ProjectDao

    companion object {
        const val DATABASE_NAME = "droidmentor.db"
    }
}