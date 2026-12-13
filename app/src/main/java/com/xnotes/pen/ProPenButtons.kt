package com.xnotes.pen

enum class PenBindingMode { HOLD, SELECT }

data class PenBinding(
    val action: String = "none",
    val mode: PenBindingMode = PenBindingMode.HOLD,
    val double: String = "none",
) {
    companion object {
        val tools = PenActionIds.tools
        val selectOnly = setOf("screenshot")
        fun holds(binding: PenBinding) = binding.mode == PenBindingMode.HOLD && binding.action in tools && binding.action !in selectOnly
        val commands = PenActionIds.commands
        val actions = tools + commands + "none"
        const val DEFAULT_DOUBLE_PRESS_MS = 300
        val DOUBLE_PRESS_RANGE = 150..800
    }
}

data class PenButtonResult(val tool: String, val commands: List<String> = emptyList())

class ProPenButtons(initialTool: String, private val doublePressMs: () -> Long = { PenBinding.DEFAULT_DOUBLE_PRESS_MS.toLong() }) {
    private var baseTool = initialTool
    private var previousMask = 0
    private val holds = linkedMapOf<Int, String>()
    private data class FirstPress(val at: Long, val waiting: PenBinding?)
    private val firstPress = linkedMapOf<Int, FirstPress>()

    val nextDeadline: Long? get() = firstPress.values.filter { it.waiting != null }.minOfOrNull { it.at + doublePressMs() }

    fun update(rawMask: Int, bindings: Map<Int, PenBinding>, at: Long = 0L): PenButtonResult {
        val commands = mutableListOf<String>()
        expireInto(at, commands)
        val pressed = rawMask and previousMask.inv()
        previousMask = rawMask // Unbound bits still participate in edge tracking.
        holds.keys.removeAll { rawMask and it == 0 }
        for (mask in bindings.keys) {
            if (pressed and mask == 0) continue
            val binding = bindings[mask] ?: continue
            if (binding.double != "none") {
                val first = firstPress.remove(mask)
                if (first != null && at - first.at in 0..doublePressMs()) {
                    run(binding.double, commands)
                    continue
                }
                if (PenBinding.holds(binding)) {
                    holds[mask] = binding.action
                    firstPress[mask] = FirstPress(at, null)
                } else {
                    firstPress[mask] = FirstPress(at, binding)
                }
                continue
            }
            when (binding.action) {
                in PenBinding.commands -> commands.add(binding.action)
                in PenBinding.tools -> if (PenBinding.holds(binding)) holds[mask] = binding.action else select(binding.action)
            }
        }
        return PenButtonResult(holds.values.lastOrNull() ?: baseTool, commands)
    }

    fun expire(at: Long): PenButtonResult {
        val commands = mutableListOf<String>()
        expireInto(at, commands)
        return PenButtonResult(holds.values.lastOrNull() ?: baseTool, commands)
    }

    private fun expireInto(at: Long, commands: MutableList<String>) {
        val window = doublePressMs()
        val due = firstPress.filterValues { at - it.at > window }
        due.forEach { (mask, first) ->
            firstPress.remove(mask)
            first.waiting?.let { run(it.action, commands) }
        }
    }

    private fun run(action: String, commands: MutableList<String>) {
        when (action) {
            in PenBinding.commands -> commands.add(action)
            in PenBinding.tools -> select(action)
        }
    }

    val selectedTool: String get() = baseTool

    val observedButtons: Int get() = previousMask
    val activeHoldButtons: List<Int> get() = holds.keys.toList()

    fun inherit(rawMask: Int, activeHolds: List<Int>, bindings: Map<Int, PenBinding>): PenButtonResult {
        previousMask = rawMask
        holds.clear()
        firstPress.clear()
        activeHolds.forEach { mask ->
            val binding = bindings[mask]
            if (rawMask and mask != 0 && binding != null && PenBinding.holds(binding)) {
                holds[mask] = binding.action
            }
        }
        return PenButtonResult(holds.values.lastOrNull() ?: baseTool)
    }

    fun select(tool: String) {
        baseTool = tool
        holds.clear()
    }

    fun reset(releasedButtons: Int = 0, observedButtons: Int = previousMask): PenButtonResult {
        previousMask = observedButtons and releasedButtons.inv()
        holds.clear()
        firstPress.clear()
        return PenButtonResult(baseTool)
    }

    fun suspend(): PenButtonResult = PenButtonResult(baseTool)

}
