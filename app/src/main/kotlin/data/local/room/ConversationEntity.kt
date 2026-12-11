package data.local.room

import androidx.room.ColumnInfo
import androidx.room.Embedded
import domain.model.ImageAttachment
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversations",
    indices = [
        Index(value = ["updatedAtMillis"]),
        Index(value = ["isActive"])
    ]
)
data class ConversationEntity(
    @PrimaryKey
    val id: String,

    val createdAtMillis: Long,

    val updatedAtMillis: Long,

    val isActive: Boolean = false,
    val activeHeadId: String? = null,
    val branchTitle: String? = null,

    @ColumnInfo(defaultValue = "0")
    val isDeleted: Boolean = false,

    val customTitle: String? = null,

    @ColumnInfo(defaultValue = "0")
    val isPinned: Boolean = false,

    @Embedded(prefix = "image_") val draftImage: ImageAttachment? = null,

    )
