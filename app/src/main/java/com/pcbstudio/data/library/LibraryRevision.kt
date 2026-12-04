package com.pcbstudio.data.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Compose-observable counter that changes whenever imported parts are added or removed. */
object LibraryRevision {
    var value by mutableIntStateOf(0)
        private set

    fun bump() { value += 1 }
}
