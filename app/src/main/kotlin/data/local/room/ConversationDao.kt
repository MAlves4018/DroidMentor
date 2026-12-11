package data.local.room

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {

    @Query("""
        SELECT * FROM conversations
        WHERE isDeleted = 0
        ORDER BY isPinned DESC, updatedAtMillis DESC, id ASC
    """)
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations")
    suspend fun findAllIncludingDeleted(): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE id = :id AND isDeleted = 0 LIMIT 1")
    suspend fun findById(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE isActive = 1 AND isDeleted = 0 LIMIT 1")
    suspend fun findActive(): ConversationEntity?

    @Upsert
    suspend fun upsert(conversation: ConversationEntity)

    @Query("UPDATE conversations SET isActive = 0 WHERE isActive = 1")
    suspend fun clearActive()

    @Query("UPDATE conversations SET isActive = 1 WHERE id = :id AND isDeleted = 0")
    suspend fun setActive(id: String): Int

    @Query("""
        UPDATE conversations
        SET updatedAtMillis = :timestamp
        WHERE id = :id
    """)
    suspend fun updateTimestamp(id: String, timestamp: Long): Int

    @Query("""
        UPDATE conversations
        SET customTitle = :title
        WHERE id = :id AND isDeleted = 0
    """)
    suspend fun rename(id: String, title: String): Int

    @Query("""
        UPDATE conversations
        SET isPinned = :isPinned
        WHERE id = :id AND isDeleted = 0
    """)
    suspend fun setPinned(id: String, isPinned: Boolean): Int

    @Query("""
        UPDATE conversations
        SET projectId = :projectId
        WHERE id = :id AND isDeleted = 0
    """)
    suspend fun moveToProject(
        id: String,
        projectId: String?
    ): Int

    // Never cascade-delete rows still used by a visible conversation.
    @Query("DELETE FROM conversations WHERE id = :id AND isDeleted = 1 AND NOT EXISTS (SELECT 1 FROM messages WHERE conversationId = :id)")
    suspend fun deleteById(id: String): Int
}