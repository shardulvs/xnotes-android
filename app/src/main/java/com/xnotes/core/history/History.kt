package com.xnotes.core.history

/**
 * A linear undo/redo stack (spec 07 §1). A new edit clears the redo branch.
 * Commands operate on the in-memory model by identity, so item/page references
 * must remain stable across an undo/redo cycle.
 *
 * Bounded at [limit] commands, oldest dropped first. A command holds the model it can put back:
 * [EraseItems] pins every erased stroke and [ReplacePageItems] pins a page's whole item list on
 * each area-eraser drag, so an unbounded stack retains a session's worth of deleted ink. That
 * competes for the heap with everything else and makes whatever allocates next the thing that
 * fails. The redo stack needs no cap of its own: it only ever holds what undo popped.
 */
class History(private val limit: Int = DEFAULT_LIMIT) {
    private val undoStack = ArrayDeque<Command>()
    private val redoStack = ArrayDeque<Command>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** The command the next [undo]/[redo] would apply, so a caller can read what it is about to
     *  disturb (see [Command.touched]) before and after the swap. */
    val nextUndo: Command? get() = undoStack.lastOrNull()
    val nextRedo: Command? get() = redoStack.lastOrNull()

    /** Told of every new edit as it is recorded; never of an undo or a redo. */
    var onPush: ((Command) -> Unit)? = null

    /** Record an already-applied edit and invalidate any redo branch. */
    fun push(command: Command) {
        onPush?.invoke(command)
        undoStack.addLast(command)
        while (undoStack.size > limit) undoStack.removeFirst() // the oldest edit becomes unreachable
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

    /**
     * Take back off the top every newest edit [mine] claims, oldest first, without undoing any:
     * for a caller folding its last few steps into one, or dropping steps whose subject is gone.
     * Whatever could be redone goes too, since it was recorded against what these were.
     */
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

    /** Both stacks, taken out whole for a document set aside; [restore] puts them back. */
    class Stacks internal constructor(internal val undo: List<Command>, internal val redo: List<Command>) {
        val size: Int get() = undo.size + redo.size
    }

    /** Takes both stacks out, leaving this history empty. */
    fun take(): Stacks = Stacks(undoStack.toList(), redoStack.toList()).also { clear() }

    /** Puts back what [take] took out, in place of whatever this history holds. */
    fun restore(stacks: Stacks) {
        clear()
        undoStack.addAll(stacks.undo)
        redoStack.addAll(stacks.redo)
    }

    companion object {
        /** Deep enough that no one undoes past it in practice, shallow enough to bound the heap. */
        const val DEFAULT_LIMIT = 200
    }
}
