package com.pcbstudio.di

import android.content.Context
import androidx.room.Room
import com.pcbstudio.data.local.AppDatabase
import com.pcbstudio.data.local.ProjectDao
import com.pcbstudio.data.repository.RoomProjectRepository
import com.pcbstudio.domain.repository.ProjectRepository
import com.pcbstudio.engine.drc.DesignRuleChecker
import com.pcbstudio.engine.gerber.GerberExporter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Database and engine providers. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "pcbstudio.db").build()

    @Provides fun projectDao(db: AppDatabase): ProjectDao = db.projectDao()
    @Provides fun drc(): DesignRuleChecker = DesignRuleChecker()
    @Provides fun gerber(): GerberExporter = GerberExporter()
}

/** Interface bindings. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds @Singleton
    abstract fun projects(impl: RoomProjectRepository): ProjectRepository
}
