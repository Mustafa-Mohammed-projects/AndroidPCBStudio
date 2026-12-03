package com.pcbstudio.domain.repository

import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.ProjectInfo
import kotlinx.coroutines.flow.Flow

/** Project persistence. */
interface ProjectRepository {
    /** Projects, most recently updated first. */
    fun observeProjects(): Flow<List<ProjectInfo>>
    /** Creates a project and returns its id. */
    suspend fun create(name: String, design: Design = Design()): Long
    /** Returns the stored design; throws if the project is missing or corrupt. */
    suspend fun load(id: Long): Design
    suspend fun save(id: Long, design: Design)
    suspend fun duplicate(id: Long, newName: String): Long
    suspend fun delete(id: Long)
    suspend fun rename(id: Long, name: String)
    suspend fun name(id: Long): String
}
