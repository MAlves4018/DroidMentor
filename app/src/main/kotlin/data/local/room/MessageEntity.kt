package data.local.room

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(
            value = ["conversationId", "sequence"],
            unique = true
        )
    ]
)
data class MessageEntity(
    @PrimaryKey
    val id: String,

    val conversationId: String,

    val role: String,

    val content: String,

    val sequence: Long,

    val createdAtMillis: Long,
    val parentId: String? = null,
)
