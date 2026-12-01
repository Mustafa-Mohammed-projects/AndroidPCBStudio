package com.pcbstudio.engine.schematic

/** Generic undo/redo over immutable documents, keeping at most [limit] undo steps. */
class History<T>(initial: T, private val limit: Int = 50) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()

    /** The current document. */
    var present: T = initial
        private set

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Records [next] as a new state and clears the redo stack. No-op if unchanged. */
    fun push(next: T): T {
        if (next == present) return present
        past.addLast(present)
        if (past.size > limit) past.removeFirst()
        future.clear()
        present = next
        return present
    }

    fun undo(): T {
        if (canUndo) { future.addLast(present); present = past.removeLast() }
        return present
    }

    fun redo(): T {
        if (canRedo) { past.addLast(present); present = future.removeLast() }
        return present
    }
}
