package data.local.room

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey
    val id: String,

    val name: String,

    val createdAtMillis: Long,

    val updatedAtMillis: Long,
)