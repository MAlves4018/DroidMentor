package data.local.room

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class DroidMentorDatabase : RoomDatabase() {

    abstract fun conversationDao(): ConversationDao

    abstract fun messageDao(): MessageDao

    companion object {
        const val DATABASE_NAME = "droidmentor.db"
    }
}