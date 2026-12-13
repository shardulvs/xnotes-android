package com.xnotes.core.history

class History(private val limit: Int = DEFAULT_LIMIT) {
    private class Timeline(val limit: Int) {
        val undo = ArrayDeque<Command>()
        val redo = ArrayDeque<Command>()
    }
    private var timeline = Timeline(limit)
    private val undoStack get() = timeline.undo
    private val redoStack get() = timeline.redo

    fun shareWith(other: History) { timeline = other.timeline }

    fun detach() { timeline = Timeline(limit) }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    val nextUndo: Command? get() = undoStack.lastOrNull()
    val nextRedo: Command? get() = redoStack.lastOrNull()

    var onPush: ((Command) -> Unit)? = null

    fun push(command: Command) {
        onPush?.invoke(command)
        undoStack.addLast(command)
        while (undoStack.size > timeline.limit) undoStack.removeFirst() // the oldest edit becomes unreachable
        redoStack.clear()
    }

    fun undo() {
        val command = undoStack.removeLastOrNull() ?: return
        command.undo()
        redoStack.addLast(command)
    }

    fun redo() {
        val command = redoStack.removeLastOrNull() ?: return
        command.redo()
        undoStack.addLast(command)
    }

    fun takeLastWhile(mine: (Command) -> Boolean): List<Command> {
        val out = ArrayDeque<Command>()
        while (undoStack.isNotEmpty() && mine(undoStack.last())) out.addFirst(undoStack.removeLast())
        if (out.isNotEmpty()) redoStack.clear()
        return out
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        const val DEFAULT_LIMIT = 200
    }
}
