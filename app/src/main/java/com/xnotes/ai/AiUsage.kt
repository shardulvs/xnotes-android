package com.xnotes.ai

import org.json.JSONObject

data class AiUsage(val input: Long = 0, val cached: Long = 0, val output: Long = 0, val reasoning: Long = 0, val missing: Int = 0) {
    val total: Long get() = input + output
    val isEmpty: Boolean get() = input == 0L && output == 0L

    operator fun plus(other: AiUsage) = AiUsage(input + other.input, cached + other.cached, output + other.output, reasoning + other.reasoning, missing + other.missing)

    fun cacheHitPercent(): Int? = if (input <= 0) null else ((cached * 100.0) / input).toInt().coerceIn(0, 100)

    fun toJson(): JSONObject = JSONObject().put("input", input).put("cached", cached).put("output", output).put("reasoning", reasoning).put("missing", missing)

    companion object {
        val MISSING = AiUsage(missing = 1)

        fun fromJson(json: JSONObject?): AiUsage? = json?.let {
            AiUsage(count(it, "input"), count(it, "cached"), count(it, "output"), count(it, "reasoning"), count(it, "missing").toInt())
        }

        private fun count(json: JSONObject?, key: String): Long = ((json?.opt(key) as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)

        fun fromChat(usage: JSONObject?): AiUsage? {
            if (usage == null || !usage.has("prompt_tokens") && !usage.has("completion_tokens")) return null
            val cached = usage.optJSONObject("prompt_tokens_details")?.let { count(it, "cached_tokens") }?.takeIf { it > 0 }
                ?: count(usage, "prompt_cache_hit_tokens")
            return AiUsage(count(usage, "prompt_tokens"), cached, count(usage, "completion_tokens"),
                count(usage.optJSONObject("completion_tokens_details"), "reasoning_tokens"))
        }

        fun fromResponses(usage: JSONObject?): AiUsage? {
            if (usage == null || !usage.has("input_tokens") && !usage.has("output_tokens")) return null
            return AiUsage(count(usage, "input_tokens"), count(usage.optJSONObject("input_tokens_details"), "cached_tokens"),
                count(usage, "output_tokens"), count(usage.optJSONObject("output_tokens_details"), "reasoning_tokens"))
        }
    }
}
