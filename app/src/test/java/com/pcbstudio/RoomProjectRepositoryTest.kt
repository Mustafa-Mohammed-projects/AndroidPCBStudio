package com.pcbstudio

import com.pcbstudio.data.local.ProjectDao
import com.pcbstudio.data.local.ProjectEntity
import com.pcbstudio.data.repository.RoomProjectRepository
import com.pcbstudio.domain.model.Design
import com.pcbstudio.utils.ProjectCodec
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RoomProjectRepositoryTest {
    @Test fun loadDecodesStoredContent() = runTest {
        val dao = mockk<ProjectDao>()
        coEvery { dao.find(1) } returns ProjectEntity(1, "n", ProjectCodec.encode(Design()), 0)
        assertEquals(Design(), RoomProjectRepository(dao).load(1))
    }
}
