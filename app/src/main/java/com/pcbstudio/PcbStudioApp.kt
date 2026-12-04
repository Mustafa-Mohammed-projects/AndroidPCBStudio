package com.pcbstudio

import android.app.Application
import com.pcbstudio.data.library.UserLibraryRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/** Application entry point for Hilt. Creating the user library here registers imported parts before any screen opens. */
@HiltAndroidApp
class PcbStudioApp : Application() {
    @Inject lateinit var userLibrary: UserLibraryRepository
}
