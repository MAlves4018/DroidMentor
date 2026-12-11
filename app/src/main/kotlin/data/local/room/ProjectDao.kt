package data.local.room

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Insert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {

    @Query("""
        SELECT * FROM projects
        ORDER BY updatedAtMillis DESC, id ASC
    """)
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("""
        SELECT * FROM projects
        ORDER BY updatedAtMillis DESC, id ASC
    """)
    suspend fun findAll(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): ProjectEntity?

    @Insert
    suspend fun insert(project: ProjectEntity)

    @Query("""
        UPDATE projects
        SET name = :name, updatedAtMillis = :timestamp
        WHERE id = :id
    """)
    suspend fun rename(
        id: String,
        name: String,
        timestamp: Long
    ): Int

    @Query("""
        UPDATE projects
        SET updatedAtMillis = :timestamp
        WHERE id = :id
    """)
    suspend fun updateTimestamp(
        id: String,
        timestamp: Long
    ): Int

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String): Int
}