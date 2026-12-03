package com.pcbstudio.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** A stored project; [content] is `.pcbproj` text. */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val content: String,
    val updatedAt: Long,
)

/** Row projection that avoids loading project contents for the list. */
data class ProjectSummary(val id: Long, val name: String, val updatedAt: Long)

/** Project queries. */
@Dao
interface ProjectDao {
    @Query("SELECT id, name, updatedAt FROM projects ORDER BY updatedAt DESC")
    fun observeSummaries(): Flow<List<ProjectSummary>>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun find(id: Long): ProjectEntity?

    @Insert
    suspend fun insert(project: ProjectEntity): Long

    @Query("UPDATE projects SET content = :content, updatedAt = :time WHERE id = :id")
    suspend fun updateContent(id: Long, content: String, time: Long)

    @Query("UPDATE projects SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("SELECT name FROM projects WHERE id = :id")
    suspend fun name(id: Long): String?

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: Long)
}

/** The app database. */
@Database(entities = [ProjectEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
}
