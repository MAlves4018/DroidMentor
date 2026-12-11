package data.local.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversations",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["updatedAtMillis"]),
        Index(value = ["isActive"]),
        Index(value = ["projectId"])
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

    val projectId: String? = null,
)