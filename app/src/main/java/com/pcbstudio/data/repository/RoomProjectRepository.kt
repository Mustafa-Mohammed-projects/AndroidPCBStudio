package com.pcbstudio.data.repository

import com.pcbstudio.data.local.ProjectDao
import com.pcbstudio.data.local.ProjectEntity
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.ProjectInfo
import com.pcbstudio.domain.repository.ProjectRepository
import com.pcbstudio.utils.ProjectCodec
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Room-backed [ProjectRepository]. */
class RoomProjectRepository @Inject constructor(private val dao: ProjectDao) : ProjectRepository {
    override fun observeProjects() = dao.observeSummaries().map { rows -> rows.map { ProjectInfo(it.id, it.name, it.updatedAt) } }

    override suspend fun create(name: String, design: Design): Long {
        val text = withContext(Dispatchers.Default) { ProjectCodec.encode(design) }
        return dao.insert(ProjectEntity(name = name, content = text, updatedAt = System.currentTimeMillis()))
    }

    override suspend fun load(id: Long): Design {
        val entity = requireNotNull(dao.find(id)) { "Project $id not found" }
        return withContext(Dispatchers.Default) { ProjectCodec.decode(entity.content) }
    }

    override suspend fun save(id: Long, design: Design) {
        val text = withContext(Dispatchers.Default) { ProjectCodec.encode(design) }
        dao.updateContent(id, text, System.currentTimeMillis())
    }

    override suspend fun duplicate(id: Long, newName: String) = create(newName, load(id))

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun rename(id: Long, name: String) = dao.rename(id, name.trim().ifEmpty { "Untitled" })

    override suspend fun name(id: Long): String = dao.name(id) ?: ""
}
